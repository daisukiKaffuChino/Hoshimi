package io.github.daisukikaffuchino.hoshimi.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsStandaloneDestinationTest {

    @Test
    fun `wireKey round-trips all standalone destinations`() {
        for (dest in SettingsStandaloneDestination.entries) {
            assertEquals(dest, SettingsStandaloneDestination.fromWireKey(dest.wireKey))
        }
    }

    @Test
    fun `unknown or blank wireKey returns null`() {
        assertNull(SettingsStandaloneDestination.fromWireKey(null))
        assertNull(SettingsStandaloneDestination.fromWireKey(""))
        assertNull(SettingsStandaloneDestination.fromWireKey("   "))
        assertNull(SettingsStandaloneDestination.fromWireKey("unknown_dest"))
    }

    @Test
    fun `only password vault requires secure window flag`() {
        assertTrue(SettingsStandaloneDestination.PASSWORD_VAULT.requiresSecureWindow)
        assertFalse(SettingsStandaloneDestination.ADBLOCK.requiresSecureWindow)
        assertFalse(SettingsStandaloneDestination.BACKUP_RESTORE.requiresSecureWindow)
        assertFalse(SettingsStandaloneDestination.SITE_SETTINGS.requiresSecureWindow)
        assertFalse(SettingsStandaloneDestination.NETWORK_LOG.requiresSecureWindow)
    }

    @Test
    fun `normalizeSiteDomain trims and lowercases non-empty domains`() {
        assertEquals("example.com", SettingsStandalonePolicy.normalizeSiteDomain("  Example.COM "))
        assertNull(SettingsStandalonePolicy.normalizeSiteDomain(null))
        assertNull(SettingsStandalonePolicy.normalizeSiteDomain(""))
        assertNull(SettingsStandalonePolicy.normalizeSiteDomain("   "))
    }

    @Test
    fun `isRouteValid enforces non-blank domain only for site settings`() {
        assertFalse(SettingsStandalonePolicy.isRouteValid(SettingsStandaloneDestination.SITE_SETTINGS, null))
        assertFalse(SettingsStandalonePolicy.isRouteValid(SettingsStandaloneDestination.SITE_SETTINGS, "  "))
        assertTrue(SettingsStandalonePolicy.isRouteValid(SettingsStandaloneDestination.SITE_SETTINGS, "Example.org"))

        assertTrue(SettingsStandalonePolicy.isRouteValid(SettingsStandaloneDestination.ADBLOCK, null))
        assertTrue(SettingsStandalonePolicy.isRouteValid(SettingsStandaloneDestination.BACKUP_RESTORE, null))
        assertTrue(SettingsStandalonePolicy.isRouteValid(SettingsStandaloneDestination.PASSWORD_VAULT, null))
        assertTrue(SettingsStandalonePolicy.isRouteValid(SettingsStandaloneDestination.NETWORK_LOG, null))
    }
}
