package pw.komet.app.backend.sdk

import kolibri.sdk.Chat
import kolibri.sdk.ChatPage
import kolibri.sdk.ConfigBanner
import kolibri.sdk.ConfigBannerItem
import kolibri.sdk.ConfigChatDelta
import kolibri.sdk.ConfigDelta
import kolibri.sdk.ConfigFolders
import kolibri.sdk.ConfigServerDelta
import kolibri.sdk.ConfigStoryLimits
import kolibri.sdk.ConfigUserDelta
import kolibri.sdk.LoginFolder
import kolibri.sdk.LoginPresence
import kolibri.sdk.LoginSnapshot
import kolibri.sdk.User
import kolibri.sdk.UserName
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Test
import pw.komet.app.data.stories.StoryParser
import pw.komet.app.data.webapp.MiniApps

class SdkLoginTest {
    @Test
    fun theSnapshotReadsAsTheLoginAnswer() {
        val response = SdkLogin.response(snapshot(), page())

        assertEquals(listOf(5L), response.chats.map { it.resolvedId })
        assertEquals(77L, response.chatMarker)
        assertEquals(1_700_000_000_000L, response.config.chats.getValue("5").resolvedDontDisturbUntil)
        assertEquals(2, response.config.chats.getValue("5").resolvedFavIndex)
        assertEquals(listOf(5L), response.config.chatFolders!!.folders.single().includedChatIds().toList())
        assertEquals(listOf("f1"), response.config.chatFolders!!.resolvedOrder())
        assertEquals(JsonPrimitive(true), response.config.user["SAFE_MODE"])
        assertEquals(JsonPrimitive("REPLY"), response.config.user["CHATS_PUSH_NOTIFICATION"])
        assertEquals(JsonNull, response.config.user["PUSH_DETAILS"])
        assertEquals(1, response.presence.getValue("9").resolvedStatus)
        assertEquals(1_700_000L, response.presence.getValue("9").resolvedSeen)

        val own = response.profile!!.contact!!
        assertEquals(7L, own.resolvedId)
        assertEquals(79990000000L, own.resolvedPhone)
        assertEquals("Анна Ким", own.names.single().fullName())
    }

    @Test
    fun theServerSettingsReachTheirReaders() {
        val server = SdkLogin.response(snapshot(), page()).config.server

        assertEquals("https://max.ru/u/x", server.getValue("invite-link").let { (it as JsonPrimitive).content })
        assertEquals(42L, MiniApps.moneyBotId(server))
        assertEquals(listOf(100L), MiniApps.entryAppIds(server).values.toList())
        assertEquals(5, StoryParser.config(server)!!.photoDurationSeconds)
    }

    @Test
    fun aConfigChangeIsShapedAsTheServersPush() {
        val push = SdkLogin.configPush(ConfigDelta(chats = listOf(ConfigChatDelta(chatId = "-3", dontDisturbUntil = "-1"))))

        assertEquals(JsonPrimitive(-1), push["config"]!!.jsonObject["chats"]!!.jsonObject["-3"]!!.jsonObject["dontDisturbUntil"])
    }

    private fun page() = ChatPage(
        items = listOf(Chat(id = "5", rawMsgpackHex = "82" + text("id") + "05" + text("type") + text("DIALOG"))),
        completion = "partial",
        nextMarker = 77,
    )

    private fun snapshot() = LoginSnapshot(
        profile = "android-26.45.0",
        generation = "1",
        userId = "7",
        ownContact = User(
            id = "7",
            phone = "79990000000",
            phonePresent = true,
            baseUrlPresent = false,
            baseRawUrlPresent = false,
            photoIdPresent = false,
            linkPresent = false,
            optionsPresent = false,
            names = listOf(UserName(kind = "ONEME", firstName = "Анна", lastName = "Ким")),
        ),
        presence = listOf(LoginPresence(userId = "9", status = 1, seenUnixSeconds = "1700000")),
        config = ConfigDelta(
            chats = listOf(ConfigChatDelta(chatId = "5", dontDisturbUntil = "1700000000000", favIndex = 2)),
            chatFolders = ConfigFolders(
                folders = listOf(LoginFolder(id = "f1", title = "Work", include = listOf("5"), filters = listOf("1"))),
                order = listOf("f1"),
            ),
            user = ConfigUserDelta(safeMode = true, chatsPushNotification = "REPLY", cleared = listOf("PUSH_DETAILS")),
            server = ConfigServerDelta(
                inviteLink = "https://max.ru/u/x",
                moneyTransferBotId = "42",
                settingsEntryBanners = listOf(
                    ConfigBanner(items = listOf(ConfigBannerItem(appId = "100", icon = "sferum", title = "Сферум"))),
                ),
                storiesConfig = ConfigStoryLimits(photoDuration = 5, cleared = emptyList()),
            ),
        ),
    )

    private fun text(value: String): String {
        val bytes = value.toByteArray()
        return "%02x".format(0xA0 + bytes.size) + bytes.joinToString("") { "%02x".format(it) }
    }
}
