package pw.komet.app.data.chats

import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pw.komet.app.backend.protocol.ChatConfigPayload
import pw.komet.app.backend.protocol.ChatFolderPayload
import pw.komet.app.backend.protocol.ChatPayload
import pw.komet.app.backend.protocol.ContentAttachmentPayload
import pw.komet.app.backend.protocol.ContentMessagePayload
import pw.komet.app.backend.protocol.ProtocolJson
import kolibri.sdk.Ksdk
import pw.komet.app.data.contacts.ContactRef

private const val MY_ID = 1000L
private const val PEER_ID = 2000L

class ChatListParserTest {
    private val peers = mapOf(
        PEER_ID to ContactRef("Peer Name", verified = false, avatarUrl = "https://example.invalid/a.png"),
        3000L to ContactRef("Group Member", verified = false, avatarUrl = null),
    )

    private fun contact(id: Long): ContactRef? = peers[id]

    private fun dialog(
        lastMessage: ContentMessagePayload? = null,
        marks: Map<String, Long> = mapOf(MY_ID.toString() to 0L, PEER_ID.toString() to 0L),
        unread: Int = 0,
    ) = ChatPayload(
        id = JsonPrimitive(MY_ID xor PEER_ID),
        type = "DIALOG",
        participants = marks.mapValues { JsonPrimitive(it.value) },
        lastMessage = lastMessage,
        newMessages = JsonPrimitive(unread),
        lastEventTime = JsonPrimitive(500L),
    )

    private fun message(
        text: String? = null,
        sender: Long = PEER_ID,
        time: Long = 400L,
        attaches: List<ContentAttachmentPayload> = emptyList(),
    ) = ContentMessagePayload(
        id = JsonPrimitive("m1"),
        sender = JsonPrimitive(sender),
        time = JsonPrimitive(time),
        text = text,
        attaches = attaches,
    )

    private fun parse(chat: ChatPayload, config: Map<String, ChatConfigPayload> = emptyMap()) =
        ChatListParser.parse(chat, MY_ID, config, emptyMap(), ::contact, now = 1_000L)

    @Test
    fun aManualMarkSurvivesAZeroCountUntilRead() {
        val payload = ProtocolJson.decodeFromString(
            ChatPayload.serializer(), """{"id":7,"newMessages":0,"markedAsUnread":true}""",
        )
        val preview = parse(payload)!!.preview
        assertTrue(preview.markedAsUnread)
        assertTrue(preview.hasUnread)
        assertEquals(0, preview.unreadCount)
        assertTrue(parse(payload.withReadMark(PEER_ID, 500L))!!.preview.hasUnread)
        assertFalse(parse(payload.withReadMark(MY_ID, 500L, clearUnread = true))!!.preview.hasUnread)
    }

    @Test
    fun aHiddenPinStaysInMetaButANewPinShows() {
        val chat = ProtocolJson.decodeFromString(
            ChatPayload.serializer(), """{"id":7,"hidePinnedMessage":true,"pinnedMessage":{"id":55,"text":"a"}}""",
        )
        fun meta(payload: ChatPayload) = ChatListParser.meta(payload, 7L, MY_ID, ::contact)
        assertEquals(55L, meta(chat).pinned?.id)
        assertNull(meta(chat).visiblePin)
        assertNull(meta(chat.withPinnedMessage(chat.pinnedMessage)).visiblePin)
        assertEquals(56L, meta(chat.withPinnedMessage(message().copy(id = JsonPrimitive(56)))).visiblePin?.id)
        assertFalse(meta(chat.withPinnedMessage(null)).hidePinnedMessage)
    }

    @Test
    fun muteModesUsePositiveSecondsOnlyForTimedMutes() {
        assertEquals(MuteRequest(Ksdk.MUTE_FOR, 3_600), MuteDuration.Hour.request(true))
        assertEquals(MuteRequest(Ksdk.MUTE_FOR, 14_400), MuteDuration.FourHours.request(true))
        assertEquals(MuteRequest(Ksdk.MUTE_FOR, 86_400), MuteDuration.Day.request(true))
        assertEquals(MuteRequest(Ksdk.MUTE_FOREVER, 0), MuteDuration.Forever.request(true))
        for (duration in MuteDuration.entries) assertEquals(MuteRequest(Ksdk.MUTE_OFF, 0), duration.request(false))
    }

