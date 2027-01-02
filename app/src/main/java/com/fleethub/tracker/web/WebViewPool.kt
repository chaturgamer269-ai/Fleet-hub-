package com.fleethub.tracker.web

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.content.MutableContextWrapper
import android.graphics.Bitmap
import android.net.Uri
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.RenderProcessGoneDetail
import android.webkit.URLUtil
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.Toast
import com.fleethub.tracker.data.SessionStatus
import com.fleethub.tracker.data.TransporterAccount
import com.fleethub.tracker.data.UrlSecurityHelper
import org.json.JSONObject

data class WebTabState(
    val accountId: String,
    val currentUrl: String = "",
    val pageTitle: String = "",
    val progress: Int = 0,
    val isLoading: Boolean = false,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val isLoginFormVisible: Boolean = false,
    val hasVerificationWidget: Boolean = false,
    val credentialsFilledNotice: Boolean = false,
    val pageError: String? = null,
    val lastSavedReport: SavedReportResult? = null,
    val lastAutoRefreshedAt: Long = 0L,
    val popupTitle: String = "",
    val popupUrl: String = "",
    val popupLoading: Boolean = false,
    val popupProgress: Int = 0,
    val popupCanGoBack: Boolean = false
)

interface WebTabCallbacks {
    fun onStateChanged(accountId: String, transform: (WebTabState) -> WebTabState)
    fun onSessionStatusDetected(accountId: String, status: SessionStatus)
    fun onPopupChanged(accountId: String, popupView: WebView?)
    fun getLatestAccount(accountId: String): TransporterAccount?
    fun getTabState(accountId: String): WebTabState?
    fun isAutoFillEnabled(): Boolean
    fun isAutoRefreshEnabled(): Boolean
    fun isBackgroundRefreshEnabled(): Boolean
    fun isLowCacheMode(): Boolean
    fun getAutoRefreshIntervalMinutes(): Int
    fun onLiveTabsChanged()
}

/**
 * Keeps an LRU cache of live isolated WebView instances so switching between
 * transporters feels instantaneous while capping RAM usage.
 *
 * Uses [MutableContextWrapper] so cached WebViews never leak an Activity,
 * while still providing an Activity context when visible so native date pickers,
 * `<select>` dropdowns, and JS alert/confirm dialogs render reliably.
 */
