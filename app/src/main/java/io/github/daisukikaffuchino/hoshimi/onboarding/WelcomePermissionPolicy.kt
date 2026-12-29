package io.github.daisukikaffuchino.hoshimi.onboarding

/**
 * Pure Kotlin state-decision helper for the mandatory notification step in WelcomeActivity.
 */
object WelcomePermissionPolicy {
    enum class NotificationAction {
        ALREADY_GRANTED,
        REQUEST_RUNTIME_PERMISSION,
        OPEN_SYSTEM_SETTINGS
    }

    fun resolveNotificationAction(
        sdkInt: Int,
        isGranted: Boolean,
        hasRequestedOnce: Boolean,
        shouldShowRationale: Boolean
    ): NotificationAction {
        if (sdkInt < 33 || isGranted) return NotificationAction.ALREADY_GRANTED
        return if (!hasRequestedOnce || shouldShowRationale) {
            NotificationAction.REQUEST_RUNTIME_PERMISSION
        } else {
            NotificationAction.OPEN_SYSTEM_SETTINGS
        }
    }

    fun shouldFinishOnPrimaryClick(sdkInt: Int, isGranted: Boolean): Boolean =
        resolveNotificationAction(
            sdkInt = sdkInt,
            isGranted = isGranted,
            hasRequestedOnce = false,
            shouldShowRationale = false
        ) == NotificationAction.ALREADY_GRANTED
}
