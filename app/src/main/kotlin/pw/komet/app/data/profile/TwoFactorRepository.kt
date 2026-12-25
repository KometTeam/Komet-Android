package pw.komet.app.data.profile

import pw.komet.app.backend.protocol.TwoFactorDetailsResponse
import pw.komet.app.backend.protocol.booleanValue
import kotlin.coroutines.cancellation.CancellationException

/** Whether the cloud password is on, and the e-mail and hint it carries. */
data class TwoFactorDetails(val enabled: Boolean, val email: String?, val hint: String?)

/**
 * The cloud password over a [TwoFactorSource]: the screens name the current password and give an
 * [EmailCodes] for the code mailed to a new address; how the server is walked through it is the
 * source's. A refused current password is `ApiError.PasswordRejected`.
 */
class TwoFactorRepository(private val source: TwoFactorSource) {
    /**
     * Whether a cloud password is set, as last heard this session, so the security screen shows
     * it at once instead of an empty line until the server answers again; null until first asked.
     */
    @Volatile
    var known: Boolean? = null
        private set

    /** With [current], the password is proved first and the e-mail and hint come with the answer. */
    suspend fun details(current: String? = null): TwoFactorDetails = source.details(current).also { known = it.enabled }

    /** The original's `get2faStatus`; false when the server cannot be asked. */
    suspend fun enabled(): Boolean = try {
        details().enabled
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        known ?: false
    }

    suspend fun validatePassword(password: String, current: String? = null) = source.validatePassword(password, current)

    suspend fun validateHint(hint: String, current: String? = null) = source.validateHint(hint, current)

    suspend fun setUp(password: String, hint: String?, email: String?, codes: EmailCodes) {
        source.enable(password, hint, email, codes)
        known = true
    }

    suspend fun changePassword(current: String, newPassword: String, hint: String?) = source.changePassword(current, newPassword, hint)

    suspend fun setEmail(current: String, email: String, codes: EmailCodes) = source.setEmail(current, email, codes)

    suspend fun remove(current: String) {
        source.disable(current)
        known = false
    }
}

internal fun TwoFactorDetailsResponse.toDetails() = TwoFactorDetails(
    enabled = password?.enabled.booleanValue(),
    email = password?.email?.takeIf { it.isNotEmpty() },
    hint = password?.hint?.takeIf { it.isNotEmpty() },
)
