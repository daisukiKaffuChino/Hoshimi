package io.github.daisukikaffuchino.hoshimi.onboarding

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WelcomePermissionPolicyTest {

    @Test
    fun belowApi33AlwaysTreatsNotificationPermissionAsGranted() {
        assertEquals(
            WelcomePermissionPolicy.NotificationAction.ALREADY_GRANTED,
            WelcomePermissionPolicy.resolveNotificationAction(
                sdkInt = 32,
                isGranted = false,
                hasRequestedOnce = false,
                shouldShowRationale = false
            )
        )
        assertTrue(WelcomePermissionPolicy.shouldFinishOnPrimaryClick(sdkInt = 32, isGranted = false))
    }

    @Test
    fun api33PlusRequestsRuntimeThenFallsBackToSystemSettings() {
        assertEquals(
            WelcomePermissionPolicy.NotificationAction.REQUEST_RUNTIME_PERMISSION,
            WelcomePermissionPolicy.resolveNotificationAction(
                sdkInt = 33,
                isGranted = false,
                hasRequestedOnce = false,
                shouldShowRationale = false
            )
        )
        assertEquals(
            WelcomePermissionPolicy.NotificationAction.REQUEST_RUNTIME_PERMISSION,
            WelcomePermissionPolicy.resolveNotificationAction(
                sdkInt = 35,
                isGranted = false,
                hasRequestedOnce = true,
                shouldShowRationale = true
            )
        )
        assertEquals(
            WelcomePermissionPolicy.NotificationAction.OPEN_SYSTEM_SETTINGS,
            WelcomePermissionPolicy.resolveNotificationAction(
                sdkInt = 35,
                isGranted = false,
                hasRequestedOnce = true,
                shouldShowRationale = false
            )
        )
        assertFalse(WelcomePermissionPolicy.shouldFinishOnPrimaryClick(sdkInt = 35, isGranted = false))
        assertTrue(WelcomePermissionPolicy.shouldFinishOnPrimaryClick(sdkInt = 35, isGranted = true))
    }
}
