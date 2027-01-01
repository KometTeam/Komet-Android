package pw.komet.app.data.profile

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kolibri.sdk.ProfileDeletionTime
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pw.komet.app.backend.ApiError
import pw.komet.app.backend.ApiException
import pw.komet.app.core.database.KometDatabase
import pw.komet.app.core.database.SyncKeys
import pw.komet.app.core.database.put
import pw.komet.app.testing.unused

private const val DEADLINE = 4_102_444_800_000L

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class ProfileDeletionTest {
    private lateinit var database: KometDatabase

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), KometDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() = database.close()

    private class Source : ProfileSource by unused() {
        var read: suspend () -> ProfileDeletionTime = { ProfileDeletionTime() }

        override suspend fun deletionTime() = profileDeletionTime(read())

        override suspend fun setDeletion(delete: Boolean) = if (delete) DEADLINE else 0L
    }

    private suspend fun cached() = database.syncState().value(7L, SyncKeys.PROFILE_DELETION)

    @Test
    fun aDeadlineFromAnotherDeviceSurvivesRestartAndZeroOrAbsentClearsIt() = runTest {
        val source = Source()
        val repository = ProfileRepository(this, 7L, database, source)
        for (cleared in listOf(ProfileDeletionTime("0"), ProfileDeletionTime())) {
            source.read = { ProfileDeletionTime(DEADLINE.toString()) }
            repository.refreshDeletion()
            assertEquals(DEADLINE, repository.deletionAt.value)
            val restarted = ProfileRepository(this, 7L, database, source)
            restarted.hydrate()
            assertEquals(DEADLINE, restarted.deletionAt.value)

            source.read = { cleared }
            restarted.refreshDeletion()
            assertNull(restarted.deletionAt.value)
            assertEquals("0", cached())
        }
    }

    @Test
    fun failedAndMalformedReadsLeaveTheCachedDeadlineAlone() = runTest {
        database.syncState().put(7L, SyncKeys.PROFILE_DELETION, DEADLINE.toString())
        val source = Source()
        val repository = ProfileRepository(this, 7L, database, source)
        repository.hydrate()
        source.read = { throw ApiException(ApiError.NotConnected) }
        repository.refreshDeletion()
        assertEquals(DEADLINE, repository.deletionAt.value)
        assertEquals(DEADLINE.toString(), cached())

        source.read = { ProfileDeletionTime("bad") }
        repository.refreshDeletion()
        assertEquals(DEADLINE, repository.deletionAt.value)
        assertEquals(DEADLINE.toString(), cached())
    }

    @Test
    fun aLateReadCannotUndoEitherDeletionReceipt() = runTest {
        val source = Source()
        val repository = ProfileRepository(this, 7L, database, source)
        for (delete in listOf(true, false)) {
            val reply = CompletableDeferred<ProfileDeletionTime>()
            source.read = { reply.await() }
            val refresh = launch(start = CoroutineStart.UNDISPATCHED) { repository.refreshDeletion() }
            repository.setDeletion(delete)
            reply.complete(ProfileDeletionTime(if (delete) null else DEADLINE.toString()))
            refresh.join()

            assertEquals(if (delete) DEADLINE else null, repository.deletionAt.value)
            assertEquals(if (delete) DEADLINE.toString() else "0", cached())
        }
    }
}
