package pw.komet.app.backend.session

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kolibri.sdk.ConfigBanner
import kolibri.sdk.ConfigBannerItem
import kolibri.sdk.ConfigServerDelta
import kolibri.sdk.WebAppPrivateAccess
import kolibri.sdk.hasPrivateWebAppBridge
import kolibri.sdk.webAppAllowedEvents
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pw.komet.app.backend.protocol.ChatPayload
import pw.komet.app.backend.protocol.ContentMessagePayload
import pw.komet.app.backend.protocol.LoginConfigPayload
import pw.komet.app.backend.protocol.LoginResponse
import pw.komet.app.core.database.KometDatabase
import pw.komet.app.core.database.SyncKeys
import pw.komet.app.core.database.put
import pw.komet.app.data.chats.ChatEntityMapper
import pw.komet.app.data.webapp.DigitalIdLaunch

private const val ACCOUNT_A = 100L
private const val ACCOUNT_B = 200L
private const val SHARED_CHAT = 7L

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class AccountSessionTest {
    private lateinit var database: KometDatabase
    private val sessions = mutableListOf<AccountSession>()

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            KometDatabase::class.java,
        ).allowMainThreadQueries().build()
    }

    @After
    fun tearDown() = runBlocking {
        sessions.forEach { it.scope.coroutineContext.job.cancelAndJoin() }
        database.close()
    }

    private fun session(accountId: Long) =
        AccountSession(ApplicationProvider.getApplicationContext(), accountId, database).also(sessions::add)

    private suspend fun <T : Any> await(block: suspend () -> T?): T =
        withContext(Dispatchers.Default) {
            withTimeout(5_000) {
                var value = block()
                while (value == null) {
                    delay(20)
                    value = block()
                }
                value
            }
        }

    private fun snapshot(title: String) = LoginResponse(
        chats = listOf(
            ChatPayload(
                id = JsonPrimitive(SHARED_CHAT),
                type = "DIALOG",
                title = title,
                participants = mapOf("100" to JsonPrimitive(0L), "200" to JsonPrimitive(0L)),
            ),
        ),
        config = LoginConfigPayload(),
    )

    private suspend fun seed(accountId: Long, title: String) {
        val session = session(accountId)
        session.chats.applyLoginSnapshot(snapshot(title))
        session.drafts.save(SHARED_CHAT, "draft of $title")
        database.messages().upsert(
            listOf(
                ChatEntityMapper.toMessageEntity(
                    ContentMessagePayload(
                        id = JsonPrimitive("m-$accountId"),
                        sender = JsonPrimitive(1L),
                        time = JsonPrimitive(1L),
                        text = "message of $title",
                    ),
                    accountId,
                    SHARED_CHAT,
                )!!,
            ),
        )
        database.syncState().put(accountId, SyncKeys.CHAT_MARKER, accountId.toString())
        await { session.drafts.draft(SHARED_CHAT) }
    }

    @Test
    fun digitalIdGrantsAreScopedToTheSnapshotGenerationAndNeverInferredFromAnEntry() = runTest {
        val apps = session(ACCOUNT_A).webApps
        val defaults = ConfigServerDelta(
            digitalIdBotId = "0", contactsSettingsMove = false, webAppPr = emptyList(), webAppPrV2 = emptyList(),
        )
        val snapshot = ConfigServerDelta(
            digitalIdBotId = "44",
            contactsSettingsMove = true,
            webAppPr = listOf("7", "8"),
            webAppPrV2 = listOf(WebAppPrivateAccess("7", 0), WebAppPrivateAccess("7", 5), WebAppPrivateAccess("9", 32)),
            inviteLink = "unrelated",
            settingsEntryBanners = listOf(ConfigBanner(listOf(ConfigBannerItem(appId = "44", startParam = "start")))),
        )
        apps.applyLogin("2", snapshot)
        val initial = apps.digitalIdConfig.value
        assertEquals(snapshot.copy(inviteLink = null, settingsEntryBanners = null), initial)
        assertEquals(DigitalIdLaunch(44, "start"), apps.digitalIdLaunch())
        assertEquals(0L, initial.webAppAllowedEvents("7"))
        assertEquals(1L, initial.webAppAllowedEvents("8"))
        assertEquals(32L, initial.webAppAllowedEvents("9"))
        assertFalse(initial.hasPrivateWebAppBridge("9"))
        assertFalse(initial.hasPrivateWebAppBridge("44"))
        apps.applyDelta("1", defaults)
        assertEquals(initial, apps.digitalIdConfig.value)

        apps.applyDelta("2", ConfigServerDelta(contactsSettingsMove = false, webAppPrV2 = listOf(WebAppPrivateAccess("9", 4))))
        apps.applyLogin("2", snapshot)
        val updated = apps.digitalIdConfig.value
        assertEquals(false, updated.contactsSettingsMove)
        assertEquals(1L, updated.webAppAllowedEvents("7"))
        assertTrue(updated.hasPrivateWebAppBridge("9"))
        assertEquals(DigitalIdLaunch(44, "start"), apps.digitalIdLaunch())
        apps.applyDelta("2", ConfigServerDelta(webAppPr = emptyList(), webAppPrV2 = emptyList()))
        assertFalse(apps.digitalIdConfig.value.hasPrivateWebAppBridge("7"))
        assertFalse(apps.digitalIdConfig.value.hasPrivateWebAppBridge("9"))

        apps.applyLogin("3", null)
        assertEquals(defaults, apps.digitalIdConfig.value)
        assertEquals(DigitalIdLaunch(8250447L), apps.digitalIdLaunch())
        assertFalse(apps.digitalIdConfig.value.hasPrivateWebAppBridge("8250447"))
    }

    @Test
    fun digitalIdRestoresOnlyThisAccountsConfigAndBannerWithoutReusingTheGeneration() = runTest {
        val apps = session(ACCOUNT_A).webApps
        val url = "https://example.org/id"
        val banner = ConfigBanner(listOf(ConfigBannerItem(icon = "digital", url = url)))
        apps.applyLogin("5", ConfigServerDelta(digitalIdBotId = "5", webAppPr = listOf("7")))
        apps.applyDelta("5", ConfigServerDelta(digitalIdBotId = "0", settingsEntryBanners = listOf(banner)))
        val restored = session(ACCOUNT_A).also { it.hydrate() }.webApps
        val other = session(ACCOUNT_B).also { it.hydrate() }.webApps
        assertTrue(restored.digitalIdConfig.value.hasPrivateWebAppBridge("7"))
        assertEquals(DigitalIdLaunch(null, url = url), restored.digitalIdLaunch())
        assertFalse(other.digitalIdConfig.value.hasPrivateWebAppBridge("7"))
        assertEquals(DigitalIdLaunch(8250447L), other.digitalIdLaunch())
        restored.applyLogin("5", ConfigServerDelta())
        assertFalse(restored.digitalIdConfig.value.hasPrivateWebAppBridge("7"))
        assertEquals(DigitalIdLaunch(8250447L), restored.digitalIdLaunch())
    }

    @Test
    fun changesWhileReadingTheSnapshotAreAppliedOnlyToTheirOwnGeneration() = runTest {
        val apps = session(ACCOUNT_A).webApps
        val snapshot = ConfigServerDelta(digitalIdBotId = "11", webAppPr = listOf("7"))
        apps.applyDelta("1", ConfigServerDelta(digitalIdBotId = "12"))
        apps.applyLogin("2", snapshot)
        assertEquals(DigitalIdLaunch(11L), apps.digitalIdLaunch())
        apps.awaitLogin()
        apps.applyDelta("3", ConfigServerDelta(digitalIdBotId = "22"))
        apps.applyDelta("3", ConfigServerDelta(webAppPr = emptyList()))
        assertEquals(DigitalIdLaunch(11L), apps.digitalIdLaunch())
        apps.applyLogin("3", snapshot)
        assertEquals(DigitalIdLaunch(22L), apps.digitalIdLaunch())
        assertFalse(apps.digitalIdConfig.value.hasPrivateWebAppBridge("7"))
    }

    @Test
    fun twoAccountsKeepTheSameChatIdApart() = runTest {
        seed(ACCOUNT_A, "A chat")
        seed(ACCOUNT_B, "B chat")

        assertEquals("A chat", database.chats().chat(ACCOUNT_A, SHARED_CHAT)!!.title)
        assertEquals("B chat", database.chats().chat(ACCOUNT_B, SHARED_CHAT)!!.title)
        assertEquals(
            "message of A chat",
            database.messages().latest(ACCOUNT_A, SHARED_CHAT, 10).single().text,
        )
        assertEquals(
            "message of B chat",
            database.messages().latest(ACCOUNT_B, SHARED_CHAT, 10).single().text,
        )
    }

    @Test
    fun erasingOneAccountLeavesTheOtherIntact() = runTest {
        seed(ACCOUNT_A, "A chat")
        seed(ACCOUNT_B, "B chat")

        database.eraseAccount(ACCOUNT_A)

        assertEquals(0, database.chats().count(ACCOUNT_A))
        assertEquals(0, database.messages().count(ACCOUNT_A, SHARED_CHAT))
        assertNull(database.drafts().draft(ACCOUNT_A, SHARED_CHAT))
        assertNull(database.syncState().value(ACCOUNT_A, SyncKeys.CHAT_MARKER))
        assertNull(database.accounts().account(ACCOUNT_A))

        assertEquals(1, database.chats().count(ACCOUNT_B))
        assertEquals(1, database.messages().count(ACCOUNT_B, SHARED_CHAT))
        assertEquals("draft of B chat", database.drafts().draft(ACCOUNT_B, SHARED_CHAT)?.text)
        assertEquals("200", database.syncState().value(ACCOUNT_B, SyncKeys.CHAT_MARKER))
    }

    @Test
    fun hydrateRestoresAnAccountAfterItsSessionIsClosed() = runTest {
        seed(ACCOUNT_A, "A chat")
        sessions.forEach { it.close() }
        sessions.clear()

        val restored = session(ACCOUNT_A)
        assertTrue(restored.hydrate())
        assertEquals("draft of A chat", restored.drafts.draft(SHARED_CHAT))
    }

    @Test
    fun hydrateReportsNothingForAnAccountThatWasErased() = runTest {
        seed(ACCOUNT_A, "A chat")
        database.eraseAccount(ACCOUNT_A)

        assertFalse(session(ACCOUNT_A).hydrate())
    }
}
