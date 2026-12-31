package pw.komet.app.backend.sdk

import kolibri.sdk.AuthAnswer
import kolibri.sdk.AuthStepRejection
import kolibri.sdk.EventAuthChallenge
import kolibri.sdk.KolibriException
import kolibri.sdk.Ksdk
import kolibri.sdk.ServerError
import kolibri.sdk.ServerProbe
import kolibri.sdk.Session
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pw.komet.app.backend.ApiError
import pw.komet.app.backend.sdk.SdkSignIn.Step
import pw.komet.app.core.config.ServerConfig

class SdkSignInTest {
    private val answers = ArrayList<AuthAnswer>()

    @Test
    fun aMissingFirstQuestionTimesOutAndTheNextAttemptCanSignIn() = runTest {
        val cancelled = CompletableDeferred<Unit>()
        var first = true
        val signIn = SdkSignIn(backgroundScope, run = { ask ->
            if (first) {
                first = false
                try {
                    awaitCancellation()
                } finally {
                    cancelled.complete(Unit)
                }
            }
            server(ask)
        })

        assertEquals(Step.Failed(ApiError.Timeout), signIn.restart())
        assertEquals(ServerConfig.requestTimeoutMillis, testScheduler.currentTime)
        assertEquals(Step.Phone, signIn.restart())
        assertTrue(cancelled.isCompleted)
        assertEquals(Step.Code(6, true), signIn.phone("+79990000000"))
        assertEquals(Step.Password("cat"), signIn.code("123456"))
        assertEquals("7", (signIn.password("secret") as Step.SignedIn).session.userId)
    }

    @Test
    fun aStuckCancellationCannotBlockRestartOrReplaceTheNewQuestion() = runTest {
        val finish = CompletableDeferred<Unit>()
        var first = true
        val signIn = SdkSignIn(backgroundScope, run = { ask ->
            if (first) {
                first = false
                try {
                    ask(EventAuthChallenge(id = "1", type = "phone_number"))
                } finally {
                    withContext(NonCancellable) { finish.await() }
                }
            }
            server(ask)
        })

        try {
            assertEquals(Step.Phone, signIn.start())
            assertEquals(Step.Failed(ApiError.Timeout), signIn.restart())
            assertEquals(2_000L, testScheduler.currentTime)
            assertEquals(Step.Phone, signIn.restart())
        } finally {
            finish.complete(Unit)
        }
        delay(1)
        assertEquals(Step.Code(6, true), signIn.phone("+79990000000"))
    }

    @Test
    fun waitingForTheServerTimesOutButWaitingForTheUserDoesNot() = runTest {
        val signIn = SdkSignIn(backgroundScope, run = { ask ->
            ask(EventAuthChallenge(id = "1", type = "phone_number"))
            ask(EventAuthChallenge(id = "2", type = "verification_code", codeLength = 6))
            awaitCancellation()
        })
        assertEquals(Step.Phone, signIn.start())
        delay(2 * ServerConfig.requestTimeoutMillis)
        assertEquals(Step.Code(6, false), signIn.phone("+79990000000"))
        assertEquals(Step.Failed(ApiError.Timeout), signIn.code("123456"))
        assertEquals(Step.Phone, signIn.restart())
    }

    @Test
    fun theCallWindowOutlivesTheOrdinaryRequestTimeout() = runTest {
        val signIn = SdkSignIn(backgroundScope, run = { ask ->
            ask(EventAuthChallenge(id = "1", type = "outgoing_call", callNumber = "123", expiresAfterMs = "180000"))
            delay(90_000L)
            server(ask)
        })
        assertEquals(Step.CallNumber("123", 180_000), signIn.start())
        assertEquals(Step.Phone, signIn.callNumberShown())
    }

    private suspend fun server(ask: suspend (EventAuthChallenge) -> AuthAnswer): Session {
        var id = 0
        fun challenge(type: String, hint: String? = null, rejection: AuthStepRejection? = null) =
            EventAuthChallenge(id = (++id).toString(), type = type, codeLength = 6, canResendSms = true, hint = hint, rejection = rejection)
        var rejection: AuthStepRejection? = null
        answers += ask(challenge("phone_number"))
        while (true) {
            val code = ask(challenge("verification_code", rejection = rejection)).also { answers += it }
            rejection = null
            if (code is AuthAnswer.Raw && code.kind == Ksdk.AUTH_RESEND_SMS) continue
            if (code == AuthAnswer.Text("111111")) {
                rejection = AuthStepRejection("wrong_code", ServerError("verify.code.wrong", "Неверный код"))
                continue
            }
            if (code == AuthAnswer.Text("000000")) {
                throw KolibriException(
                    "authentication_rejected", "", "confirmed", null, "ksdk_client_sign_in",
                    serverKey = "error.code.attempt.limit", serverMessage = "Попытки закончились",
                )
            }
            break
        }
        answers += ask(challenge("password", hint = "cat"))
        return Session(profile = "android-26.45.0", userId = "7", revision = "1", restored = false)
    }

    @Test
    fun theQuestionsAreAnsweredOneByOne() = runTest {
        val signIn = SdkSignIn(backgroundScope, ::server)

        assertEquals(Step.Phone, signIn.start())
        assertEquals(Step.Code(6, true), signIn.phone("+79990000000"))
        assertEquals(Step.Code(6, true), signIn.resendCode())
        assertEquals(Step.Password("cat"), signIn.code("123456"))
        val end = signIn.password("secret")

        assertEquals("7", (end as Step.SignedIn).session.userId)
        assertEquals(
            listOf(
                AuthAnswer.Text("+79990000000"),
                AuthAnswer.Raw(Ksdk.AUTH_RESEND_SMS, null),
                AuthAnswer.Text("123456"),
                AuthAnswer.Text("secret"),
            ),
            answers,
        )
    }

