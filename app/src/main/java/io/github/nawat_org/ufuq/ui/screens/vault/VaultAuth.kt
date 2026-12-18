package io.github.nawat_org.ufuq.ui.screens.vault

import android.app.KeyguardManager
import android.content.Context
import android.os.Build
import androidx.biometric.BiometricManager.Authenticators
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

/**
 * Asks for a strong biometric or the device PIN/pattern/password (SPEC §6H.4). The Keystore key is
 * time-bound, so a plain prompt is enough: the caller unwraps the key right after [onSuccess].
 * Below Android 11 the prompt can't combine a strong biometric with the PIN, so it allows any
 * biometric; if that doesn't unlock the key, unlocking reports it and the PIN works.
 */
fun authenticate(
    activity: FragmentActivity,
    title: String,
    subtitle: String?,
    onSuccess: () -> Unit,
    onError: (message: CharSequence?) -> Unit,
) {
    val authenticators = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        Authenticators.BIOMETRIC_STRONG or Authenticators.DEVICE_CREDENTIAL
    } else {
        Authenticators.BIOMETRIC_WEAK or Authenticators.DEVICE_CREDENTIAL
    }
    val info = BiometricPrompt.PromptInfo.Builder()
        .setTitle(title)
        .apply { subtitle?.let(::setSubtitle) }
        .setAllowedAuthenticators(authenticators)
        .build()
    val prompt = BiometricPrompt(
        activity,
        ContextCompat.getMainExecutor(activity),
        object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onSuccess()

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                val cancelled = errorCode == BiometricPrompt.ERROR_USER_CANCELED ||
                    errorCode == BiometricPrompt.ERROR_NEGATIVE_BUTTON ||
                    errorCode == BiometricPrompt.ERROR_CANCELED
                onError(if (cancelled) null else errString)
            }
        },
    )
    prompt.authenticate(info)
}

/** The vault needs a PIN, pattern or password on the device (§6H.3). */
fun isDeviceSecure(context: Context): Boolean =
    context.getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true
