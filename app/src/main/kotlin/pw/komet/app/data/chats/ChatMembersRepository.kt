package pw.komet.app.data.chats

import pw.komet.app.backend.protocol.ChatMembersResponse
import pw.komet.app.backend.sdk.SdkCalls
import pw.komet.app.backend.sdk.SdkWire
import pw.komet.app.data.contacts.ContactRepository
import pw.komet.app.data.contacts.contactName

data class ChatMember(
    val id: Long,
    val name: String,
    val avatarUrl: String?,
    /** Saved in the address book; those are offered first when a mention is typed. */
    val isContact: Boolean,
    val verified: Boolean = false,
    val presenceStatus: Int = 0,
    val seenTime: Long = 0L,
)

/** [marker] is opaque (the server's marker, or the SDK's cursor) and stays as asked at the end. */
data class ChatMembersPage(val members: List<ChatMember>, val marker: String?)

/** One page of a chat's members after [marker] (null for the first); failures are thrown. */
fun interface ChatMembersSource {
    suspend fun page(chatId: Long, marker: String?, count: Int): Pair<ChatMembersResponse, String?>
}

/** The SDK sets its own page size; its cursor holds for one connection only. */
class SdkChatMembers(private val sdk: SdkCalls) : ChatMembersSource {
    override suspend fun page(chatId: Long, marker: String?, count: Int): Pair<ChatMembersResponse, String?> {
        val page = sdk.run { if (marker == null) chatsMembers(chatId) else chatsMembersNext(marker) }
        return SdkWire.decode(page.rawMsgpackHex, ChatMembersResponse.serializer()) to page.nextCursor
    }
}

/**
 * CHAT_MEMBERS (59), walked page by page with the server's marker. What it learns goes into
 * the shared contact source, so a name resolved here shows up in the chat list too.
 */
class ChatMembersRepository(
    private val contacts: ContactRepository,
    private val source: ChatMembersSource,
) {
    suspend fun page(chatId: Long, marker: String?, count: Int = PAGE): ChatMembersPage? {
        val (response, next) = runCatching { source.page(chatId, marker, count) }.getOrNull() ?: return null

        val members = response.members.mapNotNull { entry ->
            val contact = entry.contact ?: return@mapNotNull null
            val id = contact.resolvedId.takeIf { it != 0L } ?: return@mapNotNull null
            if (contact.resolvedAccountStatus != 0) return@mapNotNull null
            val name = contactName(contact)?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val avatarUrl = contact.baseUrl?.takeIf { it.isNotEmpty() }
            contacts.remember(id, name, verified = OFFICIAL in contact.options, avatarUrl = avatarUrl)
            entry.presence?.let { contacts.rememberPresence(id, it.resolvedStatus, it.resolvedSeen) }
            ChatMember(
                id = id,
                name = name,
                avatarUrl = avatarUrl,
                isContact = id in contacts.savedContactIds,
                verified = OFFICIAL in contact.options,
                presenceStatus = entry.presence?.resolvedStatus ?: 0,
                seenTime = entry.presence?.resolvedSeen ?: 0L,
            )
        }
        return ChatMembersPage(members, next ?: marker)
    }

    private companion object {
        const val PAGE = 50
        const val OFFICIAL = "OFFICIAL"
    }
}
