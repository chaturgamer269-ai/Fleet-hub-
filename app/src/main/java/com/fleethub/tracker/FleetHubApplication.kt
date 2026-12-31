package com.fleethub.tracker

import android.app.Application
import android.webkit.WebView
import com.fleethub.tracker.data.AccountRepository
import com.fleethub.tracker.data.SessionStatus
import com.fleethub.tracker.data.TransporterAccount
import com.fleethub.tracker.service.KeepAliveService
import com.fleethub.tracker.web.SessionManager
import com.fleethub.tracker.web.WebTabCallbacks
import com.fleethub.tracker.web.WebTabState
import com.fleethub.tracker.web.WebViewPool
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Owns the repository, session manager, and live WebViewPool at the Application
 * scope so exiting MainActivity (Back/Home/screen-off) does NOT destroy live
 * transporter tabs while background Keep-Alive refresh is enabled.
 */
class FleetHubApplication : Application(), WebTabCallbacks {
    lateinit var repository: AccountRepository
        private set

    lateinit var sessionManager: SessionManager
        private set

    lateinit var webViewPool: WebViewPool
        private set

    private val _tabStates = MutableStateFlow<Map<String, WebTabState>>(emptyMap())
    val tabStates: StateFlow<Map<String, WebTabState>> = _tabStates.asStateFlow()

    private val _popupWebViews = MutableStateFlow<Map<String, WebView>>(emptyMap())
    val popupWebViews: StateFlow<Map<String, WebView>> = _popupWebViews.asStateFlow()

    override fun onCreate() {
        super.onCreate()
        repository = AccountRepository(this)
        sessionManager = SessionManager(this, repository)
        webViewPool = WebViewPool(this, sessionManager, this).apply {
            setMaxLiveViews(repository.settings.value.keepTabsAliveCount)
        }
    }

    fun removeTabUiState(accountId: String) {
        _tabStates.update { it - accountId }
        _popupWebViews.update { it - accountId }
    }

    fun clearAllTabUiState() {
        _tabStates.value = emptyMap()
        _popupWebViews.value = emptyMap()
    }

    fun syncKeepAliveService() {
        val s = repository.settings.value
        val shouldRun = s.autoRefreshEnabled && s.backgroundRefreshEnabled
        KeepAliveService.sync(this, shouldRun)
        webViewPool.syncRefreshPolicy()
    }

    override fun onStateChanged(accountId: String, transform: (WebTabState) -> WebTabState) {
        _tabStates.update { currentMap ->
            val existing = currentMap[accountId] ?: WebTabState(accountId = accountId)
            currentMap + (accountId to transform(existing))
        }
    }

    override fun onSessionStatusDetected(accountId: String, status: SessionStatus) {
        repository.updateSessionStatus(accountId, status, touchTimestamp = false)
    }

    override fun onPopupChanged(accountId: String, popupView: WebView?) {
        _popupWebViews.update { current ->
            if (popupView == null) current - accountId else current + (accountId to popupView)
        }
    }

    override fun getLatestAccount(accountId: String): TransporterAccount? {
        return repository.accounts.value.firstOrNull { it.id == accountId }
    }

    override fun getTabState(accountId: String): WebTabState? {
        return _tabStates.value[accountId]
    }

    override fun isAutoFillEnabled(): Boolean {
        return repository.settings.value.autoFillEnabled
    }

    override fun isAutoRefreshEnabled(): Boolean {
        return repository.settings.value.autoRefreshEnabled
    }

    override fun isBackgroundRefreshEnabled(): Boolean {
        return repository.settings.value.backgroundRefreshEnabled
    }

    override fun isLowCacheMode(): Boolean {
        return repository.settings.value.lowCacheMode
    }

    override fun getAutoRefreshIntervalMinutes(): Int {
        return repository.settings.value.autoRefreshIntervalMinutes
    }

    override fun onLiveTabsChanged() {
        val s = repository.settings.value
        if (s.autoRefreshEnabled && s.backgroundRefreshEnabled) {
            KeepAliveService.sync(this, true)
        }
    }
}
