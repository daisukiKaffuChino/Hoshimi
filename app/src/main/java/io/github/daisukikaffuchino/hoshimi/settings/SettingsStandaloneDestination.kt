package io.github.daisukikaffuchino.hoshimi.settings

/**
 * Standalone Fragment destinations supported by [SettingsActivity] when launched
 * directly from outside Settings (e.g. from Shell menu, toolbox, or address bar).
 */
enum class SettingsStandaloneDestination(val wireKey: String, val requiresSecureWindow: Boolean = false) {
    ADBLOCK("adblock"),
    BACKUP_RESTORE("backup_restore"),
    PASSWORD_VAULT("password_vault", requiresSecureWindow = true),
    SITE_SETTINGS("site_settings"),
    NETWORK_LOG("network_log");

    companion object {
        fun fromWireKey(raw: String?): SettingsStandaloneDestination? {
            if (raw.isNullOrBlank()) return null
            return entries.firstOrNull { it.wireKey == raw }
        }
    }
}

/**
 * Pure Kotlin helper for normalizing standalone destination arguments and evaluating
 * host window policy without Android framework dependencies.
 */
object SettingsStandalonePolicy {
    fun normalizeSiteDomain(raw: String?): String? =
        raw?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }

    fun isRouteValid(destination: SettingsStandaloneDestination, siteDomain: String?): Boolean =
        when (destination) {
            SettingsStandaloneDestination.SITE_SETTINGS -> normalizeSiteDomain(siteDomain) != null
            else -> true
        }
}
