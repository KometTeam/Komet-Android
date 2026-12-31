package pw.komet.app.backend.sdk

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import pw.komet.app.backend.ApiError
import pw.komet.app.backend.ApiException

class SdkClientSlotTest {
    @Test
    fun logoutReservesTheSlotBeforeTheScreenCanProbeOrSignIn() = runTest {
        val clients = SdkClientSlot<Any>()
        val old = clients.acquire(create = { Any() })
        val releaseLogout = CompletableDeferred<Unit>()
        val releaseClose = CompletableDeferred<Unit>()
        val closing = CompletableDeferred<Unit>()
        val teardown = launch(start = CoroutineStart.UNDISPATCHED) {
            clients.teardown { previous ->
                assertSame(old, previous)
                releaseLogout.await()
                closing.complete(Unit)
                releaseClose.await()
            }
        }
        assertNull(clients.current)
        val fresh = Any()
        val probe = async(start = CoroutineStart.UNDISPATCHED) { clients.acquire(create = { fresh }) }
        assertFalse(probe.isCompleted)
        releaseLogout.complete(Unit)
        closing.await()
        val login = async(start = CoroutineStart.UNDISPATCHED) { clients.acquire(create = { error("second client") }) }
        assertNull(clients.current)
        assertFalse(probe.isCompleted)
        assertFalse(login.isCompleted)
        releaseClose.complete(Unit)
        teardown.join()
        assertSame(fresh, probe.await())
        assertSame(fresh, login.await())
    }

    @Test
    fun aBusyProbeRetriesOnceAfterAShortDelay() = runTest {
        var attempts = 0
        val result = retryBusyProbe {
            if (++attempts == 1) throw ApiException(ApiError.Rejected("operation_in_progress"))
            "BY"
        }
        assertEquals("BY", result)
        assertEquals(2, attempts)
        assertEquals(300L, testScheduler.currentTime)
    }

    @Test
    fun persistentBusyAndOtherFailuresAreNotRetriedIndefinitely() = runTest {
        for ((error, expected) in listOf(ApiError.Rejected("operation_in_progress") to 2, ApiError.NotConnected to 1)) {
            var attempts = 0
            val failure = runCatching {
                retryBusyProbe<Unit> {
                    attempts++
                    throw ApiException(error)
                }
            }.exceptionOrNull()
            assertEquals(error, (failure as ApiException).error)
            assertEquals(expected, attempts)
        }
    }
}
