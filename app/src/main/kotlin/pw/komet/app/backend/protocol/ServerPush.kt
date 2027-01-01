package pw.komet.app.backend.protocol

import kolibri.sdk.ConfigServerDelta
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import pw.komet.app.backend.Opcode

sealed interface ServerPush {
    val opcode: Opcode?
    val rawOpcode: Int

    data class Message(
        val chatId: Long,
        val message: ContentMessagePayload,
    ) : ServerPush {
        override val opcode = Opcode.NOTIF_MESSAGE
        override val rawOpcode = opcode.wireValue
    }

    sealed interface CommentEvent : ServerPush {
        val chatId: Long
        val postId: Long
    }

    data class Comment(
        override val chatId: Long,
        override val postId: Long,
        val message: ContentMessagePayload,
    ) : CommentEvent {
        override val opcode = Opcode.NOTIF_MESSAGE
        override val rawOpcode = opcode.wireValue
    }

    data class CommentsDeleted(
        override val chatId: Long,
        override val postId: Long,
        val messageIds: Set<String>,
    ) : CommentEvent {
        override val opcode = Opcode.NOTIF_MSG_DELETE
        override val rawOpcode = opcode.wireValue
    }

    data class CommentReactions(
        override val chatId: Long,
        override val postId: Long,
        val messageId: String,
        val info: ReactionInfoPayload,
        val own: Boolean,
    ) : CommentEvent {
        override val opcode = if (own) Opcode.NOTIF_OWN_REACTION_CHANGED else Opcode.NOTIF_MSG_REACTIONS_CHANGED
        override val rawOpcode = opcode.wireValue
    }

    data class Mark(
        val chatId: Long,
        val userId: Long,
        val mark: Long,
        val setAsUnread: Boolean,
        /** What the server counts unread after an own mark, when it says. */
        val unread: Int? = null,
    ) : ServerPush {
        override val opcode = Opcode.NOTIF_MARK
        override val rawOpcode = opcode.wireValue
    }

    data class Presence(
        val userId: Long,
        val status: Int,
        val seen: Long,
    ) : ServerPush {
        override val opcode = Opcode.NOTIF_PRESENCE
        override val rawOpcode = opcode.wireValue
    }

    data class MessagesDeleted(
        val chatId: Long,
        val messageIds: Set<String>,
    ) : ServerPush {
        override val opcode = Opcode.NOTIF_MSG_DELETE
        override val rawOpcode = opcode.wireValue
    }

    data class Typing(
        val chatId: Long,
        val userId: Long,
        val type: String,
    ) : ServerPush {
        override val opcode = Opcode.NOTIF_TYPING
        override val rawOpcode = opcode.wireValue
    }

    /** [ownKnown] false: the push carries only the counters, and the account's own reaction stays as stored. */
    data class ReactionsChanged(
        val chatId: Long,
        val messageId: String,
        val info: ReactionInfoPayload,
        val ownKnown: Boolean,
    ) : ServerPush {
        override val opcode = Opcode.NOTIF_MSG_REACTIONS_CHANGED
        override val rawOpcode = opcode.wireValue
    }

    class ConfigChanged(
        val generation: String,
        val server: ConfigServerDelta?,
        val payload: JsonObject,
    ) : ServerPush {
        override val opcode = Opcode.NOTIF_CONFIG
        override val rawOpcode = opcode.wireValue
    }

    data class Unsupported(
        override val rawOpcode: Int,
        val payload: JsonObject,
    ) : ServerPush {
        override val opcode = Opcode.fromWireValue(rawOpcode)
    }
}

internal object ServerPushDecoder {
    fun decode(rawOpcode: Int, json: String): ServerPush? {
        val payload = try {
            ProtocolJson.parseToJsonElement(json).jsonObject
        } catch (_: IllegalArgumentException) {
            return null
        } catch (_: SerializationException) {
            return null
        }
        return when (Opcode.fromWireValue(rawOpcode)) {
            Opcode.NOTIF_MESSAGE -> decodeMessage(rawOpcode, payload)
            Opcode.NOTIF_MARK -> decodeMark(rawOpcode, payload)
            Opcode.NOTIF_PRESENCE -> decodePresence(rawOpcode, payload)
            Opcode.NOTIF_MSG_DELETE -> decodeMessagesDeleted(rawOpcode, payload)
            Opcode.NOTIF_MSG_REACTIONS_CHANGED, Opcode.NOTIF_OWN_REACTION_CHANGED -> decodeReactionsChanged(rawOpcode, payload)
            Opcode.NOTIF_TYPING -> decodeTyping(rawOpcode, payload)
            else -> ServerPush.Unsupported(rawOpcode, payload)
        }
    }

    private fun decodeMessage(rawOpcode: Int, payload: JsonObject): ServerPush {
        val data = decode<NotificationMessagePayload>(payload) ?: return ServerPush.Unsupported(rawOpcode, payload)
        val chatId = data.chatId.asLong() ?: return ServerPush.Unsupported(rawOpcode, payload)
        val message = data.message ?: return ServerPush.Unsupported(rawOpcode, payload)
        val raw = payload["message"] as? JsonObject
        val postId = payload["postId"].longValue() ?: raw?.get("postId").longValue()
            ?: (raw?.get("link") as? JsonObject)?.get("postId").longValue()
        if (postId != null && postId != 0L) return ServerPush.Comment(chatId, postId, message)
        return ServerPush.Message(chatId, message)
    }

