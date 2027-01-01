package com.fleethub.tracker.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoRefreshPolicyTest {

    private val baseTime = 1_700_000_000_000L
    private val fortyMinutesMs = 40 * 60_000L

    @Test
    fun defaultIntervalIsFortyMinutes() {
        assertEquals(40, AutoRefreshPolicy.DEFAULT_INTERVAL_MINUTES)
        assertTrue(AutoRefreshPolicy.intervalChoicesMinutes.contains(40))
    }

    @Test
    fun refreshesAtOrAfterFortyMinutesInForeground() {
        assertFalse(
            AutoRefreshPolicy.shouldRefreshTab(
                globalEnabled = true,
                accountEnabled = true,
                isAppInForeground = true,
                backgroundRefreshEnabled = true,
                isLoading = false,
                isLoginFormVisible = false,
                hasVerificationWidget = false,
                hasOpenPopup = false,
                lastRefreshedAtMillis = baseTime,
                nowMillis = baseTime + fortyMinutesMs - 1_000L,
                intervalMinutes = 40
            )
        )
        assertTrue(
            AutoRefreshPolicy.shouldRefreshTab(
                globalEnabled = true,
                accountEnabled = true,
                isAppInForeground = true,
                backgroundRefreshEnabled = true,
                isLoading = false,
                isLoginFormVisible = false,
                hasVerificationWidget = false,
                hasOpenPopup = false,
                lastRefreshedAtMillis = baseTime,
                nowMillis = baseTime + fortyMinutesMs,
                intervalMinutes = 40
            )
        )
    }

    @Test
    fun refreshesInBackgroundOnlyWhenBackgroundEnabled() {
        assertFalse(
            AutoRefreshPolicy.shouldRefreshTab(
                globalEnabled = true,
                accountEnabled = true,
                isAppInForeground = false,
                backgroundRefreshEnabled = false,
                isLoading = false,
                isLoginFormVisible = false,
                hasVerificationWidget = false,
                hasOpenPopup = false,
                lastRefreshedAtMillis = baseTime,
                nowMillis = baseTime + fortyMinutesMs * 2,
                intervalMinutes = 40
            )
        )
        assertTrue(
            AutoRefreshPolicy.shouldRefreshTab(
                globalEnabled = true,
                accountEnabled = true,
                isAppInForeground = false,
                backgroundRefreshEnabled = true,
                isLoading = false,
                isLoginFormVisible = false,
                hasVerificationWidget = false,
                hasOpenPopup = false,
                lastRefreshedAtMillis = baseTime,
                nowMillis = baseTime + fortyMinutesMs,
                intervalMinutes = 40
            )
        )
    }

    @Test
    fun neverRefreshesOnLoginOrVerificationPages() {
        assertFalse(
            AutoRefreshPolicy.shouldRefreshTab(
                globalEnabled = true,
                accountEnabled = true,
                isAppInForeground = false,
                backgroundRefreshEnabled = true,
                isLoading = false,
                isLoginFormVisible = true,
                hasVerificationWidget = false,
                hasOpenPopup = false,
                lastRefreshedAtMillis = baseTime,
                nowMillis = baseTime + fortyMinutesMs * 2,
                intervalMinutes = 40
            )
        )
        assertFalse(
            AutoRefreshPolicy.shouldRefreshTab(
                globalEnabled = true,
                accountEnabled = true,
                isAppInForeground = false,
                backgroundRefreshEnabled = true,
                isLoading = false,
                isLoginFormVisible = false,
                hasVerificationWidget = true,
                hasOpenPopup = false,
                lastRefreshedAtMillis = baseTime,
                nowMillis = baseTime + fortyMinutesMs * 2,
                intervalMinutes = 40
            )
        )
    }

    @Test
    fun neverRefreshesWhileLoadingOrWithOpenPopupOrDisabled() {
        assertFalse(
            AutoRefreshPolicy.shouldRefreshTab(
                globalEnabled = true,
                accountEnabled = true,
                isAppInForeground = true,
                backgroundRefreshEnabled = true,
                isLoading = true,
                isLoginFormVisible = false,
                hasVerificationWidget = false,
                hasOpenPopup = false,
                lastRefreshedAtMillis = baseTime,
                nowMillis = baseTime + fortyMinutesMs,
                intervalMinutes = 40
            )
        )
        assertFalse(
            AutoRefreshPolicy.shouldRefreshTab(
                globalEnabled = true,
                accountEnabled = true,
                isAppInForeground = true,
                backgroundRefreshEnabled = true,
                isLoading = false,
                isLoginFormVisible = false,
                hasVerificationWidget = false,
                hasOpenPopup = true,
                lastRefreshedAtMillis = baseTime,
                nowMillis = baseTime + fortyMinutesMs,
                intervalMinutes = 40
            )
        )
        assertFalse(
            AutoRefreshPolicy.shouldRefreshTab(
                globalEnabled = false,
                accountEnabled = true,
                isAppInForeground = false,
                backgroundRefreshEnabled = true,
                isLoading = false,
                isLoginFormVisible = false,
                hasVerificationWidget = false,
                hasOpenPopup = false,
                lastRefreshedAtMillis = baseTime,
                nowMillis = baseTime + fortyMinutesMs,
                intervalMinutes = 40
            )
        )
        assertFalse(
            AutoRefreshPolicy.shouldRefreshTab(
                globalEnabled = true,
                accountEnabled = false,
                isAppInForeground = false,
                backgroundRefreshEnabled = true,
                isLoading = false,
                isLoginFormVisible = false,
                hasVerificationWidget = false,
                hasOpenPopup = false,
                lastRefreshedAtMillis = baseTime,
                nowMillis = baseTime + fortyMinutesMs,
                intervalMinutes = 40
            )
        )
    }

    @Test
    fun ignoresTabsThatNeverFinishedLoading() {
        assertFalse(
            AutoRefreshPolicy.shouldRefreshTab(
                globalEnabled = true,
                accountEnabled = true,
                isAppInForeground = false,
                backgroundRefreshEnabled = true,
                isLoading = false,
                isLoginFormVisible = false,
                hasVerificationWidget = false,
                hasOpenPopup = false,
                lastRefreshedAtMillis = 0L,
                nowMillis = baseTime + fortyMinutesMs,
                intervalMinutes = 40
            )
        )
    }

    @Test
    fun millisUntilNextRefresh_schedulesExactDueTimeOrNullWhenIdle() {
        assertEquals(
            null,
            AutoRefreshPolicy.millisUntilNextRefresh(
                eligibleLastRefreshTimestamps = emptyList(),
                nowMillis = baseTime,
                intervalMinutes = 40
            )
        )
        assertEquals(
            null,
            AutoRefreshPolicy.millisUntilNextRefresh(
                eligibleLastRefreshTimestamps = listOf(0L),
                nowMillis = baseTime,
                intervalMinutes = 40
            )
        )
        assertEquals(
            30 * 60_000L,
            AutoRefreshPolicy.millisUntilNextRefresh(
                eligibleLastRefreshTimestamps = listOf(baseTime - 10 * 60_000L, baseTime),
                nowMillis = baseTime,
                intervalMinutes = 40
            )
        )
        assertEquals(
            5 * 60_000L,
            AutoRefreshPolicy.millisUntilNextRefresh(
                eligibleLastRefreshTimestamps = listOf(baseTime - 50 * 60_000L),
                nowMillis = baseTime,
                intervalMinutes = 40
            )
        )
    }

    @Test
    fun batteryFriendlyDefaults_useSmartCacheAndStandardCacheMode() {
        val defaults = AppSettings()
        assertEquals(CacheCleanupPolicy.SMART_25MB, defaults.cacheCleanupPolicy)
        assertFalse(defaults.lowCacheMode)
        assertEquals(25L * 1024L * 1024L, CacheCleanupPolicy.SMART_LIMIT_BYTES)
    }
}
