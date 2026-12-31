package com.fleethub.tracker.ui

import android.app.Activity
import android.app.Application
import android.webkit.WebView
import androidx.lifecycle.AndroidViewModel
import com.fleethub.tracker.FleetHubApplication
import com.fleethub.tracker.data.AppSettings
import com.fleethub.tracker.data.SessionStatus
import com.fleethub.tracker.data.TrackingPlatform
import com.fleethub.tracker.data.TransporterAccount
import com.fleethub.tracker.service.KeepAliveService
import com.fleethub.tracker.web.WebTabState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

sealed interface AppScreen {
    data object Dashboard : AppScreen
    data class AddEdit(val editingAccountId: String? = null) : AppScreen
    data class Workspace(val accountId: String) : AppScreen
    data object Settings : AppScreen
}

class FleetHubViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as FleetHubApplication
    private val repository = app.repository
    val sessionManager = app.sessionManager
    val webViewPool = app.webViewPool

    val accounts: StateFlow<List<TransporterAccount>> = repository.accounts
    val settings: StateFlow<AppSettings> = repository.settings
    val tabStates: StateFlow<Map<String, WebTabState>> = app.tabStates
    val popupWebViews: StateFlow<Map<String, WebView>> = app.popupWebViews

    private val _currentScreen = MutableStateFlow<AppScreen>(AppScreen.Dashboard)
    val currentScreen: StateFlow<AppScreen> = _currentScreen.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _selectedPlatformFilter = MutableStateFlow<TrackingPlatform?>(null)
    val selectedPlatformFilter: StateFlow<TrackingPlatform?> = _selectedPlatformFilter.asStateFlow()

    private val _bannerMessage = MutableStateFlow<String?>(null)
    val bannerMessage: StateFlow<String?> = _bannerMessage.asStateFlow()

    private val _isLocked = MutableStateFlow(repository.settings.value.biometricLockEnabled)
    val isLocked: StateFlow<Boolean> = _isLocked.asStateFlow()

    private val _sessionGeneration = MutableStateFlow(0)
    val sessionGeneration: StateFlow<Int> = _sessionGeneration.asStateFlow()

    val supportsMultiProfile: Boolean
        get() = sessionManager.supportsMultiProfile

    fun setUnlocked() {
        _isLocked.value = false
    }

    fun lockIfEnabled() {
        if (settings.value.biometricLockEnabled) {
            _isLocked.value = true
        }
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun selectPlatformFilter(platform: TrackingPlatform?) {
        _selectedPlatformFilter.value = platform
    }

    fun navigateTo(screen: AppScreen) {
        _currentScreen.value = screen
    }

    fun openWorkspace(accountId: String) {
        repository.updateSessionStatus(
            accountId = accountId,
            status = app.getLatestAccount(accountId)?.lastStatus ?: SessionStatus.NEW,
            touchTimestamp = true
        )
        _currentScreen.value = AppScreen.Workspace(accountId)
    }

    fun getOrCreateWebView(account: TransporterAccount, hostActivity: Activity?): WebView {
        return webViewPool.getOrCreateWebView(account, hostActivity)
    }

    fun attachActivity(accountId: String, activity: Activity) {
        webViewPool.attachActivity(accountId, activity)
    }

    fun detachActivity(accountId: String) {
        webViewPool.detachActivity(accountId)
    }

    fun closePopup(accountId: String) {
        webViewPool.closePopup(accountId)
    }

    fun reloadPopup(accountId: String) {
        webViewPool.reloadPopup(accountId)
    }

    fun dismissPageError(accountId: String) {
        app.onStateChanged(accountId) { it.copy(pageError = null) }
    }

    fun dismissSavedReport(accountId: String) {
        app.onStateChanged(accountId) { it.copy(lastSavedReport = null) }
    }

    fun saveAccount(account: TransporterAccount, openImmediately: Boolean = false) {
        repository.saveAccount(account)
        _bannerMessage.value = "${account.displayName} saved securely"
        if (openImmediately) {
            openWorkspace(account.id)
        } else {
            _currentScreen.value = AppScreen.Dashboard
        }
    }

    fun deleteAccount(account: TransporterAccount) {
        webViewPool.destroyWebView(account.id)
        sessionManager.clearSession(account)
        repository.deleteAccount(account.id)
        app.removeTabUiState(account.id)
        _bannerMessage.value = "${account.displayName} removed"
        if ((_currentScreen.value as? AppScreen.Workspace)?.accountId == account.id) {
            _currentScreen.value = AppScreen.Dashboard
        }
    }

    fun resetSession(account: TransporterAccount) {
        webViewPool.destroyWebView(account.id)
        sessionManager.clearSession(account)
        repository.updateSessionStatus(account.id, SessionStatus.NEEDS_LOGIN, touchTimestamp = false)
        app.removeTabUiState(account.id)
        _sessionGeneration.update { it + 1 }
        _bannerMessage.value = "Session cleared for ${account.displayName}"
    }

    fun togglePinned(accountId: String) {
        repository.togglePinned(accountId)
    }

    fun toggleDesktopView(account: TransporterAccount) {
        val next = !account.useDesktopView
        repository.updateDesktopView(account.id, next)
        webViewPool.toggleDesktopView(account.copy(useDesktopView = next), next)
        _bannerMessage.value = if (next) "Wide map layout enabled" else "Standard layout enabled"
    }

    fun triggerManualAutofill(accountId: String) {
        webViewPool.triggerManualAutofill(accountId)
    }

    fun reloadTab(accountId: String) {
        if (!webViewPool.reload(accountId)) {
            app.onStateChanged(accountId) { it.copy(pageError = null) }
            _sessionGeneration.update { it + 1 }
        }
    }

    fun goHomeTab(accountId: String) {
        webViewPool.goHome(accountId)
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        repository.updateSettings(transform)
        webViewPool.setMaxLiveViews(repository.settings.value.keepTabsAliveCount)
        webViewPool.applyCacheModeToAll()
        app.syncKeepAliveService()
    }

    fun clearCacheNow(onComplete: (Long) -> Unit = {}) {
        webViewPool.clearAllCaches { freedBytes ->
            val label = com.fleethub.tracker.web.CacheManager.formatBytes(freedBytes)
            _bannerMessage.value = if (freedBytes > 0L) {
                "Cleared $label cache (logins kept safe)"
            } else {
                "Cache is already minimal (logins kept safe)"
            }
            onComplete(freedBytes)
        }
    }

    fun clearAllData() {
        val existing = accounts.value
        KeepAliveService.stop(app)
        webViewPool.destroyAll()
        sessionManager.clearAllSessions(existing)
        repository.clearAllData()
        app.clearAllTabUiState()
        _currentScreen.value = AppScreen.Dashboard
        _bannerMessage.value = "All accounts and sessions cleared"
    }

    fun consumeBannerMessage() {
        _bannerMessage.value = null
    }

    fun flushAllCookies() {
        webViewPool.flushAllCookies(accounts.value)
    }

    fun onAppStarted() {
        webViewPool.onAppStarted()
        app.syncKeepAliveService()
    }

    fun onAppStopped() {
        if (repository.settings.value.clearCacheOnExit) {
            webViewPool.clearAllCaches()
        }
        webViewPool.onAppStopped()
        app.syncKeepAliveService()
    }

    override fun onCleared() {
        // Keep live WebViews alive in FleetHubApplication when background keep-alive is enabled!
        flushAllCookies()
        val s = repository.settings.value
        if (!s.autoRefreshEnabled || !s.backgroundRefreshEnabled) {
            webViewPool.onAppStopped()
            webViewPool.destroyAll()
        }
        super.onCleared()
    }
}
