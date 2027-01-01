package com.fleethub.tracker.data

import java.net.URI
import java.util.Locale
import java.util.UUID

enum class TrackingPlatform(
    val id: String,
    val displayName: String,
    val defaultUrl: String,
    val defaultDesktopView: Boolean,
    val accentHex: Long,
    val shortCode: String,
    val hasCloudflareHint: Boolean = false
) {
    GEOTRACKERS(
        id = "geotrackers",
        displayName = "GeoTrackers",
        defaultUrl = "https://www.geotrackers.com/GTWeb/servlets/ShowVehicles",
        defaultDesktopView = false,
        accentHex = 0xFF2563EBL,
        shortCode = "GT",
        hasCloudflareHint = true
    ),
    GEOTRACKERS_IN(
        id = "geotrackers_in",
        displayName = "GeoTrackers (.in)",
        defaultUrl = "https://www.geotrackers.in/GTWeb/servlets/ShowVehicles",
        defaultDesktopView = false,
        accentHex = 0xFF0284C7L,
        shortCode = "GI",
        hasCloudflareHint = true
    ),
    FLEETX(
        id = "fleetx",
        displayName = "Fleetx",
        defaultUrl = "https://app.fleetx.io/",
        defaultDesktopView = false,
        accentHex = 0xFF7C3AEDL,
        shortCode = "FX",
        hasCloudflareHint = false
    ),
    CUSTOM(
        id = "custom",
        displayName = "Custom Site",
        defaultUrl = "",
        defaultDesktopView = false,
        accentHex = 0xFF0D9488L,
        shortCode = "CS",
        hasCloudflareHint = false
    );

    companion object {
        fun fromId(id: String): TrackingPlatform =
            entries.firstOrNull { it.id == id } ?: CUSTOM
    }
}

enum class SessionStatus(val label: String) {
    NEW("Not opened"),
    ACTIVE("Active"),
    NEEDS_LOGIN("Needs login"),
    SAVED("Session saved")
}

data class TransporterAccount(
    val id: String = UUID.randomUUID().toString(),
    val displayName: String,
    val platform: TrackingPlatform,
    val portalUrl: String,
    val customPlatformLabel: String = "",
    val username: String,
    val password: String,
    val notes: String = "",
    val colorHex: Long = platform.accentHex,
    val isPinned: Boolean = false,
    val useDesktopView: Boolean = platform.defaultDesktopView,
    val autoRefreshEnabled: Boolean = true,
    val lastStatus: SessionStatus = SessionStatus.NEW,
    val lastOpenedAt: Long = 0L,
    val createdAt: Long = System.currentTimeMillis()
) {
    /** Stable isolated WebView profile name (alphanumeric + underscore only). */
    val profileName: String
        get() = "acct_${id.replace(Regex("[^a-zA-Z0-9]"), "")}"

    val effectivePlatformLabel: String
        get() = if (platform == TrackingPlatform.CUSTOM && customPlatformLabel.isNotBlank()) {
            customPlatformLabel.trim()
        } else if (platform == TrackingPlatform.CUSTOM) {
            UrlSecurityHelper.extractHost(portalUrl).ifBlank { "Custom Site" }
        } else {
            platform.displayName
        }

    val initials: String
        get() = UrlSecurityHelper.buildInitials(displayName)

    val maskedUsername: String
        get() = UrlSecurityHelper.maskIdentifier(username)
}

enum class CacheCleanupPolicy(val id: String, val label: String) {
    SMART_25MB("smart_25mb", "Smart (≤25 MB)"),
    ALWAYS_CLEAR("always_clear", "Always clear"),
    OFF("off", "Off");

    companion object {
        const val SMART_LIMIT_BYTES: Long = 25L * 1024L * 1024L

        fun fromId(id: String): CacheCleanupPolicy =
            entries.firstOrNull { it.id == id } ?: SMART_25MB
    }
}

data class AppSettings(
    val autoFillEnabled: Boolean = true,
    val biometricLockEnabled: Boolean = false,
    val screenshotProtectionEnabled: Boolean = true,
    val keepTabsAliveCount: Int = 4,
    val autoRefreshEnabled: Boolean = true,
    val backgroundRefreshEnabled: Boolean = true,
    val autoRefreshIntervalMinutes: Int = AutoRefreshPolicy.DEFAULT_INTERVAL_MINUTES,
    val clearCacheOnExit: Boolean = true,
    val cacheCleanupPolicy: CacheCleanupPolicy = CacheCleanupPolicy.SMART_25MB,
    val lowCacheMode: Boolean = false
)

object AutoRefreshPolicy {
    const val DEFAULT_INTERVAL_MINUTES = 40
    val intervalChoicesMinutes: List<Int> = listOf(15, 30, 40, 60)

    fun shouldRefreshTab(
        globalEnabled: Boolean,
        accountEnabled: Boolean,
        isAppInForeground: Boolean,
        backgroundRefreshEnabled: Boolean,
        isLoading: Boolean,
        isLoginFormVisible: Boolean,
        hasVerificationWidget: Boolean,
        hasOpenPopup: Boolean,
        lastRefreshedAtMillis: Long,
        nowMillis: Long,
        intervalMinutes: Int
    ): Boolean {
        if (!globalEnabled || !accountEnabled) return false
        if (!isAppInForeground && !backgroundRefreshEnabled) return false
        if (isLoading || isLoginFormVisible || hasVerificationWidget || hasOpenPopup) return false
        if (lastRefreshedAtMillis <= 0L) return false
        val safeIntervalMs = intervalMinutes.coerceIn(5, 240) * 60_000L
        return (nowMillis - lastRefreshedAtMillis) >= safeIntervalMs
    }

