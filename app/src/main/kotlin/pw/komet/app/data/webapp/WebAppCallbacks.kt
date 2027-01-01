package pw.komet.app.data.webapp

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull
import pw.komet.app.core.config.ServerConfig
import pw.komet.app.data.links.DigitalIdCallback
import pw.komet.app.data.links.DigitalIdCallbackHistory

class WebAppReturn(val botId: Long, val startParam: String?)

class WebAppCallbacks(private val accountId: Long, private val source: WebAppSource) {
    private val history = DigitalIdCallbackHistory()
    private val received = MutableStateFlow(0L)
    val revision = received.asStateFlow()

    sealed interface Result {
        data object Duplicate : Result
        data object Refused : Result
        data object Failed : Result
        class Open(val target: WebAppReturn) : Result
    }

    suspend fun handle(callback: DigitalIdCallback, nowMillis: Long, awaitReady: suspend () -> Unit): Result {
        if (!history.claim(callback.url, nowMillis)) return Result.Duplicate
        received.update { it + 1 }
        if (!callback.accepts(accountId)) return Result.Refused
        return try {
            withTimeoutOrNull(ServerConfig.requestTimeoutMillis) {
                awaitReady()
                Result.Open(source.externalCallback(callback.url))
            } ?: Result.Failed
        } catch (_: CancellationException) {
            currentCoroutineContext().ensureActive()
            Result.Failed
        } catch (_: Exception) {
            Result.Failed
        }
    }
}
