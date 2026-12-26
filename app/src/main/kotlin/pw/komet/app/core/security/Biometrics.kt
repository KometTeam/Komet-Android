package pw.komet.app.core.security

import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * The platform's fingerprint/face prompt, the part of `local_auth` the lock uses. Deviation:
 * offered from Android 10 only — below it the platform has no way to ask whether a biometric
 * is enrolled, and AndroidX's prompt needs a `FragmentActivity`.
 */
object Biometrics {
    fun available(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        val manager = context.getSystemService(BiometricManager::class.java) ?: return false
        return runCatching {
            val answer = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                manager.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG)
            } else {
                manager.canAuthenticate()
            }
            answer == BiometricManager.BIOMETRIC_SUCCESS
        }.getOrDefault(false)
    }

    suspend fun authenticate(context: Context, title: String, cancel: String): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || !available(context)) return false
        return suspendCancellableCoroutine { continuation ->
            val signal = CancellationSignal()
            continuation.invokeOnCancellation { signal.cancel() }
            val executor = context.mainExecutor
            val builder = BiometricPrompt.Builder(context)
                .setTitle(title)
                .setNegativeButton(cancel, executor) { _, _ -> if (continuation.isActive) continuation.resume(false) }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                builder.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
            }
            val prompt = builder.build()
            val callback = object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    if (continuation.isActive) continuation.resume(true)
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    if (continuation.isActive) continuation.resume(false)
                }
            }
            runCatching { prompt.authenticate(signal, executor, callback) }
                .onFailure { if (continuation.isActive) continuation.resume(false) }
        }
    }
}
