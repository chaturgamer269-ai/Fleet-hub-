package com.fleethub.tracker.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UrlSecurityHelperTest {

    @Test
    fun normalizeUrl_addsHttpsWhenMissing() {
        assertEquals("https://app.fleetx.io/", UrlSecurityHelper.normalizeUrl("app.fleetx.io/"))
        assertEquals("http://legacy.example.com/login", UrlSecurityHelper.normalizeUrl("http://legacy.example.com/login"))
        assertEquals("", UrlSecurityHelper.normalizeUrl("   "))
    }

    @Test
    fun isValidHttpUrl_validatesHostAndScheme() {
        assertTrue(UrlSecurityHelper.isValidHttpUrl("https://www.geotrackers.com/GTWeb/servlets/ShowVehicles"))
        assertTrue(UrlSecurityHelper.isValidHttpUrl("app.fleetx.io"))
        assertFalse(UrlSecurityHelper.isValidHttpUrl("ftp://example.com"))
        assertFalse(UrlSecurityHelper.isValidHttpUrl("not a url"))
        assertFalse(UrlSecurityHelper.isValidHttpUrl(""))
    }

    @Test
    fun isHostAllowedForAutofill_allowsConfiguredDomainAndSubdomains() {
        assertTrue(
            UrlSecurityHelper.isHostAllowedForAutofill(
                currentUrl = "https://www.geotrackers.com/GTWeb/s/l;jsessionid=123",
                configuredPortalUrl = TrackingPlatform.GEOTRACKERS.defaultUrl,
                platform = TrackingPlatform.GEOTRACKERS
            )
        )
        assertTrue(
            UrlSecurityHelper.isHostAllowedForAutofill(
                currentUrl = "https://www.geotrackers.in/GTWeb/servlets/ShowVehicles",
                configuredPortalUrl = TrackingPlatform.GEOTRACKERS.defaultUrl,
                platform = TrackingPlatform.GEOTRACKERS
            )
        )
        assertTrue(
            UrlSecurityHelper.isHostAllowedForAutofill(
                currentUrl = "https://auth.fleetx.io/login",
                configuredPortalUrl = TrackingPlatform.FLEETX.defaultUrl,
                platform = TrackingPlatform.FLEETX
            )
        )
    }

    @Test
    fun isHostAllowedForAutofill_blocksThirdPartyHosts() {
        assertFalse(
            UrlSecurityHelper.isHostAllowedForAutofill(
                currentUrl = "https://evil-phish.example.com/login",
                configuredPortalUrl = TrackingPlatform.GEOTRACKERS.defaultUrl,
                platform = TrackingPlatform.GEOTRACKERS
            )
        )
        assertFalse(
            UrlSecurityHelper.isHostAllowedForAutofill(
                currentUrl = "https://geotrackers.com.attacker.net/login",
                configuredPortalUrl = TrackingPlatform.GEOTRACKERS.defaultUrl,
                platform = TrackingPlatform.GEOTRACKERS
            )
        )
        assertFalse(
            UrlSecurityHelper.isHostAllowedForAutofill(
                currentUrl = "https://www.geotrackers.in/GTWeb/servlets/ShowVehicles",
                configuredPortalUrl = TrackingPlatform.FLEETX.defaultUrl,
                platform = TrackingPlatform.FLEETX
            )
        )
    }

    @Test
    fun buildInitials_handlesMultiWordAndSingleWordNames() {
        assertEquals("CL", UrlSecurityHelper.buildInitials("Coldchain Logistics"))
        assertEquals("EX", UrlSecurityHelper.buildInitials("Express"))
        assertEquals("TR", UrlSecurityHelper.buildInitials("   "))
    }

    @Test
    fun maskIdentifier_masksEmailsAndUserIds() {
        assertEquals("co••••01", UrlSecurityHelper.maskIdentifier("coldchain_01"))
        assertEquals("op••••er@coldchain.in", UrlSecurityHelper.maskIdentifier("ops_user@coldchain.in"))
        assertEquals("a••4", UrlSecurityHelper.maskIdentifier("ab34"))
    }

    @Test
    fun profileName_isSanitizedAndUnique() {
        val acct = TransporterAccount(
            id = "a1b2-c3d4-e5f6",
            displayName = "Coldchain Logistics",
            platform = TrackingPlatform.GEOTRACKERS,
            portalUrl = TrackingPlatform.GEOTRACKERS.defaultUrl,
            username = "coldchain_1",
            password = "secret"
        )
        assertEquals("acct_a1b2c3d4e5f6", acct.profileName)
        assertEquals("GeoTrackers", acct.effectivePlatformLabel)
    }
}
