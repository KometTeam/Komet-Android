package pw.komet.app.backend.sdk

import kolibri.sdk.AuthAnswer
import kolibri.sdk.EventAuthChallenge
import kolibri.sdk.ServerProbe
import kolibri.sdk.KolibriException
import kolibri.sdk.KolibriSdkException
import kolibri.sdk.Ksdk
import kolibri.sdk.Session
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import pw.komet.app.backend.ApiError

/**
 * The SDK's sign-in, which asks one question after another, turned into the steps the sign-in
 * screens take: each answer returns the next question or the end. [run] is
 * `KolibriClient::signIn`, left open for tests.
 *
 * A wrong code or password the server lets be tried again comes back as the same step with its
 * [Step.Code.rejection] or [Step.Password.rejection] set; a final refusal ends the attempt with
 * the server's text, and the screens start over from the phone.
 */
class SdkSignIn(
    private val scope: CoroutineScope,
    private val run: suspend (suspend (EventAuthChallenge) -> AuthAnswer) -> Session,
    private val onServer: (ServerProbe) -> Unit = {},
) {
    sealed interface Step {
        data object Phone : Step

        data class Code(val length: Int?, val canResend: Boolean, val rejection: ApiError? = null) : Step

        /** [recoveryEmail] is the address a forgotten password can be recovered through, masked; null when none. */
        data class Password(val hint: String?, val rejection: ApiError? = null, val recoveryEmail: String? = null) : Step

        /** The code mailed to [email] (masked) while a forgotten password is recovered. */
        data class EmailCode(val email: String?, val rejection: ApiError? = null) : Step

        /** The password replacing the forgotten one. */
        data class NewPassword(val rejection: ApiError? = null) : Step

        data class Registration(val avatars: List<JsonObject>, val canRequestAvatars: Boolean) : Step

        data class CallNumber(val number: String, val expiresAfterMillis: Long? = null) : Step

        data class SignedIn(val session: Session) : Step

        data class Failed(val error: ApiError) : Step

        data object Cancelled : Step
    }

    private class Turn(val step: Step, val challenge: EventAuthChallenge?)

    private val turns = MutableStateFlow<Turn?>(null)
    private var answers = Channel<AuthAnswer>(Channel.RENDEZVOUS)
    private var job: Job? = null

    /** Starts an attempt (or keeps the running one) and returns its first question. */
    suspend fun start(): Step {
        if (job?.isActive != true) {
            turns.value = null
            answers = Channel(Channel.RENDEZVOUS)
            val replies = answers
            job = scope.launch {
                val end = try {
                    Step.SignedIn(
                        run { challenge ->
                            turns.value = Turn(stepOf(challenge), challenge)
                            replies.receive()
                        },
                    )
                } catch (e: CancellationException) {
                    turns.value = Turn(Step.Cancelled, null)
                    throw e
                } catch (e: KolibriException) {
                    if (e.code == "cancelled") Step.Cancelled else Step.Failed(sdkError(e))
                } catch (_: KolibriSdkException) {
                    Step.Failed(ApiError.NotConnected)
                }
                turns.value = Turn(end, null)
            }
        }
        return turns.first { it != null }!!.step
    }

    /** Drops the running attempt, if any, and starts a new one: a new number after going back. */
    suspend fun restart(): Step {
        job?.cancelAndJoin()
        job = null
        return start()
    }

    /** Drops the running attempt without starting another. */
    fun abandon() {
        job?.cancel()
        job = null
    }

    /** The number as the screen shows it (`+7 912 345-67-89`); the SDK takes E.164 only. */
    suspend fun phone(phone: String): Step = answer(AuthAnswer.Text("+" + phone.filter(Char::isDigit)))

    suspend fun code(code: String): Step = answer(AuthAnswer.Text(code))

    suspend fun resendCode(): Step = answer(AuthAnswer.Raw(Ksdk.AUTH_RESEND_SMS, null))

    suspend fun password(password: String): Step = answer(AuthAnswer.Text(password))

    suspend fun requestAvatars(): Step = answer(AuthAnswer.Raw(Ksdk.AUTH_REQUEST_REGISTRATION_AVATARS, null))

    suspend fun register(firstName: String, lastName: String, photoId: Long?): Step {
        val form = buildJsonObject {
            put("first_name", firstName.trim())
            if (lastName.isNotBlank()) put("last_name", lastName.trim())
            if (photoId != null) put("photo_id", photoId.toString())
        }
        return answer(AuthAnswer.Raw(Ksdk.AUTH_REGISTRATION, form.toString()))
    }

    suspend fun forgotPassword(): Step = answer(AuthAnswer.ForgotPassword)

    suspend fun resendEmailCode(): Step = answer(AuthAnswer.ResendEmailCode)

    suspend fun newPassword(password: String, hint: String): Step =
        answer(AuthAnswer.NewPassword(password, hint.trim().takeIf { it.isNotEmpty() }))

    /** From the mailed code back to the password. */
    suspend fun back(): Step = answer(AuthAnswer.Back)

    suspend fun callNumberShown(): Step = answer(AuthAnswer.CallNumberDisplayed)

    suspend fun cancel(): Step = answer(AuthAnswer.Cancel)

    private suspend fun answer(answer: AuthAnswer): Step {
        val asked = turns.value?.takeIf { it.challenge != null } ?: return Step.Failed(ApiError.UnexpectedAuthResponse)
        answers.send(answer)
        return turns.first { it != null && it !== asked }!!.step
    }

    private fun stepOf(challenge: EventAuthChallenge): Step = when (challenge.type) {
        "phone_number" -> {
            challenge.server?.let(onServer)
            Step.Phone
        }
        "verification_code" ->
            Step.Code(challenge.codeLength?.toInt(), challenge.canResendSms == true, rejectionOf(challenge))
        "email_code" -> Step.EmailCode(challenge.email?.takeIf { it.isNotBlank() }, rejectionOf(challenge))
        "new_password" -> Step.NewPassword(rejectionOf(challenge))
        "password" -> Step.Password(
            challenge.hint,
            rejectionOf(challenge),
            challenge.recoveryEmail?.takeIf { it.isNotBlank() },
        )
        "registration" -> Step.Registration(challenge.presetAvatars.orEmpty(), challenge.canRequestAvatars == true)
        "outgoing_call" -> Step.CallNumber(challenge.callNumber.orEmpty(), challenge.expiresAfterMs?.toLongOrNull())
        else -> Step.Failed(ApiError.UnexpectedAuthResponse)
    }
}
