package com.fleethub.tracker.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.fleethub.tracker.data.AccountColors
import com.fleethub.tracker.data.TrackingPlatform
import com.fleethub.tracker.data.TransporterAccount
import com.fleethub.tracker.data.UrlSecurityHelper
import com.fleethub.tracker.ui.theme.BrandBlue
import com.fleethub.tracker.ui.theme.BrandNavy

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddEditAccountScreen(
    existingAccount: TransporterAccount?,
    onSave: (TransporterAccount, Boolean) -> Unit,
    onBack: () -> Unit
) {
    val isEditing = existingAccount != null

    var displayName by remember { mutableStateOf(existingAccount?.displayName.orEmpty()) }
    var selectedPlatform by remember {
        mutableStateOf(existingAccount?.platform ?: TrackingPlatform.GEOTRACKERS)
    }
    var portalUrl by remember {
        mutableStateOf(existingAccount?.portalUrl ?: TrackingPlatform.GEOTRACKERS.defaultUrl)
    }
    var customPlatformLabel by remember { mutableStateOf(existingAccount?.customPlatformLabel.orEmpty()) }
    var username by remember { mutableStateOf(existingAccount?.username.orEmpty()) }
    var password by remember { mutableStateOf(existingAccount?.password.orEmpty()) }
    var notes by remember { mutableStateOf(existingAccount?.notes.orEmpty()) }
    var selectedColor by remember {
        mutableLongStateOf(existingAccount?.colorHex ?: TrackingPlatform.GEOTRACKERS.accentHex)
    }
    var useDesktopView by remember {
        mutableStateOf(existingAccount?.useDesktopView ?: TrackingPlatform.GEOTRACKERS.defaultDesktopView)
    }
    var autoRefreshEnabled by remember { mutableStateOf(existingAccount?.autoRefreshEnabled ?: true) }
    var isPinned by remember { mutableStateOf(existingAccount?.isPinned ?: false) }
    var showPassword by remember { mutableStateOf(false) }

    var nameError by remember { mutableStateOf<String?>(null) }
    var urlError by remember { mutableStateOf<String?>(null) }
    var credError by remember { mutableStateOf<String?>(null) }

    fun validateAndSave(openNow: Boolean) {
        val cleanName = displayName.trim()
        val cleanUrl = UrlSecurityHelper.normalizeUrl(portalUrl)
        nameError = if (cleanName.isEmpty()) "Enter a name like Coldchain Logistics" else null
        urlError = if (!UrlSecurityHelper.isValidHttpUrl(cleanUrl)) {
            "Enter a valid portal URL (e.g. https://track.example.com)"
        } else {
            null
        }
        credError = if (username.isBlank() && password.isBlank()) {
            "Enter User ID and password so FleetHub can autofill"
        } else {
            null
        }
        if (nameError != null || urlError != null || credError != null) return

        val account = (existingAccount ?: TransporterAccount(
            displayName = cleanName,
            platform = selectedPlatform,
            portalUrl = cleanUrl,
            username = username,
            password = password
        )).copy(
            displayName = cleanName,
            platform = selectedPlatform,
            portalUrl = cleanUrl,
            customPlatformLabel = if (selectedPlatform == TrackingPlatform.CUSTOM) customPlatformLabel.trim() else "",
            username = username.trim(),
            password = password,
            notes = notes.trim(),
            colorHex = selectedColor,
            isPinned = isPinned,
            useDesktopView = useDesktopView,
            autoRefreshEnabled = autoRefreshEnabled
        )
        onSave(account, openNow)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = if (isEditing) "Edit Transporter" else "Add Transporter",
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold
                    )
                },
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
            // Transporter Name
            OutlinedTextField(
                value = displayName,
                onValueChange = {
                    displayName = it
                    nameError = null
                },
                label = { Text("Transporter Display Name *") },
                placeholder = { Text("e.g., Coldchain Logistics") },
                supportingText = {
                    Text(nameError ?: "Custom name shown on your dashboard (can differ from User ID)")
                },
                isError = nameError != null,
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp)
            )

            // Platform Picker
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Tracking Platform",
                    style = MaterialTheme.typography.titleMedium
                )
                val rows = TrackingPlatform.entries.chunked(2)
                rows.forEach { rowItems ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        rowItems.forEach { platform ->
                            val isSelected = selectedPlatform == platform
                            Surface(
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable {
                                        selectedPlatform = platform
                                        if (platform != TrackingPlatform.CUSTOM) {
                                            portalUrl = platform.defaultUrl
                                            useDesktopView = platform.defaultDesktopView
                                        } else if (TrackingPlatform.entries.any {
                                                it != TrackingPlatform.CUSTOM && it.defaultUrl == portalUrl
                                            }
                                        ) {
                                            portalUrl = ""
                                            useDesktopView = false
                                        }
                                        selectedColor = platform.accentHex
                                        urlError = null
                                    },
                                shape = RoundedCornerShape(12.dp),
                                color = if (isSelected) {
                                    Color(platform.accentHex).copy(alpha = 0.12f)
                                } else {
                                    MaterialTheme.colorScheme.surface
                                },
                                border = BorderStroke(
                                    width = if (isSelected) 1.8.dp else 1.dp,
                                    color = if (isSelected) Color(platform.accentHex) else MaterialTheme.colorScheme.outlineVariant
                                )
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(28.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(Color(platform.accentHex)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = platform.shortCode,
                                            color = Color.White,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    Text(
                                        text = platform.displayName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (selectedPlatform.hasCloudflareHint) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color(0xFFDBEAFE)
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            imageVector = Icons.Default.Info,
                            contentDescription = null,
                            tint = Color(0xFF1E40AF),
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "GeoTrackers uses Cloudflare verification on login. FleetHub auto-fills your saved ID & password and keeps this account's session isolated and logged in after you complete the check once.",
                            color = Color(0xFF1E3A8A),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }

            if (selectedPlatform == TrackingPlatform.CUSTOM) {
                OutlinedTextField(
                    value = customPlatformLabel,
                    onValueChange = { customPlatformLabel = it },
                    label = { Text("Site Label (Optional)") },
                    placeholder = { Text("e.g., LocoNav, WheelsEye, BlackBuck, FleetEdge") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                )
            }

            // Portal URL
            OutlinedTextField(
                value = portalUrl,
                onValueChange = {
                    portalUrl = it
                    urlError = null
                },
                label = { Text("Tracking Portal URL *") },
                placeholder = { Text("https://app.example.com/login") },
                supportingText = {
                    Text(urlError ?: "Saved credentials are ONLY autofilled on this matching domain.")
                },
                isError = urlError != null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp)
            )

            // Credentials Card
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Saved Login Credentials",
                        style = MaterialTheme.typography.titleMedium
                    )
                    OutlinedTextField(
                        value = username,
                        onValueChange = {
                            username = it
                            credError = null
                        },
                        label = { Text("User ID / Email / Mobile") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    )
                    OutlinedTextField(
                        value = password,
                        onValueChange = {
                            password = it
                            credError = null
                        },
                        label = { Text("Password") },
                        singleLine = true,
                        visualTransformation = if (showPassword) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        trailingIcon = {
                            IconButton(onClick = { showPassword = !showPassword }) {
                                Icon(
                                    imageVector = if (showPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = if (showPassword) "Hide password" else "Show password"
                                )
                            }
                        },
                        isError = credError != null,
                        supportingText = {
                            if (credError != null) {
                                Text(credError!!)
                            } else {
                                Text("Case sensitive on GeoTrackers")
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    )
                }
            }

            // Notes
            OutlinedTextField(
                value = notes,
                onValueChange = { notes = it },
                label = { Text("Notes (Optional)") },
                placeholder = { Text("e.g., Reefer trucks · Delhi–Mumbai · Ops contact") },
                minLines = 2,
                maxLines = 3,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp)
            )

            // Color Picker
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Badge Color",
                    style = MaterialTheme.typography.titleMedium
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    AccountColors.palette.forEach { hex ->
                        val active = selectedColor == hex
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(Color(hex))
                                .then(
                                    if (active) Modifier.border(3.dp, MaterialTheme.colorScheme.onBackground, CircleShape)
                                    else Modifier
                                )
                                .clickable { selectedColor = hex },
                            contentAlignment = Alignment.Center
                        ) {
                            if (active) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Toggles
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Wide map layout by default", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text("Zooms legacy portals like GeoTrackers to fit phone width", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = useDesktopView, onCheckedChange = { useDesktopView = it })
                    }
                    Spacer(Modifier.height(4.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Pin to top of dashboard", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text("Keep priority fleets first in the list", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = isPinned, onCheckedChange = { isPinned = it })
                    }
                    Spacer(Modifier.height(4.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Auto-refresh this tab", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text("Refreshes while FleetHub is open to keep the session active", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = autoRefreshEnabled, onCheckedChange = { autoRefreshEnabled = it })
                    }
                }
            }

            // Security assurance
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = Color(0xFFD1FAE5)
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Lock,
                        contentDescription = null,
                        tint = Color(0xFF065F46),
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Encrypted locally with Android Keystore AES-256. Never uploaded or included in cloud backups.",
                        color = Color(0xFF065F46),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }

            // Save CTAs
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = { validateAndSave(openNow = false) },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(if (isEditing) "Save Changes" else "Save Only")
                }
                Button(
                    onClick = { validateAndSave(openNow = true) },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Save & Open", fontWeight = FontWeight.SemiBold)
                }
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}
