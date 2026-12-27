package io.github.daisukikaffuchino.hoshimi.pass

import android.app.KeyguardManager
import android.os.Build
import android.widget.Toast
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

/**
 * Fail-closed device authentication helper for sensitive credential actions.
 *
 * - On devices with a secure lockscreen (PIN/pattern/password/biometric), NEVER bypasses auth
 *   when biometric hardware is unavailable or un-enrolled.
 * - On API 29 (`minSdk = 29`), enables device credential fallback using `setDeviceCredentialAllowed(true)`.
 * - Only proceeds without prompt if the device has NO lockscreen configured at all.
 */
object DeviceAuthHelper {

    fun authenticate(
        activity: FragmentActivity,
        title: String,
        subtitle: String,
        onSuccess: () -> Unit
    ) {
        if (activity.isFinishing || activity.isDestroyed) return
        val keyguard = activity.getSystemService(KeyguardManager::class.java)
        if (keyguard != null && !keyguard.isDeviceSecure) {
            onSuccess()
            return
        }

        val authenticators = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            BiometricManager.Authenticators.BIOMETRIC_STRONG or
                BiometricManager.Authenticators.DEVICE_CREDENTIAL
        } else {
            BiometricManager.Authenticators.BIOMETRIC_WEAK or
                BiometricManager.Authenticators.DEVICE_CREDENTIAL
        }

        val canAuth = BiometricManager.from(activity).canAuthenticate(authenticators)
        if (canAuth != BiometricManager.BIOMETRIC_SUCCESS) {
            Toast.makeText(activity, "当前设备无法完成身份验证，已阻止敏感操作", Toast.LENGTH_SHORT).show()
            return
        }

        val prompt = BiometricPrompt(
            activity,
            ContextCompat.getMainExecutor(activity),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    if (!activity.isFinishing && !activity.isDestroyed) {
                        onSuccess()
                    }
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    if (!activity.isFinishing && !activity.isDestroyed && errString.isNotBlank()) {
                        Toast.makeText(activity, errString, Toast.LENGTH_SHORT).show()
                    }
                }
            }
        )

        val infoBuilder = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            infoBuilder.setAllowedAuthenticators(authenticators)
        } else {
            @Suppress("DEPRECATION")
            infoBuilder.setDeviceCredentialAllowed(true)
        }
        runCatching { prompt.authenticate(infoBuilder.build()) }
            .onFailure {
                Toast.makeText(activity, "身份验证启动失败，已阻止敏感操作", Toast.LENGTH_SHORT).show()
            }
    }
}
