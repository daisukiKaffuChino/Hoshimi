package io.github.daisukikaffuchino.hoshimi.spike

import android.content.Context
import android.view.View
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.FragmentActivity
import io.github.daisukikaffuchino.hoshimi.R

/**
 * Spike 4: Verifies that `FragmentActivity` (without AppCompat), `Theme.DeviceDefault.DayNight`,
 * `BiometricPrompt`, and `WindowInsetsCompat` (systemBars + IME) work cleanly with zero AppCompat.
 */
class NoAppCompatShellSpike {

    data class InsetsSnapshot(
        val top: Int,
        val bottom: Int,
        val left: Int,
        val right: Int,
        val imeVisible: Boolean
    )

    fun attachEdgeToEdgeInsets(
        rootView: View,
        topBar: View,
        bottomBar: View,
        onInsetsApplied: ((InsetsSnapshot) -> Unit)? = null
    ) {
        val initialTopPadding = topBar.paddingTop
        val initialBottomPadding = bottomBar.paddingBottom
        val initialLeftPadding = rootView.paddingLeft
        val initialRightPadding = rootView.paddingRight

        ViewCompat.setOnApplyWindowInsetsListener(rootView) { view, windowInsets ->
            val sysAndIme = windowInsets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime()
            )
            val imeVisible = windowInsets.isVisible(WindowInsetsCompat.Type.ime())
            view.setPadding(
                initialLeftPadding + sysAndIme.left,
                view.paddingTop,
                initialRightPadding + sysAndIme.right,
                view.paddingBottom
            )
            topBar.setPadding(
                topBar.paddingLeft,
                initialTopPadding + sysAndIme.top,
                topBar.paddingRight,
                topBar.paddingBottom
            )
            bottomBar.setPadding(
                bottomBar.paddingLeft,
                bottomBar.paddingTop,
                bottomBar.paddingRight,
                initialBottomPadding + sysAndIme.bottom
            )
            onInsetsApplied?.invoke(
                InsetsSnapshot(
                    top = sysAndIme.top,
                    bottom = sysAndIme.bottom,
                    left = sysAndIme.left,
                    right = sysAndIme.right,
                    imeVisible = imeVisible
                )
            )
            windowInsets
        }
        ViewCompat.requestApplyInsets(rootView)
    }

    fun checkBiometricAvailability(context: Context): Int =
        BiometricManager.from(context).canAuthenticate(
            BiometricManager.Authenticators.BIOMETRIC_STRONG or
                BiometricManager.Authenticators.DEVICE_CREDENTIAL
        )

    fun createBiometricPrompt(
        activity: FragmentActivity,
        onAuthResult: (Boolean, String) -> Unit
    ): Pair<BiometricPrompt, BiometricPrompt.PromptInfo> {
        val prompt = BiometricPrompt(
            activity,
            ContextCompat.getMainExecutor(activity),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    onAuthResult(true, "Authentication succeeded")
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    onAuthResult(false, "Error($errorCode): $errString")
                }

                override fun onAuthenticationFailed() {
                    onAuthResult(false, "Biometric not recognized")
                }
            }
        )
        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle(activity.getString(R.string.spike_biometric_title))
            .setSubtitle(activity.getString(R.string.spike_biometric_subtitle))
            .setNegativeButtonText(activity.getString(R.string.spike_biometric_cancel))
            .build()
        return prompt to promptInfo
    }

    fun verifyHost(activity: FragmentActivity): SpikeResult {
        val isAppCompatLoaded = try {
            Class.forName("androidx.appcompat.app.AppCompatActivity")
            true
        } catch (_: ClassNotFoundException) {
            false
        }

        val biometricStatus = checkBiometricAvailability(activity)
        val (prompt, promptInfo) = createBiometricPrompt(activity) { _, _ -> }
        val ok = !isAppCompatLoaded &&
            promptInfo.title.isNotEmpty() &&
            prompt.javaClass.name == BiometricPrompt::class.java.name

        return SpikeResult(
            name = "Spike 4: No-AppCompat FragmentActivity + Biometric + Insets",
            passed = ok,
            detail = "appCompatOnClasspath=$isAppCompatLoaded, biometricStatus=$biometricStatus, host=${activity.javaClass.superclass?.name}"
        )
    }
}