    @Test
    fun onlyAChannelPreviewChecksForLiveStreams() {
        assertTrue(parse(dialog().copy(type = "CHANNEL"))!!.preview.isChannel)
        assertFalse(parse(dialog().copy(type = "CHAT"))!!.preview.isChannel)
        assertFalse(parse(dialog())!!.preview.isChannel)
    }

    @Test
    fun onlyAChannelWithCommentsEnabledOffersThreads() {
        val channel = ChatPayload(type = "CHANNEL", options = mapOf("COMMENTS" to JsonPrimitive(true)))
        fun enabled(chat: ChatPayload) = ChatListParser.meta(chat, -5, MY_ID, ::contact).commentsEnabled
        assertTrue(enabled(channel))
        assertFalse(enabled(channel.copy(options = emptyMap())))
        assertFalse(enabled(channel.copy(options = mapOf("COMMENTS" to JsonPrimitive(false)))))
        assertFalse(enabled(channel.copy(type = "CHAT")))
        assertFalse(enabled(channel.copy(type = "DIALOG")))
    }

    @Test
    fun dialogTakesNameAndAvatarFromTheResolvedPeer() {
        val parsed = parse(dialog(lastMessage = message(text = "hello")))!!

        assertEquals("Peer Name", parsed.preview.title)
        assertEquals("https://example.invalid/a.png", parsed.preview.avatarUrl)
        assertEquals(MessagePreview.Text("hello"), parsed.preview.preview)
        assertNull(parsed.preview.senderName)
    }

    @Test
    fun hiddenChatsAreDropped() {
        assertNull(parse(dialog().copy(status = "HIDDEN")))
    }

    @Test
    fun savedMessagesChatIsFlaggedInsteadOfNamedInTheDataLayer() {
        val parsed = parse(
            dialog(marks = mapOf(MY_ID.toString() to 0L)).copy(id = JsonPrimitive(0L)),
        )!!

        assertTrue(parsed.preview.isSavedMessages)
        assertNull(parsed.preview.title)
    }

    @Test
    fun outgoingMessageIsReadOnlyWhenAnotherParticipantMarkedItRead() {
        val readByPeer = parse(
            dialog(
                lastMessage = message(sender = MY_ID, time = 400L),
                marks = mapOf(MY_ID.toString() to 400L, PEER_ID.toString() to 400L),
            ),
        )!!
        val unreadByPeer = parse(
            dialog(
                lastMessage = message(sender = MY_ID, time = 400L),
                marks = mapOf(MY_ID.toString() to 400L, PEER_ID.toString() to 100L),
            ),
        )!!

        assertEquals(OwnStatus.READ, readByPeer.preview.ownStatus)
        assertEquals(OwnStatus.SENT, unreadByPeer.preview.ownStatus)
    }

    @Test
    fun incomingMessagesNeverCarryAnOwnStatus() {
        val parsed = parse(dialog(lastMessage = message(sender = PEER_ID)))!!

        assertNull(parsed.preview.ownStatus)
    }

    @Test
    fun groupChatsPrefixThePreviewWithTheResolvedSender() {
        val group = ChatPayload(
            id = JsonPrimitive(77L),
            type = "CHAT",
            title = "Team",
            participants = mapOf(
                MY_ID.toString() to JsonPrimitive(0L),
                "3000" to JsonPrimitive(0L),
            ),
            lastMessage = message(text = "ping", sender = 3000L),
        )

        val parsed = parse(group)!!

        assertEquals("Team", parsed.preview.title)
        assertEquals("Group Member", parsed.preview.senderName)
    }

    @Test
    fun attachmentsAreClassifiedInsteadOfLabelled() {
        val photo = parse(
            dialog(
                lastMessage = message(
                    attaches = listOf(ContentAttachmentPayload(type = "PHOTO")),
                ),
            ),
        )!!
        val videoNote = parse(
            dialog(
                lastMessage = message(
                    attaches = listOf(
                        ContentAttachmentPayload(type = "VIDEO", videoType = JsonPrimitive(1)),
                    ),
                ),
            ),
        )!!

        assertEquals(MessagePreview.Attachment(AttachmentPreview.Photo), photo.preview.preview)
        assertEquals(MessagePreview.Attachment(AttachmentPreview.VideoNote), videoNote.preview.preview)
    }

    @Test
    fun inlineKeyboardsAreNotTreatedAsThePreviewAttachment() {
        val parsed = parse(
            dialog(
                lastMessage = message(
                    attaches = listOf(
                        ContentAttachmentPayload(type = "INLINE_KEYBOARD"),
                        ContentAttachmentPayload(type = "FILE", name = "report.pdf"),
                    ),
                ),
            ),
        )!!

        assertEquals(
            MessagePreview.Attachment(AttachmentPreview.File, "report.pdf"),
            parsed.preview.preview,
        )
    }