    private fun decodeMark(rawOpcode: Int, payload: JsonObject): ServerPush {
        val data = decode<MarkPayload>(payload) ?: return ServerPush.Unsupported(rawOpcode, payload)
        val chatId = data.chatId.asLong() ?: return ServerPush.Unsupported(rawOpcode, payload)
        val userId = data.userId.asLong() ?: return ServerPush.Unsupported(rawOpcode, payload)
        val mark = data.mark.asLong() ?: return ServerPush.Unsupported(rawOpcode, payload)
        return ServerPush.Mark(chatId, userId, mark, data.setAsUnread, data.unread.asLong()?.toInt())
    }

    private fun decodePresence(rawOpcode: Int, payload: JsonObject): ServerPush {
        val data = decode<PresencePayload>(payload) ?: return ServerPush.Unsupported(rawOpcode, payload)
        val userId = data.userId.asLong() ?: return ServerPush.Unsupported(rawOpcode, payload)
        val presence = data.presence ?: return ServerPush.Unsupported(rawOpcode, payload)
        return ServerPush.Presence(
            userId = userId,
            status = presence.status.asInt() ?: 0,
            seen = presence.seen.asLong() ?: 0L,
        )
    }

    private fun decodeMessagesDeleted(rawOpcode: Int, payload: JsonObject): ServerPush {
        val data = decode<MessagesDeletedPayload>(payload)
            ?: return ServerPush.Unsupported(rawOpcode, payload)
        val chatId = data.chatId.asLong() ?: data.chat?.id.asLong()
            ?: return ServerPush.Unsupported(rawOpcode, payload)
        val ids = data.messageIds.mapNotNullTo(LinkedHashSet()) { it.asText() }
        val postId = payload["postId"].longValue()
        if (postId != null && postId != 0L) return ServerPush.CommentsDeleted(chatId, postId, ids)
        return ServerPush.MessagesDeleted(chatId, ids)
    }

    private fun decodeTyping(rawOpcode: Int, payload: JsonObject): ServerPush {
        val data = decode<TypingPayload>(payload) ?: return ServerPush.Unsupported(rawOpcode, payload)
        val chatId = data.chatId.asLong() ?: return ServerPush.Unsupported(rawOpcode, payload)
        val userId = data.userId.asLong() ?: return ServerPush.Unsupported(rawOpcode, payload)
        return ServerPush.Typing(chatId, userId, data.type.orEmpty())
    }

    private fun decodeReactionsChanged(rawOpcode: Int, payload: JsonObject): ServerPush {
        val data = decode<ReactionsChangedPayload>(payload)
            ?: return ServerPush.Unsupported(rawOpcode, payload)
        val chatId = data.chatId.asLong() ?: return ServerPush.Unsupported(rawOpcode, payload)
        val messageId = data.messageId?.asText() ?: return ServerPush.Unsupported(rawOpcode, payload)
        val postId = payload["postId"].longValue()
        val own = rawOpcode == Opcode.NOTIF_OWN_REACTION_CHANGED.wireValue
        if (postId != null && postId != 0L) {
            val info = data.reactionInfo ?: decode<ReactionInfoPayload>(payload)?.takeIf {
                !own && ("counters" in payload || it.resolvedTotal == 0 && "totalCount" in payload)
            } ?: return ServerPush.Unsupported(rawOpcode, payload)
            return ServerPush.CommentReactions(chatId, postId, messageId, info, own)
        }
        data.reactionInfo?.let { return ServerPush.ReactionsChanged(chatId, messageId, it, ownKnown = true) }
        if (own) return ServerPush.Unsupported(rawOpcode, payload)
        if ("counters" !in payload && "totalCount" !in payload) {
            return ServerPush.ReactionsChanged(chatId, messageId, ReactionInfoPayload(), ownKnown = true)
        }
        val counters = decode<ReactionInfoPayload>(payload) ?: return ServerPush.Unsupported(rawOpcode, payload)
        return ServerPush.ReactionsChanged(chatId, messageId, counters, ownKnown = false)
    }

    private inline fun <reified T> decode(payload: JsonObject): T? = try {
        ProtocolJson.decodeFromJsonElement(payload)
    } catch (_: SerializationException) {
        null
    }
}

@Serializable
private data class NotificationMessagePayload(
    val chatId: JsonElement? = null,
    val message: ContentMessagePayload? = null,
)

@Serializable
private data class MarkPayload(
    val chatId: JsonElement? = null,
    val userId: JsonElement? = null,
    val mark: JsonElement? = null,
    val setAsUnread: Boolean = false,
    val unread: JsonElement? = null,
)

@Serializable
private data class PresencePayload(
    val userId: JsonElement? = null,
    val presence: PresenceStatePayload? = null,
)

@Serializable
private data class PresenceStatePayload(
    val status: JsonElement? = null,
    val seen: JsonElement? = null,
)

@Serializable
private data class MessagesDeletedPayload(
    val chatId: JsonElement? = null,
    val chat: ChatReferencePayload? = null,
    val messageIds: JsonArray = JsonArray(emptyList()),
)

@Serializable
private data class TypingPayload(
    val chatId: JsonElement? = null,
    val userId: JsonElement? = null,
    val type: String? = null,
)

@Serializable
private data class ReactionsChangedPayload(
    val chatId: JsonElement? = null,
    val messageId: JsonElement? = null,
    val reactionInfo: ReactionInfoPayload? = null,
)

@Serializable
private data class ChatReferencePayload(
    val id: JsonElement? = null,
)

private fun JsonElement?.asLong(): Long? = when (this) {
    is JsonPrimitive -> longOrNull ?: contentOrNull?.toLongOrNull()
    else -> null
}

private fun JsonElement?.asInt(): Int? = when (this) {
    is JsonPrimitive -> intOrNull ?: contentOrNull?.toIntOrNull()
    else -> null
}

private fun JsonElement.asText(): String? = when (this) {
    is JsonPrimitive -> contentOrNull
    else -> null
}
