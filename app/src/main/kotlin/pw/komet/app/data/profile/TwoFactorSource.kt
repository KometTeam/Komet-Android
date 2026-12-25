package pw.komet.app.data.profile

import kolibri.sdk.AuthAnswer
import kolibri.sdk.EventAuthChallenge
import kolibri.sdk.TwoFactorCheck
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import pw.komet.app.backend.ApiError
import pw.komet.app.backend.ApiException
import pw.komet.app.backend.sdk.SdkCalls
import pw.komet.app.backend.sdk.rejectionOf
import pw.komet.app.backend.sdk.serverError

/**
 * Asked for the code mailed to the new address; [rejected] is why the last code was refused,
 * null the first time. Leaving (cancelling the caller) is the only way out.
 */
fun interface EmailCodes {
    suspend fun ask(rejected: ApiError?): String
}

/** The cloud password on the server. Refusals are thrown; a wrong current password is `ApiError.PasswordRejected`. */
interface TwoFactorSource {
    /** [current], when given, is proved first. */
    suspend fun details(current: String?): TwoFactorDetails

    /** Whether the server would take [password] as the new one; [current] exactly when one is set. */
    suspend fun validatePassword(password: String, current: String?)

    suspend fun validateHint(hint: String, current: String?)

    /** Sets a password where none is; with [email], the address is confirmed by its code first. */
    suspend fun enable(password: String, hint: String?, email: String?, codes: EmailCodes)

    suspend fun changePassword(current: String, password: String, hint: String?)

    suspend fun setEmail(current: String, email: String, codes: EmailCodes)

    suspend fun disable(current: String)
}

/**
 * The same through the SDK: the checks are `clientCheckTwoFactorPassword` and the two
 * `clientValidateTwoFactor…` calls, whose refusal is an answer, not a failure; a change is one
 * `clientChangeTwoFactor`, which asks for the current password and the e-mail code as
 * `auth.challenge`s. The current password is given once: asked again means it was refused, and
 * the change is called off before anything is set.
 */
class SdkTwoFactor(private val sdk: SdkCalls) : TwoFactorSource {
    override suspend fun details(current: String?): TwoFactorDetails {
        if (current != null) {
            val check = sdk.run { clientCheckTwoFactorPassword(buildJsonObject { put("password", current) }.toString()) }
            if (!check.accepted) throw ApiException(ApiError.PasswordRejected)
        }
        val details = sdk.run { clientTwoFactorDetails() }
        return TwoFactorDetails(details.enabled, details.email?.takeIf { it.isNotEmpty() }, details.hint?.takeIf { it.isNotEmpty() })
    }

    override suspend fun validatePassword(password: String, current: String?) = verdict(
        sdk.run {
            clientValidateTwoFactorPassword(
                buildJsonObject {
                    put("password", password)
                    current?.let { put("current_password", it) }
                }.toString(),
            )
        },
    )

    override suspend fun validateHint(hint: String, current: String?) = verdict(
        sdk.run {
            clientValidateTwoFactorHint(
                buildJsonObject {
                    put("hint", hint)
                    current?.let { put("current_password", it) }
                }.toString(),
            )
        },
    )

    override suspend fun enable(password: String, hint: String?, email: String?, codes: EmailCodes) = change(
        buildJsonObject {
            put("action", "enable")
            put("password", password)
            hint?.let { put("hint", it) }
            email?.let { put("email", it) }
        },
        current = null,
        codes = codes,
    )

    override suspend fun changePassword(current: String, password: String, hint: String?) = change(
        buildJsonObject {
            put("action", "change_password")
            put("password", password)
            hint?.let { put("hint", it) }
        },
        current = current,
    )

    override suspend fun setEmail(current: String, email: String, codes: EmailCodes) = change(
        buildJsonObject {
            put("action", "set_email")
            put("email", email)
        },
        current = current,
        codes = codes,
    )

    override suspend fun disable(current: String) = change(buildJsonObject { put("action", "disable") }, current = current)

    private suspend fun change(input: kotlinx.serialization.json.JsonObject, current: String?, codes: EmailCodes? = null) {
        var refused: ApiError? = null
        try {
            sdk.runAsking({ clientChangeTwoFactor(input.toString()) }) { challenge -> answer(challenge, current, codes) { refused = it } }
        } catch (e: ApiException) {
            throw refused?.let(::ApiException) ?: e
        }
    }

    private suspend fun answer(challenge: EventAuthChallenge, current: String?, codes: EmailCodes?, refuse: (ApiError) -> Unit): AuthAnswer =
        when (challenge.type) {
            "password" -> when {
                current == null -> AuthAnswer.Cancel
                challenge.rejection != null -> AuthAnswer.Cancel.also { refuse(ApiError.PasswordRejected) }
                else -> AuthAnswer.Text(current)
            }
            "email_code" -> codes?.let { AuthAnswer.Text(it.ask(rejectionOf(challenge))) } ?: AuthAnswer.Cancel
            else -> AuthAnswer.Cancel
        }

    private fun verdict(check: TwoFactorCheck) {
        if (check.accepted) return
        throw ApiException(serverError(check.rejection?.key, check.rejection?.message) ?: ApiError.Rejected("rejected"))
    }
}
