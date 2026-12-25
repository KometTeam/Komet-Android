package pw.komet.app.data.chats

import pw.komet.app.backend.protocol.ChatConfigPayload
import pw.komet.app.backend.protocol.ChatPayload
import pw.komet.app.backend.protocol.ContentMessagePayload
import pw.komet.app.backend.protocol.ProtocolJson
import pw.komet.app.core.database.ChatEntity
import pw.komet.app.core.database.ChatParticipantEntity
import pw.komet.app.core.database.MessageEntity

/**
 * The raw server row is kept in `payload`, so [ChatListParser] stays the only place that
 * reads the protocol; the columns beside it exist purely so SQL can order and filter.
 */
object ChatEntityMapper {
    fun toEntity(
        chat: ChatPayload,
        accountId: Long,
        config: ChatConfigPayload?,
        archived: Boolean = false,
        now: Long = System.currentTimeMillis(),
    ): ChatEntity? {
        val id = chat.resolvedIdOrNull ?: return null
        return ChatEntity(
            accountId = accountId,
            id = id,
            type = ChatListParser.chatType(chat),
            title = chat.title?.takeIf { it.isNotEmpty() },
            iconUrl = chat.baseIconUrl?.takeIf { it.isNotEmpty() },
            lastEventTime = chat.resolvedLastEventTime,
            lastMessageTime = chat.lastMessage?.resolvedTime ?: 0L,
            unreadCount = chat.resolvedUnreadCount,
            favIndex = config?.resolvedFavIndex ?: 0,
            dontDisturbUntil = config?.resolvedDontDisturbUntil ?: 0L,
            status = chat.status,
            hidden = chat.status == "HIDDEN",
            archived = archived,
            payload = ProtocolJson.encodeToString(ChatPayload.serializer(), chat),
            cachedAt = now,
        )
    }

    fun toParticipants(chat: ChatPayload, accountId: Long): List<ChatParticipantEntity> {
        val chatId = chat.resolvedIdOrNull ?: return emptyList()
        return chat.participantMarks().map { (participantId, mark) ->
            ChatParticipantEntity(
                accountId = accountId,
                chatId = chatId,
                participantId = participantId,
                readMark = mark,
                admin = false,
                owner = false,
            )
        }
    }

    fun toPayload(entity: ChatEntity): ChatPayload =
        ProtocolJson.decodeFromString(ChatPayload.serializer(), entity.payload)

    fun toMessageEntity(
        message: ContentMessagePayload,
        accountId: Long,
        chatId: Long,
    ): MessageEntity? {
        val id = message.resolvedId ?: return null
        return MessageEntity(
            accountId = accountId,
            id = id,
            chatId = chatId,
            senderId = message.resolvedSender,
            time = message.resolvedTime,
            text = message.text?.takeIf { it.isNotEmpty() },
            status = message.status?.takeIf { it.isNotEmpty() },
            deleted = message.status == "REMOVED",
            payload = ProtocolJson.encodeToString(ContentMessagePayload.serializer(), message),
        )
    }

    fun toMessagePayload(entity: MessageEntity): ContentMessagePayload =
        ProtocolJson.decodeFromString(ContentMessagePayload.serializer(), entity.payload)
}
