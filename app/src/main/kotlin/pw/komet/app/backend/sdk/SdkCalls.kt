package pw.komet.app.backend.sdk

import kolibri.sdk.AuthAnswer
import kolibri.sdk.EventAuthChallenge
import kolibri.sdk.KolibriClient
import kolibri.sdk.KolibriException
import kolibri.sdk.KolibriSdkException
import kolibri.sdk.Operation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.isActive
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pw.komet.app.backend.ApiError
import pw.komet.app.backend.ApiException

/**
 * Runs one typed SDK operation and reports failure the way the rest of the app reads it.
 *
 * Who creates the client and signs it in is not decided here: the session store, the data of
 * LOGIN and the background rules are still being built in the SDK. The client must be created
 * with `rawJson = true`, since fields the typed models lack are read from the raw answer.
 */
class SdkCalls(private val client: () -> KolibriClient?) {
    internal suspend fun channelLinkSettings() = withContext(Dispatchers.Default) {
        client()?.chatsChannelLinkSettings() ?: throw ApiException(ApiError.NotConnected)
    }

    suspend fun <T> run(operation: KolibriClient.() -> Operation<T>): T = run(operation, null)

    /** [watch] runs beside the operation while it is not done (progress, a cancel) and is stopped after. */
    suspend fun <T> run(
        operation: KolibriClient.() -> Operation<T>,
        watch: (suspend CoroutineScope.(Operation<T>) -> Unit)?,
    ): T = withContext(Dispatchers.Default) {
        val active = client() ?: throw ApiException(ApiError.NotConnected)
        var watcher: Job? = null
        try {
            val started = active.operation()
            watcher = watch?.let { block -> launch { block(started) } }
            started.await()
        } catch (e: KolibriException) {
            if (e.code == "cancelled" && e.delivery == "not_sent") throw CancellationException(e.message)
            throw sdkFailure(e)
        } catch (_: KolibriSdkException) {
            throw ApiException(ApiError.NotConnected)
        } finally {
            watcher?.cancel()
        }
    }

    /**
     * Runs an operation that asks the user along the way (`auth.challenge`): [answer] is given
     * each question, the subscription made before the operation starts so none is missed. An
     * [AuthAnswer.Cancel] given by [answer] ends it with [ApiError.UnexpectedAuthResponse] unless the
     * operation was cancelled from outside; [answer] may throw its own reason instead.
     */
    suspend fun <T> runAsking(
        operation: KolibriClient.() -> Operation<T>,
        answer: suspend (EventAuthChallenge) -> AuthAnswer,
    ): T = withContext(Dispatchers.Default) {
        val active = client() ?: throw ApiException(ApiError.NotConnected)
        var cancelled = false
        val responder = launch(start = CoroutineStart.UNDISPATCHED) {
            active.events("auth.challenge").collect { event ->
                val challenge = event.decodeData(EventAuthChallenge.serializer())
                val reply = answer(challenge)
                if (reply is AuthAnswer.Cancel) cancelled = true
                active.respond(challenge, reply)
            }
        }
        try {
            this@SdkCalls.run(operation)
        } catch (e: CancellationException) {
            if (cancelled && isActive) throw ApiException(ApiError.UnexpectedAuthResponse)
            throw e
        } finally {
            responder.cancel()
        }
    }
}

internal fun sdkFailure(e: KolibriException): ApiException = ApiException(
    if (e.code == "cancelled") ApiError.Rejected(e.code) else sdkError(e),
    unknownDelivery = e.delivery == "unknown" || (e.code == "protocol" && e.delivery != "not_sent"),
)

/** Why a question was asked again: the server's refusal when it named one, else the SDK's reason. */
fun rejectionOf(challenge: EventAuthChallenge): ApiError? {
    val rejection = challenge.rejection ?: return null
    return serverError(rejection.serverError?.key, rejection.serverError?.message)
        ?: if (rejection.reason == "wrong_password") ApiError.PasswordRejected else ApiError.Rejected(rejection.reason)
}

/** The server's own refusal when it sent a text or a key, else the SDK's kind of failure. */
fun sdkError(e: KolibriException): ApiError = serverError(e.serverKey, e.serverMessage) ?: sdkError(e.code)

/** Null when the server said nothing of its own. */
fun serverError(key: String?, message: String?): ApiError.Server? =
    if (key.isNullOrBlank() && message.isNullOrBlank()) null else ApiError.Server(message.orEmpty(), key?.takeIf { it.isNotBlank() })

fun sdkError(code: String): ApiError = when (code) {
    "not_ready", "recovering", "not_connected", "connection_closed", "transport", "stopped" ->
        ApiError.NotConnected
    "timeout" -> ApiError.Timeout
    "tls" -> ApiError.ConnectFailed
    "protocol" -> ApiError.MalformedResponse
    else -> ApiError.Rejected(code)
}
