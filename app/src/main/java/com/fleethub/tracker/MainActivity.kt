package com.fleethub.tracker

import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fleethub.tracker.security.BiometricHelper
import com.fleethub.tracker.ui.AppScreen
import com.fleethub.tracker.ui.FleetHubViewModel
import com.fleethub.tracker.ui.screens.AddEditAccountScreen
import com.fleethub.tracker.ui.screens.DashboardScreen
import com.fleethub.tracker.ui.screens.SettingsScreen
import com.fleethub.tracker.ui.screens.TrackerWorkspaceScreen
import com.fleethub.tracker.ui.theme.BrandBlue
import com.fleethub.tracker.ui.theme.BrandNavy
import com.fleethub.tracker.ui.theme.FleetHubTheme

class MainActivity : FragmentActivity() {
    private val viewModel: FleetHubViewModel by viewModels()
    private var wentToBackground = false
    private var askedNotificationPermission = false

    private val notificationPermissionLauncher =
        registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) {
            // Even if denied, KeepAliveService still runs; notification just stays hidden.
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            FleetHubTheme {
                val accounts by viewModel.accounts.collectAsStateWithLifecycle()
                val settings by viewModel.settings.collectAsStateWithLifecycle()
                val currentScreen by viewModel.currentScreen.collectAsStateWithLifecycle()
                val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
                val selectedFilter by viewModel.selectedPlatformFilter.collectAsStateWithLifecycle()
                val tabStates by viewModel.tabStates.collectAsStateWithLifecycle()
                val bannerMessage by viewModel.bannerMessage.collectAsStateWithLifecycle()
                val isLocked by viewModel.isLocked.collectAsStateWithLifecycle()
                val sessionGeneration by viewModel.sessionGeneration.collectAsStateWithLifecycle()
                val popupWebViews by viewModel.popupWebViews.collectAsStateWithLifecycle()

                LaunchedEffect(settings.screenshotProtectionEnabled) {
                    if (settings.screenshotProtectionEnabled) {
                        window.setFlags(
                            WindowManager.LayoutParams.FLAG_SECURE,
                            WindowManager.LayoutParams.FLAG_SECURE
                        )
                    } else {
                        window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    }
                }

                LaunchedEffect(settings.autoRefreshEnabled, settings.backgroundRefreshEnabled) {
                    if (settings.autoRefreshEnabled &&
                        settings.backgroundRefreshEnabled &&
                        !askedNotificationPermission &&
                        android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU
                    ) {
                        val granted = androidx.core.content.ContextCompat.checkSelfPermission(
                            this@MainActivity,
                            android.Manifest.permission.POST_NOTIFICATIONS
                        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
                        if (!granted) {
                            askedNotificationPermission = true
                            notificationPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }
                }

                LaunchedEffect(bannerMessage) {
                    bannerMessage?.let { msg ->
                        Toast.makeText(this@MainActivity, msg, Toast.LENGTH_SHORT).show()
                        viewModel.consumeBannerMessage()
                    }
                }

                if (isLocked && settings.biometricLockEnabled && BiometricHelper.canAuthenticate(this@MainActivity)) {
                    LaunchedEffect(Unit) {
                        promptUnlock()
                    }
                    LockScreen(onUnlockClick = { promptUnlock() })
                } else {
                    when (val screen = currentScreen) {
                        AppScreen.Dashboard -> {
                            DashboardScreen(
                                accounts = accounts,
                                searchQuery = searchQuery,
                                selectedFilter = selectedFilter,
                                supportsMultiProfile = viewModel.supportsMultiProfile,
                                onSearchChange = viewModel::updateSearchQuery,
                                onFilterSelect = viewModel::selectPlatformFilter,
                                onOpenAccount = { acct -> viewModel.openWorkspace(acct.id) },
                                onAddAccount = { viewModel.navigateTo(AppScreen.AddEdit(null)) },
                                onEditAccount = { acct -> viewModel.navigateTo(AppScreen.AddEdit(acct.id)) },
                                onTogglePin = { acct -> viewModel.togglePinned(acct.id) },
                                onResetSession = viewModel::resetSession,
                                onDeleteAccount = viewModel::deleteAccount,
                                onOpenSettings = { viewModel.navigateTo(AppScreen.Settings) }
                            )
                        }

                        is AppScreen.AddEdit -> {
                            val existing = screen.editingAccountId?.let { id ->
                                accounts.firstOrNull { it.id == id }
                            }
                            AddEditAccountScreen(
                                existingAccount = existing,
                                onSave = { account, openNow ->
                                    viewModel.saveAccount(account, openImmediately = openNow)
                                },
                                onBack = { viewModel.navigateTo(AppScreen.Dashboard) }
                            )
                        }

                        is AppScreen.Workspace -> {
                            val activeAccount = accounts.firstOrNull { it.id == screen.accountId }
                            if (activeAccount == null) {
                                LaunchedEffect(Unit) { viewModel.navigateTo(AppScreen.Dashboard) }
                            } else {
                                TrackerWorkspaceScreen(
                                    activeAccount = activeAccount,
                                    allAccounts = accounts,
                                    sessionGeneration = sessionGeneration,
                                    tabState = tabStates[activeAccount.id],
                                    popupWebView = popupWebViews[activeAccount.id],
                                    getOrCreateWebView = viewModel::getOrCreateWebView,
                                    onAttachActivity = viewModel::attachActivity,
                                    onDetachActivity = viewModel::detachActivity,
                                    onSwitchAccount = { acct -> viewModel.openWorkspace(acct.id) },
                                    onBackToDashboard = { viewModel.navigateTo(AppScreen.Dashboard) },
                                    onTriggerFill = viewModel::triggerManualAutofill,
                                    onReload = viewModel::reloadTab,
                                    onReloadPopup = viewModel::reloadPopup,
                                    onClosePopup = viewModel::closePopup,
                                    onDismissError = viewModel::dismissPageError,
                                    onDismissSavedReport = viewModel::dismissSavedReport,
                                    onGoHome = viewModel::goHomeTab,
                                    onToggleDesktopView = viewModel::toggleDesktopView,
                                    onEditAccount = { acct -> viewModel.navigateTo(AppScreen.AddEdit(acct.id)) },
                                    onResetSession = viewModel::resetSession
                                )
                            }
                        }

                        AppScreen.Settings -> {
                            SettingsScreen(
                                settings = settings,
                                supportsMultiProfile = viewModel.supportsMultiProfile,
                                canUseBiometric = BiometricHelper.canAuthenticate(this@MainActivity),
                                onUpdateSettings = viewModel::updateSettings,
                                onClearCacheNow = viewModel::clearCacheNow,
                                onClearAllData = viewModel::clearAllData,
                                onBack = { viewModel.navigateTo(AppScreen.Dashboard) }
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onPause() {
        super.onPause()
        viewModel.flushAllCookies()
    }

    override fun onStop() {
        super.onStop()
        viewModel.onAppStopped()
        viewModel.flushAllCookies()
        wentToBackground = true
    }

    override fun onStart() {
        super.onStart()
        viewModel.onAppStarted()
        if (wentToBackground) {
            wentToBackground = false
            viewModel.lockIfEnabled()
        }
    }

    private fun promptUnlock() {
        BiometricHelper.authenticate(
            activity = this,
            onSuccess = { viewModel.setUnlocked() },
            onError = { msg ->
                Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
            }
        )
    }
}

@Composable
private fun LockScreen(onUnlockClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BrandNavy)
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(84.dp)
                .clip(CircleShape)
                .background(BrandBlue.copy(alpha = 0.25f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.Fingerprint,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(46.dp)
            )
        }
        Spacer(Modifier.height(20.dp))
        Text(
            text = "FleetHub is locked",
            color = Color.White,
            style = MaterialTheme.typography.headlineSmall
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Verify your identity to view your saved transporter tracking accounts.",
            color = Color(0xFFCBD5E1),
            style = MaterialTheme.typography.bodyMedium
        )
        Spacer(Modifier.height(28.dp))
        Button(
            onClick = onUnlockClick,
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(containerColor = BrandBlue)
        ) {
            Text("Unlock FleetHub", color = Color.White, fontWeight = FontWeight.SemiBold)
        }
    }
}
