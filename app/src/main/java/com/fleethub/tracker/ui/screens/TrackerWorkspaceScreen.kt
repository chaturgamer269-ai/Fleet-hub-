package com.fleethub.tracker.ui.screens

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.view.ViewGroup
import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.fleethub.tracker.data.SessionStatus
import com.fleethub.tracker.data.TransporterAccount
import com.fleethub.tracker.data.UrlSecurityHelper
import com.fleethub.tracker.ui.components.ConfirmActionDialog
import com.fleethub.tracker.ui.components.TransporterAvatar
import com.fleethub.tracker.ui.theme.BrandBlue
import com.fleethub.tracker.ui.theme.BrandNavy
import com.fleethub.tracker.ui.theme.StatusAmber
import com.fleethub.tracker.ui.theme.StatusGreen
import com.fleethub.tracker.ui.theme.StatusSlate
import com.fleethub.tracker.web.WebTabState

@Composable
fun TrackerWorkspaceScreen(
    activeAccount: TransporterAccount,
    allAccounts: List<TransporterAccount>,
    sessionGeneration: Int,
    tabState: WebTabState?,
    popupWebView: WebView?,
    getOrCreateWebView: (TransporterAccount, Activity?) -> WebView,
    onAttachActivity: (String, Activity) -> Unit,
    onDetachActivity: (String) -> Unit,
    onSwitchAccount: (TransporterAccount) -> Unit,
    onBackToDashboard: () -> Unit,
    onTriggerFill: (String) -> Unit,
    onReload: (String) -> Unit,
    onReloadPopup: (String) -> Unit,
    onClosePopup: (String) -> Unit,
    onDismissError: (String) -> Unit,
    onDismissSavedReport: (String) -> Unit,
    onGoHome: (String) -> Unit,
    onToggleDesktopView: (TransporterAccount) -> Unit,
    onEditAccount: (TransporterAccount) -> Unit,
    onResetSession: (TransporterAccount) -> Unit
) {
    val context = LocalContext.current
    val activity = context as? Activity
    var menuExpanded by remember { mutableStateOf(false) }
    var fullScreen by remember { mutableStateOf(false) }
    var dismissBannerForUrl by remember(activeAccount.id) { mutableStateOf<String?>(null) }
    var confirmReset by remember { mutableStateOf(false) }

    val webViewRef = remember(activeAccount.id) { mutableStateOf<WebView?>(null) }

    DisposableEffect(activeAccount.id, activity) {
        if (activity != null) {
            onAttachActivity(activeAccount.id, activity)
        }
        onDispose {
            onDetachActivity(activeAccount.id)
        }
    }

    BackHandler {
        val wv = webViewRef.value
        when {
            popupWebView != null && popupWebView.canGoBack() -> popupWebView.goBack()
            popupWebView != null -> onClosePopup(activeAccount.id)
            fullScreen -> fullScreen = false
            wv != null && wv.canGoBack() -> wv.goBack()
            else -> onBackToDashboard()
        }
    }

    val currentHost = remember(tabState?.currentUrl, activeAccount.portalUrl) {
        UrlSecurityHelper.extractHost(tabState?.currentUrl.orEmpty())
            .ifBlank { UrlSecurityHelper.extractHost(activeAccount.portalUrl) }
    }

    val showAutofillBanner = !fullScreen &&
        popupWebView == null &&
        tabState != null &&
        (tabState.isLoginFormVisible || tabState.credentialsFilledNotice) &&
        dismissBannerForUrl != tabState.currentUrl

    val pageError = tabState?.pageError

    val sortedSwitcherAccounts = remember(allAccounts) {
        allAccounts.sortedWith(
            compareByDescending<TransporterAccount> { it.isPinned }
                .thenByDescending { it.lastOpenedAt }
                .thenBy { it.displayName.lowercase() }
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(BrandNavy)
            .statusBarsPadding()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            AnimatedVisibility(visible = !fullScreen) {
                Column {
                    // Top Workspace Toolbar
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp)
                            .background(BrandNavy)
                            .padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = onBackToDashboard) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Dashboard",
                                tint = Color.White
                            )
                        }

                        TransporterAvatar(
                            initials = activeAccount.initials,
                            colorHex = activeAccount.colorHex,
                            size = 32.dp
                        )
                        Spacer(Modifier.width(9.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = activeAccount.displayName,
                                color = Color.White,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${activeAccount.effectivePlatformLabel} · $currentHost",
                                color = Color(0xFFBFDBFE),
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        IconButton(onClick = {
                            dismissBannerForUrl = null
                            onTriggerFill(activeAccount.id)
                        }) {
                            Icon(
                                imageVector = Icons.Default.Key,
                                contentDescription = "Fill saved login",
                                tint = Color(0xFFFDE68A)
                            )
                        }

                        IconButton(onClick = { onReload(activeAccount.id) }) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Reload",
                                tint = Color.White
                            )
                        }

                        Box {
                            IconButton(onClick = { menuExpanded = true }) {
                                Icon(
                                    imageVector = Icons.Default.MoreVert,
                                    contentDescription = "More actions",
                                    tint = Color.White
                                )
                            }
                            DropdownMenu(
                                expanded = menuExpanded,
                                onDismissRequest = { menuExpanded = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Fill Login Credentials") },
                                    leadingIcon = { Icon(Icons.Default.Key, contentDescription = null) },
                                    onClick = {
                                        menuExpanded = false
                                        dismissBannerForUrl = null
                                        onTriggerFill(activeAccount.id)
                                    }
                                )
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            if (activeAccount.useDesktopView) "Standard Layout"
                                            else "Wide Map Layout"
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = if (activeAccount.useDesktopView) Icons.Default.Smartphone else Icons.Default.Computer,
                                            contentDescription = null
                                        )
                                    },
                                    onClick = {
                                        menuExpanded = false
                                        onToggleDesktopView(activeAccount)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Portal Home") },
                                    leadingIcon = { Icon(Icons.Default.Home, contentDescription = null) },
                                    onClick = {
                                        menuExpanded = false
                                        onGoHome(activeAccount.id)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Back") },
                                    enabled = tabState?.canGoBack == true,
                                    leadingIcon = { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null) },
                                    onClick = {
                                        menuExpanded = false
                                        webViewRef.value?.goBack()
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Forward") },
                                    enabled = tabState?.canGoForward == true,
                                    leadingIcon = { Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null) },
                                    onClick = {
                                        menuExpanded = false
                                        webViewRef.value?.goForward()
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Full-Screen Map") },
                                    leadingIcon = { Icon(Icons.Default.Fullscreen, contentDescription = null) },
                                    onClick = {
                                        menuExpanded = false
                                        fullScreen = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Edit Login Details") },
                                    leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) },
                                    onClick = {
                                        menuExpanded = false
                                        onEditAccount(activeAccount)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Open in External Browser") },
                                    leadingIcon = { Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null) },
                                    onClick = {
                                        menuExpanded = false
                                        val url = tabState?.currentUrl.orEmpty().ifBlank { activeAccount.portalUrl }
                                        runCatching {
                                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                        }
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Reset This Session", color = MaterialTheme.colorScheme.error) },
                                    leadingIcon = {
                                        Icon(
                                            Icons.Default.DeleteSweep,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                    },
                                    onClick = {
                                        menuExpanded = false
                                        confirmReset = true
                                    }
                                )
                            }
                        }
                    }

                    // 1-Tap Transporter Quick Switcher Bar
                    if (sortedSwitcherAccounts.size > 1) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(Color(0xFF152548))
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            sortedSwitcherAccounts.forEach { acct ->
                                val selected = acct.id == activeAccount.id
                                val statusColor = when (acct.lastStatus) {
                                    SessionStatus.ACTIVE, SessionStatus.SAVED -> StatusGreen
                                    SessionStatus.NEEDS_LOGIN -> StatusAmber
                                    SessionStatus.NEW -> StatusSlate
                                }
                                Surface(
                                    modifier = Modifier.clickable {
                                        if (!selected) onSwitchAccount(acct)
                                    },
                                    shape = RoundedCornerShape(50),
                                    color = if (selected) BrandBlue else Color.White.copy(alpha = 0.10f),
                                    border = if (selected) BorderStroke(1.dp, Color(0xFF93C5FD)) else null
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(7.dp)
                                                .clip(CircleShape)
                                                .background(statusColor)
                                        )
                                        Text(
                                            text = acct.displayName,
                                            color = Color.White,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Loading Progress Indicator
            if (tabState?.isLoading == true && tabState.progress in 1..99) {
                LinearProgressIndicator(
                    progress = { tabState.progress / 100f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp),
                    color = Color(0xFF60A5FA),
                    trackColor = Color(0xFF1E3A8A)
                )
            }

            // Page / Network / Renderer Error Recovery Banner
            AnimatedVisibility(visible = !pageError.isNullOrBlank()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = Color(0xFFFEE2E2)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.ErrorOutline,
                            contentDescription = null,
                            tint = Color(0xFFB91C1C),
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = pageError.orEmpty(),
                            color = Color(0xFF7F1D1D),
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { onReload(activeAccount.id) }) {
                            Text("Retry", fontWeight = FontWeight.Bold, color = Color(0xFFB91C1C))
                        }
                        IconButton(
                            onClick = { onDismissError(activeAccount.id) },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Dismiss",
                                tint = Color(0xFF991B1B),
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }

            // Helpful non-bypassing autofill notice banner
            AnimatedVisibility(visible = showAutofillBanner) {
                val noticeText = when {
                    tabState?.credentialsFilledNotice == true && tabState.hasVerificationWidget ->
                        "ID & password filled. Complete the verification check and tap Login — session will stay saved."
                    tabState?.credentialsFilledNotice == true ->
                        "ID & password filled. Tap Login to open your live tracking screen."
                    else ->
                        "Login screen detected. Tap Fill Login to populate your saved ID & password."
                }
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = Color(0xFFFEF3C7)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Key,
                            contentDescription = null,
                            tint = Color(0xFFB45309),
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = noticeText,
                            color = Color(0xFF78350F),
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f)
                        )
                        if (tabState?.credentialsFilledNotice != true) {
                            TextButton(onClick = { onTriggerFill(activeAccount.id) }) {
                                Text("Fill", fontWeight = FontWeight.Bold, color = Color(0xFFB45309))
                            }
                        } else if (tabState.hasVerificationWidget) {
                            TextButton(onClick = {
                                val url = tabState.currentUrl.ifBlank { activeAccount.portalUrl }
                                runCatching {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                }
                            }) {
                                Text("Browser", fontWeight = FontWeight.Bold, color = Color(0xFFB45309))
                            }
                        }
                        IconButton(
                            onClick = { dismissBannerForUrl = tabState?.currentUrl },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Dismiss",
                                tint = Color(0xFF92400E),
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }

            // Isolated WebView Container
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .background(Color.White)
            ) {
                key(activeAccount.id, sessionGeneration) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = {
                            getOrCreateWebView(activeAccount, activity).also { wv ->
                                wv.layoutParams = ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                                webViewRef.value = wv
                            }
                        },
                        update = { wv ->
                            webViewRef.value = wv
                        }
                    )
                }

                if (fullScreen) {
                    SmallFloatingActionButton(
                        onClick = { fullScreen = false },
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(12.dp),
                        containerColor = BrandNavy.copy(alpha = 0.88f),
                        contentColor = Color.White
                    ) {
                        Icon(
                            imageVector = Icons.Default.FullscreenExit,
                            contentDescription = "Exit full screen"
                        )
                    }
                }
            }
        }

        // Real Child / Popup Window Overlay (same isolated profile!) for Trip History, Reports & Date Pickers
        if (popupWebView != null) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(BrandNavy)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .background(Color(0xFF152548))
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = {
                            if (popupWebView.canGoBack()) {
                                popupWebView.goBack()
                            } else {
                                onClosePopup(activeAccount.id)
                            }
                        }
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back or close report",
                            tint = Color.White
                        )
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = tabState?.popupTitle.orEmpty().ifBlank { "Report Window" },
                            color = Color.White,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val popupHost = UrlSecurityHelper.extractHost(tabState?.popupUrl.orEmpty())
                        if (popupHost.isNotBlank()) {
                            Text(
                                text = "${activeAccount.displayName} · $popupHost",
                                color = Color(0xFFBFDBFE),
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    IconButton(onClick = { onReloadPopup(activeAccount.id) }) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Reload report",
                            tint = Color.White
                        )
                    }

                    if (!tabState?.popupUrl.isNullOrBlank() &&
                        (tabState?.popupUrl?.startsWith("http") == true)
                    ) {
                        IconButton(onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse(tabState.popupUrl))
                                )
                            }
                        }) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                contentDescription = "Open in browser",
                                tint = Color.White
                            )
                        }
                    }

                    IconButton(onClick = { onClosePopup(activeAccount.id) }) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close report window",
                            tint = Color.White
                        )
                    }
                }

                if (tabState?.popupLoading == true && tabState.popupProgress in 1..99) {
                    LinearProgressIndicator(
                        progress = { tabState.popupProgress / 100f },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp),
                        color = Color(0xFF60A5FA),
                        trackColor = Color(0xFF1E3A8A)
                    )
                }

                key(popupWebView) {
                    AndroidView(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .background(Color.White),
                        factory = {
                            (popupWebView.parent as? ViewGroup)?.removeView(popupWebView)
                            popupWebView.layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                            popupWebView
                        }
                    )
                }
            }
        }

        // Saved Report Banner (works on both main page and inside report popups)
        val savedReport = tabState?.lastSavedReport
        AnimatedVisibility(
            visible = savedReport != null,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 12.dp, vertical = 14.dp)
        ) {
            savedReport?.let { report ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = Color(0xFF065F46),
                    shadowElevation = 6.dp
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.DownloadDone,
                            contentDescription = null,
                            tint = Color(0xFFA7F3D0),
                            modifier = Modifier.size(20.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Saved to Downloads",
                                color = Color(0xFFA7F3D0),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = report.fileName,
                                color = Color.White,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (report.uri != null) {
                            TextButton(onClick = {
                                val opened = runCatching {
                                    val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                                        setDataAndType(report.uri, report.mimeType)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    }
                                    context.startActivity(viewIntent)
                                }.isSuccess
                                if (!opened) {
                                    android.widget.Toast.makeText(
                                        context,
                                        "Saved in Downloads as ${report.fileName}",
                                        android.widget.Toast.LENGTH_LONG
                                    ).show()
                                }
                                onDismissSavedReport(activeAccount.id)
                            }) {
                                Text("Open", fontWeight = FontWeight.Bold, color = Color(0xFFA7F3D0))
                            }
                        }
                        IconButton(
                            onClick = { onDismissSavedReport(activeAccount.id) },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Dismiss",
                                tint = Color.White,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
        }
    }

    if (confirmReset) {
        ConfirmActionDialog(
            title = "Reset ${activeAccount.displayName} session?",
            message = "This clears cookies and logs out this isolated profile so you can log in again. Your saved ID and password stay safely stored.",
            confirmText = "Reset Session",
            isDestructive = true,
            onConfirm = {
                confirmReset = false
                onResetSession(activeAccount)
                webViewRef.value = null
                onSwitchAccount(activeAccount)
            },
            onDismiss = { confirmReset = false }
        )
    }
}