    @Test
    fun mutedStateFollowsTheDoNotDisturbDeadline() {
        val config = mapOf(
            (MY_ID xor PEER_ID).toString() to ChatConfigPayload(dontDisturbUntil = JsonPrimitive(2_000L)),
        )
        val expired = mapOf(
            (MY_ID xor PEER_ID).toString() to ChatConfigPayload(dontDisturbUntil = JsonPrimitive(500L)),
        )
        val forever = mapOf(
            (MY_ID xor PEER_ID).toString() to ChatConfigPayload(dontDisturbUntil = JsonPrimitive(-1L)),
        )

        assertTrue(parse(dialog(), config)!!.preview.isMuted)
        assertFalse(ChatListParser.isMuted(parse(dialog(), config)!!.preview.dontDisturbUntil, 2_000))
        assertFalse(parse(dialog(), expired)!!.preview.isMuted)
        assertTrue(parse(dialog(), forever)!!.preview.isMuted)
    }

    @Test
    fun pinnedChatsSortBeforeOthersByFavouriteIndex() {
        fun parsed(id: Long, favIndex: Int, lastEvent: Long) = ParsedChat(
            id = id,
            type = "DIALOG",
            options = emptySet(),
            favIndex = favIndex,
            lastEventTime = lastEvent,
            preview = ChatPreview(id = id, title = "c$id"),
        )

        val ordered = ChatListParser.order(
            listOf(
                parsed(1, favIndex = 0, lastEvent = 900),
                parsed(2, favIndex = 2, lastEvent = 100),
                parsed(3, favIndex = 1, lastEvent = 50),
                parsed(4, favIndex = 0, lastEvent = 950),
            ),
        )

        assertEquals(listOf(3L, 2L, 4L, 1L), ordered.map { it.id })
    }

    @Test
    fun `meta carries the pinned message and its preview`() {
        val chat = ChatPayload(
            id = JsonPrimitive(55L),
            type = "CHAT",
            title = "Group",
            participants = mapOf(MY_ID.toString() to JsonPrimitive(0L)),
            pinnedMessage = ContentMessagePayload(
                id = JsonPrimitive(4242),
                sender = JsonPrimitive(PEER_ID),
                time = JsonPrimitive(9_000L),
                text = "Правила чата",
            ),
        )

        val meta = ChatListParser.meta(chat, 55L, MY_ID, ::contact)

        assertEquals(4242L, meta.pinned?.id)
        assertEquals(9_000L, meta.pinned?.time)
        assertEquals(MessagePreview.Text("Правила чата"), meta.pinned?.preview)
    }

    @Test
    fun `a pinned photo without a caption previews as an attachment`() {
        val chat = ChatPayload(
            id = JsonPrimitive(55L),
            type = "CHAT",
            participants = mapOf(MY_ID.toString() to JsonPrimitive(0L)),
            pinnedMessage = ContentMessagePayload(
                id = JsonPrimitive(7L),
                attaches = listOf(ContentAttachmentPayload(type = "PHOTO")),
            ),
        )

        val meta = ChatListParser.meta(chat, 55L, MY_ID, ::contact)

        assertEquals(MessagePreview.Attachment(AttachmentPreview.Photo), meta.pinned?.preview)
    }

    @Test
    fun `only a group admin may pin`() {
        val base = ChatPayload(
            id = JsonPrimitive(55L),
            type = "CHAT",
            participants = mapOf(MY_ID.toString() to JsonPrimitive(0L)),
        )

        assertFalse(ChatListParser.meta(base, 55L, MY_ID, ::contact).canPin)
        assertTrue(
            ChatListParser.meta(base.copy(owner = JsonPrimitive(MY_ID)), 55L, MY_ID, ::contact).canPin,
        )
        assertTrue(
            ChatListParser.meta(
                base.copy(admins = listOf(JsonPrimitive(MY_ID))),
                55L,
                MY_ID,
                ::contact,
            ).canPin,
        )
        assertTrue(
            ChatListParser.meta(
                base.copy(options = mapOf("ALL_CAN_PIN_MESSAGE" to JsonPrimitive(true))),
                55L,
                MY_ID,
                ::contact,
            ).canPin,
        )
    }

