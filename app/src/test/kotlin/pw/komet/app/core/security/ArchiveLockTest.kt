package pw.komet.app.core.security

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pw.komet.app.data.crypto.SecretStorage

private object PlainSecrets : SecretStorage {
    override fun wrap(secret: String) = secret
    override fun unwrap(stored: String) = stored
}

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class ArchiveLockTest {
    private fun TestScope.newLock(): ArchiveLock {
        val prefs = ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("archive_test", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        return ArchiveLock(prefs, PlainSecrets, backgroundScope) { testScheduler.currentTime }
    }

    @Test
    fun settingACodeLocksAtOnceAndOnlyTheCodeOpens() = runTest {
        val lock = newLock()
        lock.setPin("4321")
        assertTrue(lock.locked.value)
        assertFalse(lock.unlock("1111"))
        assertTrue(lock.unlock("4321"))
        assertFalse(lock.locked.value)
    }

    @Test
    fun itRelocksOnlyAfterTheGraceSinceTheArchiveWasLeft() = runTest {
        val lock = newLock()
        lock.setPin("4321")
        lock.retain()
        lock.unlock("4321")
        advanceTimeBy(60 * 60_000L)
        assertFalse("held open, it never counts down", lock.locked.value)
        lock.release()
        advanceTimeBy(5 * 60_000L - 1)
        runCurrent()
        assertFalse(lock.locked.value)
        advanceTimeBy(2)
        runCurrent()
        assertTrue(lock.locked.value)
    }

    @Test
    fun theGateHandsTheArchiveToItsScreenWithoutLockingAtOnce() = runTest {
        val lock = newLock()
        lock.setPin("4321")
        lock.setRelockMinutes(0)
        lock.retain()
        assertTrue(lock.unlock("4321"))
        lock.handOver()
        lock.release()
        runCurrent()
        assertFalse(lock.locked.value)
        lock.retain()
        runCurrent()
        assertFalse(lock.locked.value)
        lock.release()
        runCurrent()
        assertTrue(lock.locked.value)
    }

    @Test
    fun comingBackInTimeStopsTheCountdown() = runTest {
        val lock = newLock()
        lock.setPin("4321")
        lock.unlock("4321")
        advanceTimeBy(4 * 60_000L)
        lock.retain()
        advanceTimeBy(10 * 60_000L)
        runCurrent()
        assertFalse(lock.locked.value)
    }

    @Test
    fun leavingTheAppWithTheArchiveOpenStartsTheCountdownAndReturningLateLocks() = runTest {
        val lock = newLock()
        lock.setPin("4321")
        lock.retain()
        lock.unlock("4321")
        lock.setRelockMinutes(1)
        lock.onBackground(external = false)
        advanceTimeBy(30_000L)
        lock.onForeground()
        assertFalse(lock.locked.value)
        lock.onBackground(external = false)
        advanceTimeBy(61_000L)
        lock.onForeground()
        assertTrue(lock.locked.value)
    }

    @Test
    fun aPickerOpenedFromTheArchiveIsNotLeavingIt() = runTest {
        val lock = newLock()
        lock.setPin("4321")
        lock.retain()
        lock.unlock("4321")
        lock.setRelockMinutes(0)
        lock.onBackground(external = true)
        lock.onForeground()
        assertFalse(lock.locked.value)
    }
}
