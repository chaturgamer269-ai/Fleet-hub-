package com.fleethub.tracker.web

import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import androidx.webkit.Profile
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.fleethub.tracker.data.AccountRepository
import com.fleethub.tracker.data.TrackingPlatform
import com.fleethub.tracker.data.TransporterAccount

/**
 * Manages isolated persistent browser sessions per transporter account.
 *
 * On modern Android System WebView (114+), uses [ProfileStore] so every transporter
 * gets its own completely isolated CookieManager, localStorage, sessionStorage,
 * IndexedDB, and cache. On older WebViews without MULTI_PROFILE, falls back to
 * saving and restoring per-account cookies in Android Keystore-encrypted storage.
 */
class SessionManager(
    private val context: Context,
    private val repository: AccountRepository
) {
    val supportsMultiProfile: Boolean
        get() = runCatching {
            WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)
        }.getOrDefault(false)

    private var activeFallbackAccountId: String? = null

    fun attachProfileIfSupported(webView: WebView, account: TransporterAccount) {
        if (!supportsMultiProfile) return
        val profileStore = ProfileStore.getInstance()
        profileStore.getOrCreateProfile(account.profileName)
        WebViewCompat.setProfile(webView, account.profileName)
    }

    fun getCookieManagerForAccount(account: TransporterAccount): CookieManager {
        return if (supportsMultiProfile) {
            val profile: Profile = ProfileStore.getInstance().getOrCreateProfile(account.profileName)
            profile.cookieManager
        } else {
            CookieManager.getInstance()
        }
    }

    fun flushCookies(account: TransporterAccount) {
        runCatching {
            val cm = getCookieManagerForAccount(account)
            cm.flush()
            if (!supportsMultiProfile && activeFallbackAccountId == account.id) {
                snapshotFallbackCookies(account)
            }
        }
    }

    /** Called before switching accounts on devices lacking MULTI_PROFILE support. */
    fun prepareFallbackSession(nextAccount: TransporterAccount, previousAccount: TransporterAccount?) {
        if (supportsMultiProfile) return
        if (previousAccount != null && previousAccount.id != nextAccount.id) {
            snapshotFallbackCookies(previousAccount)
        }
        val cm = CookieManager.getInstance()
        cm.removeAllCookies {
            val saved = repository.loadFallbackCookies(nextAccount.id)
            saved.forEach { (originUrl, headerValue) ->
                headerValue.split(";").forEach { singleCookie ->
                    val trimmed = singleCookie.trim()
                    if (trimmed.isNotEmpty()) {
                        cm.setCookie(originUrl, trimmed)
                    }
                }
            }
            cm.flush()
        }
        activeFallbackAccountId = nextAccount.id
    }

    private fun snapshotFallbackCookies(account: TransporterAccount) {
        val cm = CookieManager.getInstance()
        val origins = relevantCookieUrls(account)
        val map = mutableMapOf<String, String>()
        origins.forEach { url ->
            val value = cm.getCookie(url)
            if (!value.isNullOrBlank()) {
                map[url] = value
            }
        }
        repository.saveFallbackCookies(account.id, map)
    }

    private fun relevantCookieUrls(account: TransporterAccount): List<String> {
        val urls = mutableListOf(account.portalUrl)
        if (account.platform == TrackingPlatform.GEOTRACKERS ||
            account.platform == TrackingPlatform.GEOTRACKERS_IN
        ) {
            urls.add("https://www.geotrackers.com")
            urls.add("https://www.geotrackers.in")
            urls.add("https://www.geotrackers.com/GTWeb")
            urls.add("https://www.geotrackers.in/GTWeb")
        }
        return urls.distinct()
    }

    fun clearSession(account: TransporterAccount) {
        if (supportsMultiProfile) {
            runCatching {
                val store = ProfileStore.getInstance()
                val profile = store.getProfile(account.profileName)
                if (profile != null) {
                    profile.cookieManager.removeAllCookies(null)
                    profile.cookieManager.flush()
                    profile.webStorage.deleteAllData()
                }
                // Best-effort profile deletion; succeeds once its WebView is destroyed.
                store.deleteProfile(account.profileName)
            }
        } else {
            repository.removeFallbackCookies(account.id)
            if (activeFallbackAccountId == account.id) {
                runCatching {
                    CookieManager.getInstance().removeAllCookies(null)
                    CookieManager.getInstance().flush()
                    WebStorage.getInstance().deleteAllData()
                }
                activeFallbackAccountId = null
            }
        }
    }

    fun clearAllSessions(accounts: List<TransporterAccount>) {
        if (supportsMultiProfile) {
            val store = ProfileStore.getInstance()
            accounts.forEach { acct ->
                runCatching {
                    val profile = store.getProfile(acct.profileName)
                    profile?.cookieManager?.removeAllCookies(null)
                    profile?.cookieManager?.flush()
                    profile?.webStorage?.deleteAllData()
                    store.deleteProfile(acct.profileName)
                }
            }
        } else {
            runCatching {
                CookieManager.getInstance().removeAllCookies(null)
                CookieManager.getInstance().flush()
                WebStorage.getInstance().deleteAllData()
            }
            activeFallbackAccountId = null
        }
    }
}