class WebViewPool(
    private val context: Context,
    private val sessionManager: SessionManager,
    private val callbacks: WebTabCallbacks
) {
    private val appContext: Context = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val foregroundCheckIntervalMs = 60_000L
    private val backgroundReloadPauseDelayMs = 12_000L
    private val maxLiveViewsDefault = 4
    private var maxLiveViews = maxLiveViewsDefault

    private val entries = object : LinkedHashMap<String, WebView>(10, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, WebView>?): Boolean {
            return false // Evicted manually so we never destroy the currently displayed view
        }
    }
    private val popupEntries = mutableMapOf<String, WebView>()

    private var activeAccountId: String? = null
    private var activeAccountSnapshot: TransporterAccount? = null
    private val filledUrlsByAccount = mutableMapOf<String, String>()
    private val recentDownloadByAccount = mutableMapOf<String, Pair<String, Long>>()
    private val lastRefreshedAtByAccount = mutableMapOf<String, Long>()
    private val pendingBackgroundReloads = mutableSetOf<String>()
    private var currentActivityRef: java.lang.ref.WeakReference<Activity>? = null
    private var isAppInForeground: Boolean = false
    private var timersPaused: Boolean = false

    private val autoRefreshRunnable = object : Runnable {
        override fun run() {
            // Foreground-only timer: in the background KeepAliveService uses a single exact AlarmManager wakeup.
            if (!isAppInForeground || !callbacks.isAutoRefreshEnabled()) {
                return
            }
            refreshDueTabs(fromBackgroundAlarm = false)
            mainHandler.postDelayed(this, foregroundCheckIntervalMs)
        }
    }

    private val backgroundRepauseRunnable = Runnable {
        if (!isAppInForeground) {
            pendingBackgroundReloads.clear()
            pauseAllWebViewsAndTimers()
        }
    }

    fun syncRefreshPolicy() {
        mainHandler.removeCallbacks(autoRefreshRunnable)
        if (isAppInForeground && callbacks.isAutoRefreshEnabled()) {
            mainHandler.postDelayed(autoRefreshRunnable, 3_000L)
        }
    }

    fun onAppStarted() {
        isAppInForeground = true
        mainHandler.removeCallbacks(backgroundRepauseRunnable)
        pendingBackgroundReloads.clear()
        resumeActiveWebViewOnly()
        syncRefreshPolicy()
    }

    fun onAppStopped() {
        isAppInForeground = false
        mainHandler.removeCallbacks(autoRefreshRunnable)
        mainHandler.removeCallbacks(backgroundRepauseRunnable)
        pendingBackgroundReloads.clear()
        pauseAllWebViewsAndTimers()
    }

    private fun pauseAllWebViewsAndTimers() {
        entries.values.forEach { runCatching { it.onPause() } }
        popupEntries.values.forEach { runCatching { it.onPause() } }
        val anyWebView = entries.values.firstOrNull() ?: popupEntries.values.firstOrNull()
        if (anyWebView != null && !timersPaused) {
            runCatching { anyWebView.pauseTimers() }
            timersPaused = true
        }
    }

    private fun resumeActiveWebViewOnly() {
        val anyWebView = entries.values.firstOrNull() ?: popupEntries.values.firstOrNull()
        if (anyWebView != null && timersPaused) {
            runCatching { anyWebView.resumeTimers() }
            timersPaused = false
        }
        entries.forEach { (id, wv) ->
            if (id == activeAccountId) {
                runCatching { wv.onResume() }
            } else {
                runCatching { wv.onPause() }
            }
        }
        popupEntries.forEach { (id, wv) ->
            if (id == activeAccountId) {
                runCatching { wv.onResume() }
            } else {
                runCatching { wv.onPause() }
            }
        }
    }

    private fun resumeTimersIfNeeded(webView: WebView) {
        if (timersPaused) {
            runCatching { webView.resumeTimers() }
            timersPaused = false
        }
    }

    fun liveTabCount(): Int = entries.size

    fun eligibleAutoRefreshTabCount(): Int {
        if (!callbacks.isAutoRefreshEnabled()) return 0
        return entries.keys.count { isAccountEligibleForAutoRefresh(it) }
    }

    fun millisUntilNextRefresh(): Long? {
        if (!callbacks.isAutoRefreshEnabled()) return null
        val eligibleTimes = entries.keys
            .filter { isAccountEligibleForAutoRefresh(it) }
            .mapNotNull { lastRefreshedAtByAccount[it] }
        return com.fleethub.tracker.data.AutoRefreshPolicy.millisUntilNextRefresh(
            eligibleLastRefreshTimestamps = eligibleTimes,
            nowMillis = System.currentTimeMillis(),
            intervalMinutes = callbacks.getAutoRefreshIntervalMinutes()
        )
    }

    private fun isAccountEligibleForAutoRefresh(accountId: String): Boolean {
        val account = callbacks.getLatestAccount(accountId) ?: return false
        if (!account.autoRefreshEnabled) return false
        val tabState = callbacks.getTabState(accountId)
        if (tabState?.isLoading == true ||
            tabState?.isLoginFormVisible == true ||
            tabState?.hasVerificationWidget == true ||
            popupEntries.containsKey(accountId)
        ) {
            return false
        }
        return (lastRefreshedAtByAccount[accountId] ?: 0L) > 0L
    }

    fun refreshAllEligibleNow(fromBackground: Boolean = false): Int {
        val now = System.currentTimeMillis()
        var reloadedCount = 0
        val accountIds = entries.keys.toList()
        for (accountId in accountIds) {
            val webView = entries[accountId] ?: continue
            val account = callbacks.getLatestAccount(accountId) ?: continue
            if (!account.autoRefreshEnabled) continue
            val tabState = callbacks.getTabState(accountId)
            if (tabState?.isLoading == true ||
                tabState?.isLoginFormVisible == true ||
                tabState?.hasVerificationWidget == true ||
                popupEntries.containsKey(accountId)
            ) {
                continue
            }
            triggerTabReload(accountId, webView, now, fromBackground)
            reloadedCount++
        }
        if (fromBackground && reloadedCount > 0 && !isAppInForeground) {
            scheduleBackgroundRepause()
        }
        return reloadedCount
    }

    /** Returns the number of tabs actually triggered to reload. */
    fun refreshDueTabs(fromBackgroundAlarm: Boolean = false): Int {
        val globalEnabled = callbacks.isAutoRefreshEnabled()
        val bgEnabled = callbacks.isBackgroundRefreshEnabled()
        if (!globalEnabled) return 0
        if (!isAppInForeground && !bgEnabled) return 0
        val intervalMinutes = callbacks.getAutoRefreshIntervalMinutes()
        val now = System.currentTimeMillis()
        var reloadedCount = 0
        val accountIds = entries.keys.toList()
        for (accountId in accountIds) {
            val webView = entries[accountId] ?: continue
            val account = callbacks.getLatestAccount(accountId) ?: continue
            val tabState = callbacks.getTabState(accountId)
            val lastAt = lastRefreshedAtByAccount[accountId] ?: 0L
            val shouldRefresh = com.fleethub.tracker.data.AutoRefreshPolicy.shouldRefreshTab(
                globalEnabled = globalEnabled,
                accountEnabled = account.autoRefreshEnabled,
                isAppInForeground = isAppInForeground,
                backgroundRefreshEnabled = bgEnabled,
                isLoading = tabState?.isLoading ?: false,
                isLoginFormVisible = tabState?.isLoginFormVisible ?: false,
                hasVerificationWidget = tabState?.hasVerificationWidget ?: false,
                hasOpenPopup = popupEntries.containsKey(accountId),
                lastRefreshedAtMillis = lastAt,
                nowMillis = now,
                intervalMinutes = intervalMinutes
            )
            if (shouldRefresh) {
                triggerTabReload(accountId, webView, now, fromBackgroundAlarm || !isAppInForeground)
                reloadedCount++
            }
        }
        if (reloadedCount > 0 && !isAppInForeground) {
            scheduleBackgroundRepause()
        }
        return reloadedCount
    }

    private fun triggerTabReload(
        accountId: String,
        webView: WebView,
        now: Long,
        wakeTemporarily: Boolean
    ) {
        lastRefreshedAtByAccount[accountId] = now
        filledUrlsByAccount.remove(accountId)
        if (wakeTemporarily) {
            pendingBackgroundReloads.add(accountId)
            resumeTimersIfNeeded(webView)
            runCatching { webView.onResume() }
        }
        callbacks.onStateChanged(accountId) {
            it.copy(lastAutoRefreshedAt = now, pageError = null)
        }
        webView.reload()
    }

    private fun scheduleBackgroundRepause() {
        mainHandler.removeCallbacks(backgroundRepauseRunnable)
        mainHandler.postDelayed(backgroundRepauseRunnable, backgroundReloadPauseDelayMs)
    }

    fun setMaxLiveViews(limit: Int) {
        maxLiveViews = limit.coerceIn(1, 10)
        evictIfNeeded()
    }

    fun attachActivity(accountId: String, activity: Activity) {
        currentActivityRef = java.lang.ref.WeakReference(activity)
        entries[accountId]?.let { updateWrapperContext(it, activity) }
        popupEntries[accountId]?.let { updateWrapperContext(it, activity) }
    }

    fun detachActivity(accountId: String) {
        entries[accountId]?.let { updateWrapperContext(it, appContext) }
        popupEntries[accountId]?.let { updateWrapperContext(it, appContext) }
    }

    private fun updateWrapperContext(webView: WebView, newBase: Context) {
        val wrapper = webView.context as? MutableContextWrapper ?: return
        if (wrapper.baseContext !== newBase) {
            wrapper.baseContext = newBase
        }
    }

    private fun currentUiActivity(): Activity? {
        val act = currentActivityRef?.get() ?: return null
        return if (!act.isFinishing && !act.isDestroyed) act else null
    }

    fun getOrCreateWebView(account: TransporterAccount, hostActivity: Activity? = null): WebView {
        if (hostActivity != null) {
            currentActivityRef = java.lang.ref.WeakReference(hostActivity)
        }
        val previous = activeAccountSnapshot
        if (!sessionManager.supportsMultiProfile) {
            if (previous != null && previous.id != account.id) {
                destroyWebView(previous.id)
                sessionManager.prepareFallbackSession(account, previous)
            } else if (previous == null) {
                sessionManager.prepareFallbackSession(account, null)
            }
        }

        // Pause the previously visible tab so only 1 Chromium view actively renders at a time
        val previousId = activeAccountId
        if (previousId != null && previousId != account.id) {
            entries[previousId]?.let { runCatching { it.onPause() } }
            popupEntries[previousId]?.let { runCatching { it.onPause() } }
        }

        activeAccountId = account.id
        activeAccountSnapshot = account

        entries[account.id]?.let { existing ->
            (existing.parent as? ViewGroup)?.removeView(existing)
            updateWrapperContext(existing, hostActivity ?: currentUiActivity() ?: appContext)
            applyLayoutMode(existing, account.useDesktopView)
            if (isAppInForeground) {
                resumeTimersIfNeeded(existing)
                runCatching { existing.onResume() }
            }
            return existing
        }

        val initialContext: Context = hostActivity ?: currentUiActivity() ?: appContext
        val webView = buildWebView(account, isPopup = false, hostContext = initialContext)
        entries[account.id] = webView
        if (isAppInForeground) {
            resumeTimersIfNeeded(webView)
            runCatching { webView.onResume() }
        }
        evictIfNeeded()
        callbacks.onLiveTabsChanged()
        webView.loadUrl(UrlSecurityHelper.normalizeUrl(account.portalUrl))
        return webView
    }

    fun getPopupWebView(accountId: String): WebView? = popupEntries[accountId]

    fun closePopup(accountId: String) {
        val popup = popupEntries.remove(accountId) ?: return
        callbacks.onPopupChanged(accountId, null)
        callbacks.onStateChanged(accountId) {
            it.copy(
                popupTitle = "",
                popupUrl = "",
                popupLoading = false,
                popupProgress = 0,
                popupCanGoBack = false
            )
        }
        (popup.parent as? ViewGroup)?.removeView(popup)
        updateWrapperContext(popup, appContext)
        popup.stopLoading()
        popup.removeJavascriptInterface("FleetHubDownloader")
        popup.webChromeClient = WebChromeClient()
        popup.webViewClient = WebViewClient()
        popup.destroy()
    }

    fun reloadPopup(accountId: String) {
        popupEntries[accountId]?.reload()
    }

    fun triggerManualAutofill(accountId: String) {
        val webView = entries[accountId] ?: return
        val account = callbacks.getLatestAccount(accountId) ?: return
        runSafeAutofill(webView, account, force = true)
    }

    fun reload(accountId: String): Boolean {
        val webView = entries[accountId] ?: return false
        filledUrlsByAccount.remove(accountId)
        lastRefreshedAtByAccount[accountId] = System.currentTimeMillis()
        callbacks.onStateChanged(accountId) { it.copy(pageError = null) }
        webView.reload()
        return true
    }

    fun goHome(accountId: String) {
        val webView = entries[accountId] ?: return
        val account = callbacks.getLatestAccount(accountId) ?: return
        closePopup(accountId)
        filledUrlsByAccount.remove(accountId)
        lastRefreshedAtByAccount[accountId] = System.currentTimeMillis()
        callbacks.onStateChanged(accountId) { it.copy(pageError = null) }
        webView.loadUrl(UrlSecurityHelper.normalizeUrl(account.portalUrl))
    }

    fun toggleDesktopView(account: TransporterAccount, wideLayoutEnabled: Boolean) {
        val webView = entries[account.id] ?: return
        applyLayoutMode(webView, wideLayoutEnabled)
        popupEntries[account.id]?.let { applyLayoutMode(it, wideLayoutEnabled) }
        lastRefreshedAtByAccount[account.id] = System.currentTimeMillis()
        webView.reload()
    }

    fun flushAllCookies(accounts: List<TransporterAccount>) {
        accounts.forEach { sessionManager.flushCookies(it) }
    }

    private fun desiredCacheMode(): Int {
        return if (callbacks.isLowCacheMode()) {
            WebSettings.LOAD_NO_CACHE
        } else {
            WebSettings.LOAD_DEFAULT
        }
    }

    fun applyCacheModeToAll() {
        val mode = desiredCacheMode()
        entries.values.forEach { it.settings.cacheMode = mode }
        popupEntries.values.forEach { it.settings.cacheMode = mode }
    }

    /**
     * Clears only temporary HTTP/map/GPU cache across all live WebViews and safe
     * cache directories. Never touches cookies, localStorage, sessionStorage,
     * IndexedDB, or saved credentials so active logins remain intact.
     */
    fun clearAllCaches(onComplete: ((Long) -> Unit)? = null) {
        val clearViews = {
            entries.values.forEach { wv ->
                runCatching { wv.clearCache(true) }
            }
            popupEntries.values.forEach { wv ->
                runCatching { wv.clearCache(true) }
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            clearViews()
        } else {
            mainHandler.post { clearViews() }
        }
        Thread {
            val freed = CacheManager.clearSafeCacheDirs(appContext)
            if (onComplete != null) {
                mainHandler.post { onComplete(freed) }
            }
        }.start()
    }

    /**
     * Applies the exit cache policy without wasting LTE/Wi-Fi battery:
     * - SMART_25MB trims cache only once it exceeds 25 MB (keeps small JS/CSS bundles cached)
     * - ALWAYS_CLEAR empties temporary cache on every exit
     * - OFF leaves cache untouched
     */
    fun applyExitCachePolicy(policy: com.fleethub.tracker.data.CacheCleanupPolicy) {
        when (policy) {
            com.fleethub.tracker.data.CacheCleanupPolicy.OFF -> return
            com.fleethub.tracker.data.CacheCleanupPolicy.ALWAYS_CLEAR -> clearAllCaches()
            com.fleethub.tracker.data.CacheCleanupPolicy.SMART_25MB -> {
                Thread {
                    val current = CacheManager.calculateSafeCacheBytes(appContext)
                    if (current > com.fleethub.tracker.data.CacheCleanupPolicy.SMART_LIMIT_BYTES) {
                        clearAllCaches()
                    }
                }.start()
            }
        }
    }

    fun destroyWebView(accountId: String) {
        closePopup(accountId)
        val webView = entries.remove(accountId) ?: return
        filledUrlsByAccount.remove(accountId)
        recentDownloadByAccount.remove(accountId)
        lastRefreshedAtByAccount.remove(accountId)
        pendingBackgroundReloads.remove(accountId)
        (webView.parent as? ViewGroup)?.removeView(webView)
        updateWrapperContext(webView, appContext)
        webView.stopLoading()
        webView.removeJavascriptInterface("FleetHubDownloader")
        webView.webChromeClient = WebChromeClient()
        webView.webViewClient = WebViewClient()
        webView.destroy()
        callbacks.onLiveTabsChanged()
    }

    fun destroyAll() {
        onAppStopped()
        val ids = (entries.keys + popupEntries.keys).toSet().toList()
        ids.forEach { destroyWebView(it) }
        activeAccountId = null
        activeAccountSnapshot = null
    }

    private fun evictIfNeeded() {
        val effectiveLimit = if (sessionManager.supportsMultiProfile) maxLiveViews else 1
        while (entries.size > effectiveLimit) {
            val candidate = entries.entries.firstOrNull { it.key != activeAccountId } ?: break
            destroyWebView(candidate.key)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun buildWebView(
        account: TransporterAccount,
        isPopup: Boolean,
        hostContext: Context
    ): WebView {
        val wrappedContext = MutableContextWrapper(hostContext)
        val webView = WebView(wrappedContext)

        // CRITICAL: must attach isolated Profile BEFORE any CookieManager or loadUrl call
        sessionManager.attachProfileIfSupported(webView, account)

        val cookieManager: CookieManager = sessionManager.getCookieManagerForAccount(account)
        cookieManager.setAcceptCookie(true)
        cookieManager.setAcceptThirdPartyCookies(webView, true)

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            loadWithOverviewMode = true
            useWideViewPort = true
            javaScriptCanOpenWindowsAutomatically = true
            setSupportMultipleWindows(true)
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            cacheMode = desiredCacheMode()
            allowFileAccess = false
            allowContentAccess = false
            mediaPlaybackRequiresUserGesture = true
        }
        applyLayoutMode(webView, account.useDesktopView)

        val accountId = account.id

        // Bridge for client-side blob: and data: report exports (Fleetx Excel/CSV/PDF)
        webView.addJavascriptInterface(BlobDownloadBridge(accountId), "FleetHubDownloader")

        // Download trip history / report exports (PDF, Excel, CSV) using the account's own cookies
        webView.setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            handleDownload(webView, account, url, userAgent, contentDisposition, mimeType)
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                if (isPopup) {
                    callbacks.onStateChanged(accountId) {
                        it.copy(
                            popupProgress = newProgress,
                            popupLoading = newProgress in 1..99,
                            popupCanGoBack = view?.canGoBack() ?: false
                        )
                    }
                } else {
                    callbacks.onStateChanged(accountId) {
                        it.copy(
                            progress = newProgress,
                            isLoading = newProgress in 1..99,
                            canGoBack = view?.canGoBack() ?: false,
                            canGoForward = view?.canGoForward() ?: false
                        )
                    }
                }
            }

            override fun onReceivedTitle(view: WebView?, title: String?) {
                if (title.isNullOrBlank()) return
                if (isPopup) {
                    callbacks.onStateChanged(accountId) { it.copy(popupTitle = title) }
                } else {
                    callbacks.onStateChanged(accountId) { it.copy(pageTitle = title) }
                }
            }

            override fun onCreateWindow(
                view: WebView?,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: Message?
            ): Boolean {
                // Create a REAL popup WebView bound to the SAME isolated transporter profile!
                // This fixes trip history reports, POST target="_blank" forms, window.open() +
                // document.write(), and legacy window.opener date pickers.
                val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                val latestAccount = callbacks.getLatestAccount(accountId) ?: account
                closePopup(accountId)
                val popupHostContext: Context = currentUiActivity() ?: appContext
                val childWebView = buildWebView(latestAccount, isPopup = true, hostContext = popupHostContext)
                popupEntries[accountId] = childWebView
                callbacks.onStateChanged(accountId) {
                    it.copy(
                        popupTitle = "Report / Window",
                        popupUrl = "",
                        popupLoading = true,
                        popupProgress = 10,
                        popupCanGoBack = false
                    )
                }
                callbacks.onPopupChanged(accountId, childWebView)
                transport.webView = childWebView
                resultMsg.sendToTarget()
                return true
            }

            override fun onCloseWindow(window: WebView?) {
                if (isPopup) {
                    closePopup(accountId)
                }
            }

            override fun onJsAlert(
                view: WebView?,
                url: String?,
                message: String?,
                result: JsResult?
            ): Boolean {
                val act = currentUiActivity()
                if (act == null || message == null) {
                    result?.confirm()
                    return true
                }
                AlertDialog.Builder(act)
                    .setTitle(callbacks.getLatestAccount(accountId)?.displayName ?: "Notice")
                    .setMessage(message)
                    .setPositiveButton("OK") { _, _ -> result?.confirm() }
                    .setOnCancelListener { result?.confirm() }
                    .show()
                return true
            }

            override fun onJsConfirm(
                view: WebView?,
                url: String?,
                message: String?,
                result: JsResult?
            ): Boolean {
                val act = currentUiActivity()
                if (act == null || message == null) {
                    result?.cancel()
                    return true
                }
                AlertDialog.Builder(act)
                    .setTitle(callbacks.getLatestAccount(accountId)?.displayName ?: "Confirm")
                    .setMessage(message)
                    .setPositiveButton("OK") { _, _ -> result?.confirm() }
                    .setNegativeButton("Cancel") { _, _ -> result?.cancel() }
                    .setOnCancelListener { result?.cancel() }
                    .show()
                return true
            }

            override fun onJsPrompt(
                view: WebView?,
                url: String?,
                message: String?,
                defaultValue: String?,
                result: JsPromptResult?
            ): Boolean {
                val act = currentUiActivity()
                if (act == null) {
                    result?.cancel()
                    return true
                }
                val input = EditText(act).apply { setText(defaultValue.orEmpty()) }
                AlertDialog.Builder(act)
                    .setTitle(message.orEmpty().ifBlank { "Input" })
                    .setView(input)
                    .setPositiveButton("OK") { _, _ -> result?.confirm(input.text.toString()) }
                    .setNegativeButton("Cancel") { _, _ -> result?.cancel() }
                    .setOnCancelListener { result?.cancel() }
                    .show()
                return true
            }
        }

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val uri = request?.url ?: return false
                val scheme = uri.scheme?.lowercase().orEmpty()
                if (scheme == "http" || scheme == "https" || scheme == "about" || scheme == "blob" || scheme == "data") {
                    return false
                }
                runCatching {
                    val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    appContext.startActivity(intent)
                }
                return true
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                if (isPopup) {
                    callbacks.onStateChanged(accountId) {
                        it.copy(
                            popupUrl = url.orEmpty(),
                            popupLoading = true,
                            popupCanGoBack = view?.canGoBack() ?: false
                        )
                    }
                } else {
                    callbacks.onStateChanged(accountId) {
                        it.copy(
                            currentUrl = url.orEmpty(),
                            isLoading = true,
                            canGoBack = view?.canGoBack() ?: false,
                            canGoForward = view?.canGoForward() ?: false,
                            credentialsFilledNotice = false,
                            pageError = null
                        )
                    }
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                if (view == null) return
                val latestAccount = callbacks.getLatestAccount(accountId) ?: return
                sessionManager.flushCookies(latestAccount)

                if (isPopup) {
                    callbacks.onStateChanged(accountId) {
                        it.copy(
                            popupUrl = url.orEmpty(),
                            popupLoading = false,
                            popupProgress = 100,
                            popupCanGoBack = view.canGoBack()
                        )
                    }
                    // Safe to enable blob/data report downloads and OpenLayers map touch inside report popups
                    view.evaluateJavascript(ReportDownloadHelper.installBlobDownloadHookScript, null)
                    view.evaluateJavascript(MapTouchHelper.installMapTouchFixScript, null)
                    return
                }

                lastRefreshedAtByAccount[accountId] = System.currentTimeMillis()
                callbacks.onStateChanged(accountId) {
                    it.copy(
                        currentUrl = url.orEmpty(),
                        isLoading = false,
                        progress = 100,
                        canGoBack = view.canGoBack(),
                        canGoForward = view.canGoForward()
                    )
                }

                // If this reload was triggered while FleetHub is in the background, put the tab
                // right back to sleep as soon as all pending background reloads finish.
                if (!isAppInForeground) {
                    pendingBackgroundReloads.remove(accountId)
                    runCatching { view.onPause() }
                    if (pendingBackgroundReloads.isEmpty()) {
                        mainHandler.removeCallbacks(backgroundRepauseRunnable)
                        pauseAllWebViewsAndTimers()
                    }
                    detectLoginStateOnly(view, accountId)
                    return
                }

                val shouldAutoFill = callbacks.isAutoFillEnabled()
                if (shouldAutoFill && filledUrlsByAccount[accountId] != url) {
                    runSafeAutofill(view, latestAccount, force = false)
                    view.postDelayed({
                        if (isAppInForeground &&
                            callbacks.isAutoFillEnabled() &&
                            filledUrlsByAccount[accountId] != view.url
                        ) {
                            callbacks.getLatestAccount(accountId)?.let { refreshed ->
                                runSafeAutofill(view, refreshed, force = false)
                            }
                        }
                    }, 1200L)
                } else {
                    detectLoginStateOnly(view, accountId)
                }
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                if (request?.isForMainFrame != true) return
                val desc = error?.description?.toString().orEmpty().ifBlank { "Page failed to load" }
                callbacks.onStateChanged(accountId) {
                    it.copy(
                        isLoading = if (isPopup) it.isLoading else false,
                        popupLoading = if (isPopup) false else it.popupLoading,
                        pageError = "Could not load page: $desc"
                    )
                }
            }

            override fun onReceivedHttpError(
                view: WebView?,
                request: WebResourceRequest?,
                errorResponse: WebResourceResponse?
            ) {
                if (request?.isForMainFrame != true) return
                val statusCode = errorResponse?.statusCode ?: return
                if (statusCode >= 400) {
                    callbacks.onStateChanged(accountId) {
                        it.copy(
                            pageError = "Server returned HTTP $statusCode (${errorResponse.reasonPhrase.orEmpty().ifBlank { "Error" }}). Try Retry or Back."
                        )
                    }
                }
            }

            override fun onRenderProcessGone(
                view: WebView?,
                detail: RenderProcessGoneDetail?
            ): Boolean {
                // Recover gracefully instead of crashing or leaving a permanent white screen
                if (isPopup) {
                    closePopup(accountId)
                    callbacks.onStateChanged(accountId) {
                        it.copy(pageError = "Report window ran out of memory and was closed. Try a shorter date range.")
                    }
                } else {
                    destroyWebView(accountId)
                    callbacks.onStateChanged(accountId) {
                        it.copy(
                            isLoading = false,
                            pageError = "The page ran out of memory (try a shorter date range). Tap Retry to reload."
                        )
                    }
                }
                return true
            }
        }

        return webView
    }

    private inner class BlobDownloadBridge(private val accountId: String) {
        @JavascriptInterface
        fun saveDataUrl(dataUrl: String, fileName: String, mimeType: String) {
            val account = callbacks.getLatestAccount(accountId) ?: return
            val decoded = ReportDownloadHelper.decodeDataUrl(dataUrl, mimeType) ?: run {
                mainHandler.post {
                    Toast.makeText(
                        appContext,
                        "Could not export report file (empty or too large).",
                        Toast.LENGTH_SHORT
                    ).show()
                }
                return
            }
            saveReportBytes(account, decoded.bytes, fileName, decoded.mimeType)
        }
    }

    private fun saveReportBytes(
        account: TransporterAccount,
        bytes: ByteArray,
        rawFileName: String,
        rawMimeType: String
    ) {
        val (safeName, resolvedMime) = ReportDownloadHelper.resolveFileNameAndMime(
            rawFileName = rawFileName,
            rawMimeType = rawMimeType,
            accountLabel = account.displayName
        )

        // Deduplicate if both the anchor click hook and DownloadListener fire for the same export
        val signature = "${safeName}|${bytes.size}"
        val now = System.currentTimeMillis()
        synchronized(recentDownloadByAccount) {
            val prev = recentDownloadByAccount[account.id]
            if (prev != null && prev.first == signature && (now - prev.second) < 3_000L) {
                return
            }
            recentDownloadByAccount[account.id] = signature to now
        }

        val saved = ReportDownloadHelper.saveToDownloads(appContext, bytes, safeName, resolvedMime)
        mainHandler.post {
            if (saved != null) {
                callbacks.onStateChanged(account.id) { it.copy(lastSavedReport = saved) }
                Toast.makeText(
                    appContext,
                    "Saved ${saved.fileName} to Downloads",
                    Toast.LENGTH_LONG
                ).show()
            } else {
                Toast.makeText(
                    appContext,
                    "Failed to save report file. Check available storage.",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private fun handleDownload(
        webView: WebView,
        account: TransporterAccount,
        url: String?,
        userAgent: String?,
        contentDisposition: String?,
        mimeType: String?
    ) {
        if (url.isNullOrBlank()) return
        if (url.startsWith("data:", ignoreCase = true)) {
            val guessedName = runCatching {
                URLUtil.guessFileName(url, contentDisposition, mimeType)
            }.getOrDefault("")
            Thread {
                val decoded = ReportDownloadHelper.decodeDataUrl(url, mimeType.orEmpty())
                if (decoded != null) {
                    saveReportBytes(account, decoded.bytes, guessedName, decoded.mimeType)
                } else {
                    mainHandler.post {
                        Toast.makeText(
                            appContext,
                            "Could not decode exported report file.",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            }.start()
            return
        }
        if (url.startsWith("blob:", ignoreCase = true)) {
            val suggestedName = if (!contentDisposition.isNullOrBlank()) {
                runCatching { URLUtil.guessFileName(url, contentDisposition, mimeType) }.getOrDefault("")
            } else {
                ""
            }
            val fetchScript = ReportDownloadHelper.buildFetchBlobScript(
                blobUrl = url,
                suggestedName = suggestedName,
                mimeType = mimeType.orEmpty()
            )
            Toast.makeText(appContext, "Saving report to Downloads...", Toast.LENGTH_SHORT).show()
            webView.evaluateJavascript(fetchScript, null)
            return
        }
        runCatching {
            val fileName = URLUtil.guessFileName(url, contentDisposition, mimeType)
            val request = DownloadManager.Request(Uri.parse(url)).apply {
                if (!mimeType.isNullOrBlank()) setMimeType(mimeType)
                val cookies = sessionManager.getCookieManagerForAccount(account).getCookie(url)
                if (!cookies.isNullOrBlank()) addRequestHeader("Cookie", cookies)
                if (!userAgent.isNullOrBlank()) addRequestHeader("User-Agent", userAgent)
                setTitle(fileName)
                setDescription("${account.displayName} report download")
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
            }
            val dm = appContext.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            dm.enqueue(request)
            Toast.makeText(appContext, "Downloading $fileName...", Toast.LENGTH_SHORT).show()
        }.onFailure {
            runCatching {
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                appContext.startActivity(intent)
            }
        }
    }

    private fun runSafeAutofill(webView: WebView, account: TransporterAccount, force: Boolean) {
        val currentUrl = webView.url
        val allowedHost = UrlSecurityHelper.isHostAllowedForAutofill(
            currentUrl = currentUrl,
            configuredPortalUrl = account.portalUrl,
            platform = account.platform
        )
        if (!allowedHost) {
            detectLoginStateOnly(webView, account.id)
            return
        }
        if (account.username.isBlank() && account.password.isBlank()) {
            detectLoginStateOnly(webView, account.id)
            return
        }
        if (!force && filledUrlsByAccount[account.id] == currentUrl) {
            return
        }

        val script = AutofillScripts.buildFillScript(account.username, account.password)
        webView.evaluateJavascript(script) { rawResult ->
            val parsed = parseJsonStringResult(rawResult) ?: return@evaluateJavascript
            val hasLogin = parsed.optBoolean("hasLoginForm", false)
            val filledAny = parsed.optBoolean("filledUser", false) || parsed.optBoolean("filledPass", false)
            val hasVerification = parsed.optBoolean("hasVerification", false)

            if (hasLogin && filledAny && currentUrl != null) {
                filledUrlsByAccount[account.id] = currentUrl
            }

            if (!hasLogin && !hasVerification) {
                webView.evaluateJavascript(ReportDownloadHelper.installBlobDownloadHookScript, null)
                webView.evaluateJavascript(MapTouchHelper.installMapTouchFixScript, null)
            }

            callbacks.onStateChanged(account.id) {
                it.copy(
                    isLoginFormVisible = hasLogin,
                    hasVerificationWidget = hasVerification,
                    credentialsFilledNotice = hasLogin && filledAny
                )
            }
            callbacks.onSessionStatusDetected(
                account.id,
                if (hasLogin) SessionStatus.NEEDS_LOGIN else SessionStatus.ACTIVE
            )
        }
    }

    private fun detectLoginStateOnly(webView: WebView, accountId: String) {
        webView.evaluateJavascript(AutofillScripts.detectLoginPageScript) { rawResult ->
            val parsed = parseJsonStringResult(rawResult) ?: return@evaluateJavascript
            val hasLogin = parsed.optBoolean("hasLoginForm", false)
            val hasVerification = parsed.optBoolean("hasVerification", false)
            if (!hasLogin && !hasVerification) {
                webView.evaluateJavascript(ReportDownloadHelper.installBlobDownloadHookScript, null)
                webView.evaluateJavascript(MapTouchHelper.installMapTouchFixScript, null)
            }
            callbacks.onStateChanged(accountId) {
                it.copy(
                    isLoginFormVisible = hasLogin,
                    hasVerificationWidget = hasVerification
                )
            }
            callbacks.onSessionStatusDetected(
                accountId,
                if (hasLogin) SessionStatus.NEEDS_LOGIN else SessionStatus.ACTIVE
            )
        }
    }

    private fun parseJsonStringResult(raw: String?): JSONObject? {
        if (raw.isNullOrBlank() || raw == "null") return null
        return try {
            val unquoted = org.json.JSONTokener(raw).nextValue() as? String ?: return null
            JSONObject(unquoted)
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Adjusts viewport scaling for wider legacy tracking maps while keeping the
     * device's real Android System WebView User-Agent and Sec-CH-UA Client Hints
     * completely unmodified and consistent (preventing broken verification checks).
     */
    private fun applyLayoutMode(webView: WebView, wideLayout: Boolean) {
        val defaultUa = WebSettings.getDefaultUserAgent(appContext)
        if (webView.settings.userAgentString != defaultUa) {
            webView.settings.userAgentString = defaultUa
        }
        webView.settings.useWideViewPort = true
        webView.settings.loadWithOverviewMode = wideLayout
        webView.settings.textZoom = if (wideLayout) 85 else 100
    }
}
