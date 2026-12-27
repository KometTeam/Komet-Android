package pw.komet.app.data.calls

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CallRepositoryTest {
    private val group = CallEntry(listOf("9223372036854775807", "42"), 7, CallStatus.Missed, 3_000)
    private val other = CallEntry(listOf("12"), 8, CallStatus.Incoming, 1_000)
    private val original = listOf(group, other)
    private val source = FakeCalls(original)

    @Test
    fun deletingAGroupHidesItImmediatelyAndSendsAllItsIdsInOneRequest() = runTest {
        val repository = loaded()
        val result = async { repository.delete(group) }
        runCurrent()

        assertEquals(listOf(other), repository.calls.value)
        assertEquals(listOf(listOf(Long.MAX_VALUE, 42L)), source.deleted)
        assertEquals(0, source.clears)
        source.deleteAnswer.complete(true)
        assertTrue(result.await())
        assertEquals(listOf(other), repository.calls.value)
    }

    @Test
    fun aFailedDeleteRestoresTheWholeGroupInPlace() = runTest {
        val repository = loaded()
        val result = async { repository.delete(group) }
        runCurrent()
        assertEquals(listOf(other), repository.calls.value)

        source.deleteAnswer.completeExceptionally(IllegalStateException())
        assertFalse(result.await())
        assertEquals(original, repository.calls.value)
    }

    @Test
    fun clearIsOptimisticAndARefusalRestoresEveryRow() = runTest {
        val repository = loaded()
        val result = async { repository.clearHistory() }
        runCurrent()
        assertTrue(repository.calls.value.isEmpty())
        assertEquals(1, source.clears)
        assertTrue(source.deleted.isEmpty())

        source.clearAnswer.complete(false)
        assertFalse(result.await())
        assertEquals(original, repository.calls.value)
    }

    @Test
    fun rollingBackClearDoesNotRestoreADeletionThatSucceededMeanwhile() = runTest {
        val repository = loaded()
        val deletion = async { repository.delete(group) }
        runCurrent()
        val clear = async { repository.clearHistory() }
        runCurrent()
        source.deleteAnswer.complete(true)
        assertTrue(deletion.await())
        assertTrue(repository.calls.value.isEmpty())

        source.clearAnswer.complete(false)
        assertFalse(clear.await())
        assertEquals(listOf(other), repository.calls.value)
    }

    @Test
    fun aLateDeleteFailureAndAnOlderRefreshCannotUndoASuccessfulClear() = runTest {
        val repository = loaded()
        val refresh = CompletableDeferred<Unit>()
        source.refreshGate = refresh
        repository.load()
        runCurrent()
        val deletion = async { repository.delete(group) }
        runCurrent()
        source.clearAnswer.complete(true)
        assertTrue(repository.clearHistory())

        source.deleteAnswer.complete(false)
        assertFalse(deletion.await())
        refresh.complete(Unit)
        runCurrent()
        assertTrue(repository.calls.value.isEmpty())
    }

    @Test
    fun aReconnectDuringDeletionRefreshesOnlyOnceTheRequestSettles() = runTest {
        val repository = loaded()
        val deletion = async { repository.delete(group) }
        runCurrent()
        repository.load()
        runCurrent()
        assertEquals(listOf(other), repository.calls.value)

        val newest = other.copy(historyIds = listOf("99"), timeMillis = 4_000)
        source.rows = listOf(newest, other)
        source.deleteAnswer.complete(true)
        assertTrue(deletion.await())
        runCurrent()
        assertEquals(source.rows, repository.calls.value)
    }

    @Test
    fun cancellationRollsBackAndPropagates() = runTest {
        val repository = loaded()
        val deletion = async { repository.delete(group) }
        runCurrent()
        assertEquals(listOf(other), repository.calls.value)
        deletion.cancelAndJoin()
        assertTrue(deletion.isCancelled)
        assertEquals(original, repository.calls.value)
    }

    @Test
    fun anInvalidIdCannotTurnAGroupIntoAPartialDeleteOrClear() = runTest {
        val invalid = group.copy(historyIds = listOf("42", "0"))
        source.rows = listOf(invalid)
        val repository = loaded()
        source.deleteAnswer.complete(true)
        source.clearAnswer.complete(true)
        assertFalse(repository.delete(invalid))
        assertEquals(source.rows, repository.calls.value)
        assertTrue(source.deleted.isEmpty())
        assertEquals(0, source.clears)
    }

    private fun TestScope.loaded(): CallRepository {
        val repository = CallRepository(backgroundScope, 1L, resolvePeers = {}, source = source)
        repository.load()
        runCurrent()
        assertEquals(source.rows, repository.calls.value)
        return repository
    }

    private class FakeCalls(var rows: List<CallEntry>) : CallSource {
        val deleted = mutableListOf<List<Long>>()
        var clears = 0
        val deleteAnswer = CompletableDeferred<Boolean>()
        val clearAnswer = CompletableDeferred<Boolean>()
        var refreshGate: CompletableDeferred<Unit>? = null

        override suspend fun history(accountId: Long): List<CallEntry> {
            val snapshot = rows
            refreshGate?.await()
            return snapshot
        }

        override suspend fun deleteHistory(historyIds: List<Long>): Boolean {
            deleted += historyIds
            return deleteAnswer.await()
        }

        override suspend fun clearHistory(): Boolean {
            clears++
            return clearAnswer.await()
        }
    }
}
