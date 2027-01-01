package com.fleethub.tracker.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.fleethub.tracker.data.AppSettings
import com.fleethub.tracker.ui.components.ConfirmActionDialog
import com.fleethub.tracker.ui.theme.BrandNavy
import com.fleethub.tracker.ui.theme.DangerRed
import com.fleethub.tracker.ui.theme.StatusAmber
import com.fleethub.tracker.ui.theme.StatusGreen
import com.fleethub.tracker.web.CacheManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settings: AppSettings,
    supportsMultiProfile: Boolean,
    canUseBiometric: Boolean,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onClearCacheNow: ((Long) -> Unit) -> Unit,
    onClearAllData: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var confirmClearAll by remember { mutableStateOf(false) }
    var cacheSizeBytes by remember { mutableLongStateOf(-1L) }

    LaunchedEffect(Unit) {
        cacheSizeBytes = withContext(Dispatchers.IO) {
            CacheManager.calculateSafeCacheBytes(context)
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Settings", color = Color.White, fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = Color.White
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = BrandNavy)
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            SectionTitle("Security & Privacy")
            SettingsCard {
                ToggleRow(
                    icon = Icons.Default.Fingerprint,
                    title = "App Lock (Biometric / PIN)",
                    subtitle = if (canUseBiometric) {
                        "Ask fingerprint, face, or screen lock when opening FleetHub"
                    } else {
                        "Set up a screen lock or fingerprint in Android Settings first"
                    },
                    checked = settings.biometricLockEnabled && canUseBiometric,
                    enabled = canUseBiometric,
                    onCheckedChange = { checked ->
                        onUpdateSettings { it.copy(biometricLockEnabled = checked) }
                    }
                )
                Spacer(Modifier.height(10.dp))
                ToggleRow(
                    icon = Icons.Default.Security,
                    title = "Block Screenshots & Previews",
                    subtitle = "Hides transporter screens in Recents and prevents screenshots",
                    checked = settings.screenshotProtectionEnabled,
                    enabled = true,
                    onCheckedChange = { checked ->
                        onUpdateSettings { it.copy(screenshotProtectionEnabled = checked) }
                    }
                )
            }

            SectionTitle("Login & Sessions")
            SettingsCard {
                ToggleRow(
                    icon = Icons.Default.Key,
                    title = "Auto-fill saved login",
                    subtitle = "Populates User ID & Password when a matching portal shows a login form. Never auto-submits or bypasses verification.",
                    checked = settings.autoFillEnabled,
                    enabled = true,
                    onCheckedChange = { checked ->
                        onUpdateSettings { it.copy(autoFillEnabled = checked) }
                    }
                )

                Spacer(Modifier.height(14.dp))
                ToggleRow(
                    icon = Icons.Default.Refresh,
                    title = "Auto-refresh active tabs",
                    subtitle = "Keeps live transporter tabs refreshed while FleetHub is open on screen. Pauses in background and skips login/verification pages.",
                    checked = settings.autoRefreshEnabled,
                    enabled = true,
                    onCheckedChange = { checked ->
                        onUpdateSettings { it.copy(autoRefreshEnabled = checked) }
                    }
                )
                if (settings.autoRefreshEnabled) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "Refresh interval",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        com.fleethub.tracker.data.AutoRefreshPolicy.intervalChoicesMinutes.forEach { mins ->
                            FilterChip(
                                selected = settings.autoRefreshIntervalMinutes == mins,
                                onClick = {
                                    onUpdateSettings { it.copy(autoRefreshIntervalMinutes = mins) }
                                },
                                label = { Text("${mins}m") }
                            )
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    ToggleRow(
                        icon = Icons.Default.Refresh,
                        title = "Keep refreshing in background",
                        subtitle = "Shows a quiet notification (with Refresh Now & Stop) so live tabs keep refreshing after you exit FleetHub.",
                        checked = settings.backgroundRefreshEnabled,
                        enabled = true,
                        onCheckedChange = { checked ->
                            onUpdateSettings { it.copy(backgroundRefreshEnabled = checked) }
                        }
                    )

                    if (settings.backgroundRefreshEnabled) {
                        val ctx = androidx.compose.ui.platform.LocalContext.current
                        Spacer(Modifier.height(6.dp))
                        OutlinedButton(
                            onClick = {
                                val appDetailsIntent = android.content.Intent(
                                    android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    android.net.Uri.parse("package:${ctx.packageName}")
                                ).apply {
                                    addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                                runCatching { ctx.startActivity(appDetailsIntent) }
                            },
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("Open App Battery Settings (set Unrestricted)")
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))
                Text(
                    text = "Live tabs kept ready in memory",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    text = "Tabs kept in memory stay ready for instant switching and foreground auto-refresh.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(2, 4, 6, 8, 10).forEach { count ->
                        FilterChip(
                            selected = settings.keepTabsAliveCount == count,
                            onClick = {
                                onUpdateSettings { it.copy(keepTabsAliveCount = count) }
                            },
                            label = { Text("$count") }
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = if (supportsMultiProfile) Icons.Default.CheckCircle else Icons.Default.Info,
                        contentDescription = null,
                        tint = if (supportsMultiProfile) StatusGreen else StatusAmber,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = if (supportsMultiProfile) {
                            "WebView Multi-Profile Isolation: Supported (each transporter has a completely separate persistent session)."
                        } else {
                            "WebView Multi-Profile not available on this device's WebView version. Encrypted cookie-jar switching is active."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            SectionTitle("Storage & Cache")
            SettingsCard {
                Text(
                    text = "Cache cleanup when leaving app",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    text = "Smart (≤25 MB) saves battery by reusing small app files during 40m refreshes while keeping storage tiny. Logins & cookies are always kept safe.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    com.fleethub.tracker.data.CacheCleanupPolicy.entries.forEach { policy ->
                        FilterChip(
                            selected = settings.cacheCleanupPolicy == policy,
                            onClick = {
                                onUpdateSettings {
                                    it.copy(
                                        cacheCleanupPolicy = policy,
                                        clearCacheOnExit = policy != com.fleethub.tracker.data.CacheCleanupPolicy.OFF
                                    )
                                }
                            },
                            label = { Text(policy.label) }
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                ToggleRow(
                    icon = Icons.Default.Info,
                    title = "Strict no-cache mode",
                    subtitle = "Disables disk caching completely (uses minimal storage, but increases mobile data & battery usage).",
                    checked = settings.lowCacheMode,
                    enabled = true,
                    onCheckedChange = { checked ->
                        onUpdateSettings { it.copy(lowCacheMode = checked) }
                    }
                )
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = if (cacheSizeBytes < 0L) {
                            "Temporary cache: calculating..."
                        } else {
                            "Temporary cache: ${CacheManager.formatBytes(cacheSizeBytes)}"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(
                        onClick = {
                            onClearCacheNow {
                                cacheSizeBytes = CacheManager.calculateSafeCacheBytes(context)
                            }
                        },
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("Clear Cache Now")
                    }
                }
            }

            SectionTitle("How FleetHub Works")
            SettingsCard {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    InfoPoint("1. Custom Names", "Name accounts clearly (e.g., Coldchain Logistics) independent of the transporter's login ID.")
                    InfoPoint("2. Isolated Logins", "Staying logged into multiple GeoTrackers or Fleetx accounts simultaneously will not log the others out.")
                    InfoPoint("3. Verification Friendly", "When a portal shows Cloudflare verification (like GeoTrackers), FleetHub fills your saved credentials and waits for you to complete the check and tap Login.")
                    InfoPoint("4. Multi-Site Support", "Use GeoTrackers, GeoTrackers (.in), Fleetx, or Custom Site for any tracking portal URL.")
                }
            }

            SectionTitle("Data Management")
            OutlinedButton(
                onClick = { confirmClearAll = true },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = DangerRed),
                border = BorderStroke(1.dp, DangerRed.copy(alpha = 0.5f))
            ) {
                Icon(Icons.Default.DeleteForever, contentDescription = null)
                Spacer(Modifier.size(8.dp))
                Text("Clear All Accounts & Sessions", fontWeight = FontWeight.SemiBold)
            }

            Spacer(Modifier.height(12.dp))
        }
    }

    if (confirmClearAll) {
        ConfirmActionDialog(
            title = "Clear all FleetHub data?",
            message = "This permanently deletes every saved transporter login, password, note, and active session on this device. This cannot be undone.",
            confirmText = "Clear Everything",
            isDestructive = true,
            onConfirm = {
                confirmClearAll = false
                onClearAllData()
            },
            onDismiss = { confirmClearAll = false }
        )
    }
}

@Composable
private fun SectionTitle(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary
    )
}

@Composable
private fun SettingsCard(content: @Composable () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            content()
        }
    }
}

@Composable
private fun ToggleRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(22.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(text = subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
    }
}

@Composable
private fun InfoPoint(title: String, body: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(text = title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
        Text(text = body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
