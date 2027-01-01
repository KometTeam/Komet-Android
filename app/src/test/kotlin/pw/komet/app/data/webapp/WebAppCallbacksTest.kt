package pw.komet.app.data.webapp

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pw.komet.app.data.links.DigitalIdCallback
import pw.komet.app.data.webapp.WebAppCallbacks.Result

class WebAppCallbacksTest {
    private val url = "https://max.ru/:current?uid=42&externalCallback=1&token=%2b+x#after"
    private val callback = requireNotNull(DigitalIdCallback.parse(url))
    private val calls = mutableListOf<String>()
    private val source = object : WebAppSource {
        override suspend fun externalCallback(url: String): WebAppReturn {
            calls += url
            return WebAppReturn(77, "return+parameter")
        }

        override suspend fun launch(botId: Long, startParam: String?, chatId: Long?) = error("unexpected launch")
        override suspend fun phone(botId: Long) = error("unexpected phone request")
    }

    @Test
    fun aDuplicateDuringRestoreCannotSubmitTheCallbackTwice() = runTest {
        val callbacks = WebAppCallbacks(42, source)
        val ready = CompletableDeferred<Unit>()
        val waiting = CompletableDeferred<Unit>()
        val first = async {
            callbacks.handle(callback, 0) {
                waiting.complete(Unit)
                ready.await()
            }
        }
        waiting.await()
        assertEquals(Result.Duplicate, callbacks.handle(callback, 1) { error("duplicate") })
        assertEquals(1L, callbacks.revision.value)
        assertTrue(calls.isEmpty())
        ready.complete(Unit)
        val open = first.await() as Result.Open
        assertEquals(listOf(url), calls)
        assertEquals(77L, open.target.botId)
        assertEquals("return+parameter", open.target.startParam)
    }

    @Test
    fun anAccountMismatchNeverWaitsForTheNetwork() = runTest {
        val callbacks = WebAppCallbacks(7, source)
        assertEquals(Result.Refused, callbacks.handle(callback, 0) { error("wrong account") })
        assertTrue(calls.isEmpty())
    }

    @Test
    fun aTimeoutOrFailureIsNotRetried() = runTest {
        val callbacks = WebAppCallbacks(42, source)
        assertEquals(Result.Failed, callbacks.handle(callback, 0) { awaitCancellation() })
        assertEquals(Result.Duplicate, callbacks.handle(callback, 31_000) {})
        assertEquals(Result.Failed, callbacks.handle(callback, 60_000) { throw WebAppUnavailable() })
        assertTrue(calls.isEmpty())
    }
}