    /**
     * Returns the milliseconds until the earliest eligible tab needs a refresh,
     * or null when no tabs are eligible (allowing KeepAliveService to stay asleep).
     */
    fun millisUntilNextRefresh(
        eligibleLastRefreshTimestamps: List<Long>,
        nowMillis: Long,
        intervalMinutes: Int
    ): Long? {
        val validTimestamps = eligibleLastRefreshTimestamps.filter { it > 0L }
        if (validTimestamps.isEmpty()) return null
        val safeIntervalMs = intervalMinutes.coerceIn(5, 240) * 60_000L
        val earliestLast = validTimestamps.minOrNull() ?: return null
        val remaining = (earliestLast + safeIntervalMs) - nowMillis
        // Never spin faster than 5 minutes for background wakeups
        return remaining.coerceAtLeast(5L * 60_000L)
    }
}

object AccountColors {
    val palette: List<Long> = listOf(
        0xFF2563EBL, // Royal Blue
        0xFF0284C7L, // Sky Blue
        0xFF7C3AEDL, // Violet
        0xFF0D9488L, // Teal
        0xFF059669L, // Emerald
        0xFFD97706L, // Amber
        0xFFDC2626L, // Crimson
        0xFF4F46E5L  // Indigo
    )
}

object UrlSecurityHelper {
    private val geoTrackerDomains = setOf("geotrackers.com", "geotrackers.in")

    fun normalizeUrl(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        val withScheme = if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            trimmed
        } else {
            "https://$trimmed"
        }
        return withScheme
    }

    fun isValidHttpUrl(raw: String): Boolean {
        val normalized = normalizeUrl(raw)
        if (normalized.isEmpty()) return false
        return try {
            val uri = URI(normalized)
            val scheme = uri.scheme?.lowercase(Locale.ROOT)
            val host = uri.host?.lowercase(Locale.ROOT)
            (scheme == "https" || scheme == "http") && !host.isNullOrBlank() && host.contains(".")
        } catch (_: Exception) {
            false
        }
    }

    fun extractHost(rawUrl: String): String {
        val normalized = normalizeUrl(rawUrl)
        return try {
            val host = URI(normalized).host?.lowercase(Locale.ROOT).orEmpty()
            host.removePrefix("www.")
        } catch (_: Exception) {
            ""
        }
    }

    /**
     * Ensures credentials are ONLY autofilled on the account's own tracking domain
     * (never on third-party redirects, payment pages, or external websites).
     */
    fun isHostAllowedForAutofill(
        currentUrl: String?,
        configuredPortalUrl: String,
        platform: TrackingPlatform
    ): Boolean {
        if (currentUrl.isNullOrBlank()) return false
        val currentHost = extractHost(currentUrl)
        val portalHost = extractHost(configuredPortalUrl)
        if (currentHost.isBlank() || portalHost.isBlank()) return false

        if (currentHost == portalHost || currentHost.endsWith(".$portalHost")) {
            return true
        }

        // Allow redirect within the same configured base domain (e.g. app.site.com -> auth.site.com)
        val portalBase = baseDomain(portalHost)
        val currentBase = baseDomain(currentHost)
        if (portalBase.isNotBlank() && portalBase == currentBase) {
            return true
        }

        // GeoTrackers portals legitimately redirect between geotrackers.com and geotrackers.in
        if ((platform == TrackingPlatform.GEOTRACKERS || platform == TrackingPlatform.GEOTRACKERS_IN) &&
            currentBase in geoTrackerDomains &&
            portalBase in geoTrackerDomains
        ) {
            return true
        }

        return false
    }

    private fun baseDomain(host: String): String {
        val parts = host.split('.').filter { it.isNotBlank() }
        if (parts.size < 2) return host
        val secondLevelTlds = setOf("co", "com", "org", "net", "gov", "ac", "edu")
        return if (parts.size >= 3 && parts[parts.size - 1].length == 2 && parts[parts.size - 2] in secondLevelTlds) {
            parts.takeLast(3).joinToString(".")
        } else {
            parts.takeLast(2).joinToString(".")
        }
    }

    fun maskIdentifier(value: String): String {
        val trimmed = value.trim()
        if (trimmed.isEmpty()) return ""
        val atIndex = trimmed.indexOf('@')
        if (atIndex > 0) {
            val local = trimmed.substring(0, atIndex)
            val domain = trimmed.substring(atIndex)
            return maskSegment(local) + domain
        }
        return maskSegment(trimmed)
    }

    private fun maskSegment(segment: String): String {
        return when {
            segment.length <= 2 -> segment.take(1) + "•"
            segment.length <= 4 -> segment.take(1) + "••" + segment.takeLast(1)
            else -> segment.take(2) + "••••" + segment.takeLast(2)
        }
    }

    fun buildInitials(name: String): String {
        val words = name.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        return when {
            words.isEmpty() -> "TR"
            words.size == 1 -> words[0].take(2).uppercase(Locale.ROOT)
            else -> (words[0].take(1) + words[1].take(1)).uppercase(Locale.ROOT)
        }
    }
}