    @Test
    fun aRefusalEndsTheAttemptAndANewOneStartsOver() = runTest {
        val signIn = SdkSignIn(backgroundScope, ::server)
        signIn.start()
        signIn.phone("+79990000000")

        assertEquals(
            Step.Failed(ApiError.Server("Попытки закончились", "error.code.attempt.limit")),
            signIn.code("000000"),
        )
        assertEquals(Step.Failed(ApiError.UnexpectedAuthResponse), signIn.code("123456"))
        assertEquals(Step.Phone, signIn.start())
    }

    @Test
    fun aWrongCodeIsAskedAgainWithTheServersWords() = runTest {
        val signIn = SdkSignIn(backgroundScope, ::server)
        signIn.start()
        signIn.phone("+79990000000")

        assertEquals(Step.Code(6, true, ApiError.Server("Неверный код", "verify.code.wrong")), signIn.code("111111"))
        assertEquals(Step.Password("cat"), signIn.code("123456"))
    }

    @Test
    fun cancellingEndsTheAttempt() = runTest {
        val signIn = SdkSignIn(backgroundScope, run = { ask ->
            if (ask(EventAuthChallenge(id = "1", type = "phone_number")) == AuthAnswer.Cancel) {
                throw KolibriException("cancelled", "", "not_sent", null, "ksdk_client_sign_in")
            }
            error("unexpected")
        })
        signIn.start()

        assertEquals(Step.Cancelled, signIn.cancel())
    }

    /** The SDK names a number to call, then another, then signs in once the server saw the call. */
    private suspend fun callServer(ask: suspend (EventAuthChallenge) -> AuthAnswer): Session {
        val server = ServerProbe(location = "RU", regCountryCodes = listOf("RU", "BY"), isVpn = false, roundTripMs = "42")
        answers += ask(EventAuthChallenge(id = "1", type = "phone_number", server = server))
        answers += ask(EventAuthChallenge(id = "2", type = "outgoing_call", callNumber = "+78001000001", expiresAfterMs = "180000"))
        answers += ask(EventAuthChallenge(id = "3", type = "outgoing_call", callNumber = "+78001000002"))
        return Session(profile = "android-26.45.0", userId = "7", revision = "1", restored = false)
    }

    @Test
    fun aCallIsConfirmedByShowingEachNumberTheSdkNames() = runTest {
        val heard = ArrayList<ServerProbe>()
        val signIn = SdkSignIn(backgroundScope, ::callServer, heard::add)

        signIn.start()
        assertEquals(listOf("RU", "BY"), heard.single().regCountryCodes)
        assertEquals(Step.CallNumber("+78001000001", 180_000), signIn.phone("+7 999 000-00-00"))
        assertEquals(Step.CallNumber("+78001000002"), signIn.callNumberShown())
        assertEquals("7", (signIn.callNumberShown() as Step.SignedIn).session.userId)
        assertEquals(
            listOf(AuthAnswer.Text("+79990000000"), AuthAnswer.CallNumberDisplayed, AuthAnswer.CallNumberDisplayed),
            answers,
        )
    }

    /** A forgotten password: the mailed code (a wrong one first), then a new password the server refuses once. */
    private suspend fun recoveryServer(ask: suspend (EventAuthChallenge) -> AuthAnswer): Session {
        answers += ask(EventAuthChallenge(id = "1", type = "phone_number"))
        answers += ask(EventAuthChallenge(id = "2", type = "verification_code", codeLength = 6))
        answers += ask(EventAuthChallenge(id = "3", type = "password", hint = "cat", recoveryEmail = "a***@mail.ru"))
        answers += ask(EventAuthChallenge(id = "4", type = "email_code", email = "a***@mail.ru"))
        answers += ask(
            EventAuthChallenge(
                id = "5", type = "email_code", email = "a***@mail.ru",
                rejection = AuthStepRejection("wrong_code", ServerError("verify.code.wrong", "Неверный код")),
            ),
        )
        answers += ask(EventAuthChallenge(id = "6", type = "new_password"))
        answers += ask(
            EventAuthChallenge(
                id = "7", type = "new_password",
                rejection = AuthStepRejection("invalid_password", ServerError("password.invalid", "Слишком простой")),
            ),
        )
        return Session(profile = "android-26.45.0", userId = "7", revision = "1", restored = false)
    }

    @Test
    fun aForgottenPasswordIsReplacedThroughTheMailedCode() = runTest {
        val signIn = SdkSignIn(backgroundScope, ::recoveryServer)
        signIn.start()
        signIn.phone("+79990000000")

        assertEquals(Step.Password("cat", recoveryEmail = "a***@mail.ru"), signIn.code("123456"))
        assertEquals(Step.EmailCode("a***@mail.ru"), signIn.forgotPassword())
        assertEquals(Step.EmailCode("a***@mail.ru", ApiError.Server("Неверный код", "verify.code.wrong")), signIn.code("000000"))
        assertEquals(Step.NewPassword(), signIn.code("424242"))
        assertEquals(Step.NewPassword(ApiError.Server("Слишком простой", "password.invalid")), signIn.newPassword("123", " "))
        assertEquals("7", (signIn.newPassword("long secret", " dog ") as Step.SignedIn).session.userId)
        assertEquals(
            listOf(
                AuthAnswer.ForgotPassword,
                AuthAnswer.Text("000000"),
                AuthAnswer.Text("424242"),
                AuthAnswer.NewPassword("123", null),
                AuthAnswer.NewPassword("long secret", "dog"),
            ),
            answers.drop(2),
        )
    }
}
