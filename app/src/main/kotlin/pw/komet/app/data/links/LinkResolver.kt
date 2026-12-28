package pw.komet.app.data.links

import pw.komet.app.backend.ApiError
import pw.komet.app.backend.ApiException
import pw.komet.app.backend.asApiError
import pw.komet.app.backend.protocol.ChatPayload
import pw.komet.app.backend.protocol.ContentMessagePayload
import pw.komet.app.backend.protocol.LinkInfoResponse
import pw.komet.app.backend.protocol.intValue
import pw.komet.app.data.chats.ChatRepository
import pw.komet.app.data.contacts.contactName
import kotlin.coroutines.cancellation.CancellationException

/** What the server recognised behind an address. */
sealed interface ResolvedLink {
    data class User(val contactId: Long, val name: String?, val avatarUrl: String?) : ResolvedLink

    data class Chat(val chat: ChatPayload, val message: ContentMessagePayload? = null) : ResolvedLink {
        val chatId: Long get() = chat.resolvedId

        fun invitation(link: MaxLink.Content): LinkInvitation? {
            if (link.kind != MaxLink.Kind.Invite || chat.type == "DIALOG") return null
            val group = chat.type == "CHAT" || chat.type == "GROUP_CHAT"
            if (!group && chat.access != "PRIVATE") return null
            return LinkInvitation(
                url = link.url,
                chatId = chatId,
                group = group,
                title = chat.title?.trim()?.ifEmpty { null },
                avatarUrl = chat.baseIconUrl?.ifBlank { null } ?: chat.baseUrl,
                members = chat.participantsCount.intValue()?.takeIf { it >= 0 },
            )
        }
    }

    /** `chat.denied` is a chat the account may not see, the original's "no access" card. */
    data class Failed(val error: ApiError) : ResolvedLink {
        val accessDenied: Boolean get() = (error as? ApiError.Server)?.key == "chat.denied"
    }
}

class LinkInvitation(
    val url: String,
    val chatId: Long,
    val group: Boolean,
    val title: String?,
    val avatarUrl: String?,
    val members: Int?,
)

sealed interface LinkJoin {
    data class Joined(val chat: ChatPayload) : LinkJoin
    data object RequestSubmitted : LinkJoin
    data class Failed(val error: ApiError) : LinkJoin
}

/**
 * LINK_INFO (89) and CHAT_JOIN (57), the original's `LinkModule`: a `@name` written in a
 * message, an invite or a public address is looked up here, and a chat is joined with the
 * address itself. A joined chat is stored at once, so it is in the list before it is opened.
 */
class LinkResolver internal constructor(
    private val storeJoined: suspend (ChatPayload) -> Unit,
    private val source: LinkSource,
) {
    constructor(chats: ChatRepository, source: LinkSource) : this(chats::storeCreated, source)

    suspend fun resolve(link: MaxLink.Content): ResolvedLink? {
        if (link.kind != MaxLink.Kind.Invite) return resolve(link.lookup, link.baseUrl)
        return try {
            val chat = source.inspectGroupInvite(link.url)
            if (chat.resolvedId == 0L) return ResolvedLink.Failed(ApiError.MalformedResponse)
            ResolvedLink.Chat(chat)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val error = e.asApiError()
            if (error == ApiError.Rejected("unsupported_capability")) resolve(link.url) else ResolvedLink.Failed(error)
        }
    }

    suspend fun resolve(url: String): ResolvedLink? {
        val response: LinkInfoResponse = try {
            source.info(url)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return ResolvedLink.Failed(e.asApiError())
        }

        response.chat?.takeIf { it.resolvedId != 0L }?.let { return ResolvedLink.Chat(it, response.message) }

        val contact = response.user?.contact ?: return null
        val id = contact.resolvedId
        if (id == 0L) return null
        return ResolvedLink.User(
            contactId = id,
            name = contactName(contact),
            avatarUrl = contact.baseUrl?.takeIf { it.isNotEmpty() },
        )
    }

    /**
     * The original's `_resolve`: [lookup] first — a post's own address — and, when that names
     * neither a chat nor a person and is not a refusal, the chat's address [baseUrl].
     */
    suspend fun resolve(lookup: String, baseUrl: String): ResolvedLink? {
        val first = resolve(lookup)
        if (lookup == baseUrl) return first
        if (first is ResolvedLink.Chat || first is ResolvedLink.User) return first
        if (first is ResolvedLink.Failed && first.accessDenied) return first
        return resolve(baseUrl)
    }

    suspend fun join(url: String, chatId: Long, groupInvite: Boolean = false): LinkJoin = try {
        val result = source.join(url, groupInvite)
        if (result is LinkJoin.Joined) {
            if (chatId == 0L || result.chat.resolvedId != chatId) throw ApiException(ApiError.MalformedResponse)
            storeJoined(result.chat)
        }
        result
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        LinkJoin.Failed(e.asApiError())
    }

    /** The address a nickname stands for, as the original builds it. */
    fun nicknameUrl(nickname: String): String = "https://max.ru/$nickname"
}