    @Test
    fun `a dialog never pins`() {
        val chat = ChatPayload(
            id = JsonPrimitive(9L),
            type = "DIALOG",
            owner = JsonPrimitive(MY_ID),
            participants = mapOf(
                MY_ID.toString() to JsonPrimitive(0L),
                PEER_ID.toString() to JsonPrimitive(0L),
            ),
        )

        assertFalse(ChatListParser.meta(chat, 9L, MY_ID, ::contact).canPin)
    }
}

class FolderParserTest {
    private fun chat(
        id: Long,
        type: String,
        unread: Int = 0,
        options: Set<String> = emptySet(),
        muted: Boolean = false,
        owner: Long = 0L,
        admins: Set<Long> = emptySet(),
    ) = ParsedChat(
        id = id,
        type = type,
        options = options,
        favIndex = 0,
        lastEventTime = 0L,
        preview = ChatPreview(id = id, title = "c$id", unreadCount = unread, isMuted = muted),
        owner = owner,
        adminIds = admins,
    )

    @Test
    fun explicitlyIncludedChatsMatchWithoutFilters() {
        val folder = ParsedFolder("f1", "Work", include = setOf(42L), filters = emptyList())

        assertTrue(FolderParser.matches(chat(42L, "DIALOG"), folder, MY_ID, emptySet()))
        assertFalse(FolderParser.matches(chat(43L, "DIALOG"), folder, MY_ID, emptySet()))
    }

    @Test
    fun aRestrictionAlonePicksFromEveryChat() {
        val fresh = ParsedFolder("new", "Новые", emptySet(), filters = listOf(0))

        assertTrue(FolderParser.matches(chat(1L, "DIALOG", unread = 2), fresh, MY_ID, emptySet()))
        assertTrue(FolderParser.matches(chat(2L, "CHANNEL", unread = 1), fresh, MY_ID, emptySet()))
        assertFalse(FolderParser.matches(chat(3L, "CHAT"), fresh, MY_ID, emptySet()))
    }

    @Test
    fun aRestrictionWithChosenChatsKeepsToThem() {
        val folder = ParsedFolder("f", "Few", include = setOf(1L), filters = listOf(0))

        assertTrue(FolderParser.matches(chat(1L, "DIALOG", unread = 2), folder, MY_ID, emptySet()))
        assertFalse(FolderParser.matches(chat(2L, "DIALOG", unread = 2), folder, MY_ID, emptySet()))
    }

    @Test
    fun unreadAndChannelFiltersUseTheirWireCodes() {
        val unread = ParsedFolder("f2", "Unread", emptySet(), filters = listOf(4, 0))
        val channels = ParsedFolder("f3", "Channels", emptySet(), filters = listOf(2))

        assertTrue(FolderParser.matches(chat(1L, "DIALOG", unread = 3), unread, MY_ID, emptySet()))
        assertFalse(FolderParser.matches(chat(1L, "DIALOG"), unread, MY_ID, emptySet()))
        assertTrue(FolderParser.matches(chat(2L, "CHANNEL"), channels, MY_ID, emptySet()))
    }

    @Test
    fun contactAndNonContactFiltersSplitDialogsByTheAddressBook() {
        val contacts = ParsedFolder("f4", "Contacts", emptySet(), filters = listOf(8))
        val strangers = ParsedFolder("f5", "Others", emptySet(), filters = listOf(9))
        val saved = setOf(PEER_ID)
        val dialogWithContact = chat(MY_ID xor PEER_ID, "DIALOG")
        val dialogWithStranger = chat(MY_ID xor 9999L, "DIALOG")

        assertTrue(FolderParser.matches(dialogWithContact, contacts, MY_ID, saved))
        assertFalse(FolderParser.matches(dialogWithStranger, contacts, MY_ID, saved))
        assertTrue(FolderParser.matches(dialogWithStranger, strangers, MY_ID, saved))
        assertFalse(FolderParser.matches(dialogWithContact, strangers, MY_ID, saved))
    }

    @Test
    fun botDialogsAreExcludedFromContactFilters() {
        val contacts = ParsedFolder("f6", "Contacts", emptySet(), filters = listOf(8))
        val bots = ParsedFolder("f7", "Bots", emptySet(), filters = listOf(10))
        val bot = chat(MY_ID xor PEER_ID, "DIALOG", options = setOf("BOT"))

        assertFalse(FolderParser.matches(bot, contacts, MY_ID, setOf(PEER_ID)))
        assertTrue(FolderParser.matches(bot, bots, MY_ID, setOf(PEER_ID)))
    }

