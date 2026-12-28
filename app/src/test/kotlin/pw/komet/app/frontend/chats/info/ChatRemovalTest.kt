package pw.komet.app.frontend.chats.info

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pw.komet.app.backend.protocol.ChatPayload
import pw.komet.app.backend.session.AccountSession
import pw.komet.app.core.database.KometDatabase

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class ChatRemovalTest {
    @Test
    fun aRefusalRestoresTheHeldChatAndReportsTheFailureOnMain() = runTest {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val database = Room.inMemoryDatabaseBuilder(context, KometDatabase::class.java).allowMainThreadQueries().build()
        val account = AccountSession(context, 1000L, database)
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val ids = listOf(-7L)
            account.chats.storeCreated(ChatPayload(id = JsonPrimitive(-7), type = "CHAT", owner = JsonPrimitive(2000)))
            account.chats.chats.first { it.isNotEmpty() }
            account.chats.hold(ids)
            account.chats.chats.first { it.isEmpty() }
            val failures = mutableListOf<Pair<Int, Thread>>()
            account.commitChatRemoval(ids, onFailure = { failures += it to Thread.currentThread() }) {
                account.chatActions.delete(it, forAll = true)
            }.join()
            assertEquals(listOf(1 to Thread.currentThread()), failures)
            assertEquals(ids, account.chats.chats.first { it.isNotEmpty() }.map { it.id })
        } finally {
            account.scope.coroutineContext.job.cancelAndJoin()
            Dispatchers.resetMain()
            database.close()
        }
    }
}