    @Test
    fun serverSuppliedAllChatsFoldersAreRecognisedByIdAndTitle() {
        assertTrue(FolderParser.isAllFolder(ParsedFolder(ALL_CHATS_FOLDER_ID, "", emptySet(), emptyList())))
        assertTrue(FolderParser.isAllFolder(ParsedFolder("x", "Все чаты", emptySet(), emptyList())))
        assertTrue(FolderParser.isAllFolder(ParsedFolder("x", "All chats", emptySet(), emptyList())))
        assertFalse(FolderParser.isAllFolder(ParsedFolder("x", "Work", emptySet(), emptyList())))
    }

    @Test
    fun folderTitlesKeepTheServerEmojiPrefix() {
        val folder = FolderParser.parse(
            ChatFolderPayload(id = JsonPrimitive("f8"), title = "Work", emoji = "💼"),
        )!!

        assertEquals("💼 Work", folder.title)
    }

    /**
     * The bug this guards: folding every filter into one "any" turned "unread channels"
     * into "unread OR channel", which let every unread dialog into the folder.
     */
    @Test
    fun aRestrictionNarrowsTheTypeInsteadOfWideningTheFolder() {
        val unreadChannels = ParsedFolder("f", "Unread channels", emptySet(), filters = listOf(2, 0))

        assertTrue(FolderParser.matches(chat(1L, "CHANNEL", unread = 2), unreadChannels, MY_ID, emptySet()))
        assertFalse(FolderParser.matches(chat(2L, "CHANNEL"), unreadChannels, MY_ID, emptySet()))
        assertFalse(FolderParser.matches(chat(3L, "DIALOG", unread = 5), unreadChannels, MY_ID, emptySet()))
    }

    @Test
    fun everyRestrictionHasToHold() {
        val unreadAndMuted = ParsedFolder("f", "Noisy", emptySet(), filters = listOf(4, 0, 7))

        assertTrue(
            FolderParser.matches(chat(1L, "DIALOG", unread = 1, muted = true), unreadAndMuted, MY_ID, emptySet()),
        )
        assertFalse(
            FolderParser.matches(chat(2L, "DIALOG", unread = 1), unreadAndMuted, MY_ID, emptySet()),
        )
    }

    @Test
    fun anyOfTheNamedTypesWillDo() {
        val groupsAndChannels = ParsedFolder("f", "Public", emptySet(), filters = listOf(2, 3))

        assertTrue(FolderParser.matches(chat(1L, "CHANNEL"), groupsAndChannels, MY_ID, emptySet()))
        assertTrue(FolderParser.matches(chat(2L, "CHAT"), groupsAndChannels, MY_ID, emptySet()))
        assertFalse(FolderParser.matches(chat(3L, "DIALOG"), groupsAndChannels, MY_ID, emptySet()))
    }

    /** A folder that only restricts has nothing to restrict, as in the original. */
    @Test
    fun aFolderWithoutATypeFilterHoldsOnlyWhatItNames() {
        val onlyUnread = ParsedFolder("f", "Unread", include = setOf(9L), filters = listOf(0))

        assertTrue(FolderParser.matches(chat(9L, "DIALOG", unread = 1), onlyUnread, MY_ID, emptySet()))
        assertFalse(FolderParser.matches(chat(1L, "DIALOG", unread = 1), onlyUnread, MY_ID, emptySet()))
    }

    @Test
    fun ownerAndAdminFoldersReadTheChatsRoles() {
        val owned = ParsedFolder("f", "Mine", emptySet(), filters = listOf(3, 5))
        val administered = ParsedFolder("g", "Admin", emptySet(), filters = listOf(3, 6))

        assertTrue(FolderParser.matches(chat(1L, "CHAT", owner = MY_ID), owned, MY_ID, emptySet()))
        assertFalse(FolderParser.matches(chat(2L, "CHAT", owner = 7L), owned, MY_ID, emptySet()))
        assertTrue(
            FolderParser.matches(chat(3L, "CHAT", owner = 7L, admins = setOf(MY_ID)), administered, MY_ID, emptySet()),
        )
        assertFalse(FolderParser.matches(chat(4L, "CHAT", owner = 7L), administered, MY_ID, emptySet()))
    }

    @Test
    fun aRestrictionTheAppDoesNotKnowRestrictsNothing() {
        val marked = ParsedFolder("f", "Marked", emptySet(), filters = listOf(4, 12))

        assertTrue(FolderParser.matches(chat(1L, "DIALOG"), marked, MY_ID, emptySet()))
    }
}
