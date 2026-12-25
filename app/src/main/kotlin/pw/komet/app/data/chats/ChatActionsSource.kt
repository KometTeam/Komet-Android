package pw.komet.app.data.chats

import kolibri.sdk.Ksdk
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import pw.komet.app.backend.ApiError
import pw.komet.app.backend.ApiException
import pw.komet.app.backend.protocol.ChatFolderPayload
import pw.komet.app.backend.sdk.SdkCalls

/** The chat a whole-chat action names: its id, kind (`DIALOG`, `CHAT`, `CHANNEL`), whether it is one's own, its last event. */
data class ChatTarget(val chatId: Long, val type: String?, val owned: Boolean, val lastEventTime: Long)

/** Whole-chat actions on the server; failures are thrown. */
interface ChatActionsSource {
    suspend fun setMuted(chatId: Long, muted: Boolean)

    /** [allChats] is the all-chats folder as stored; the answer is that folder after the change. */
    suspend fun setPinned(allChats: ChatFolderPayload, chatIds: Collection<Long>, pinned: Boolean): ChatFolderPayload

    suspend fun clear(chat: ChatTarget, forAll: Boolean)

    suspend fun delete(chat: ChatTarget, forAll: Boolean)

    suspend fun leave(chat: ChatTarget)
}

/**
 * The same through the SDK, which names each kind of chat apart: a pin per chat (the answer is
 * the whole pinned list), delete and leave by the chat's type. Deleting a group or channel one
 * does not own, and Saved messages, it refuses before sending (see `KOLIBRI_SDK_GAPS.md`).
 */
class SdkChatActions(private val sdk: SdkCalls) : ChatActionsSource {
    override suspend fun setMuted(chatId: Long, muted: Boolean) {
        sdk.run { chatsSetNotificationMute(chatId, if (muted) Ksdk.MUTE_FOREVER else Ksdk.MUTE_OFF, 0L) }
    }

    override suspend fun setPinned(allChats: ChatFolderPayload, chatIds: Collection<Long>, pinned: Boolean): ChatFolderPayload {
        var pinnedIds = allChats.favoriteIds().orEmpty()
        for (chatId in chatIds.distinct()) {
            if ((chatId in pinnedIds) == pinned) continue
            pinnedIds = sdk.run { chatsSetPinned(chatId, if (pinned) 1 else 0) }.pinnedChatIds.mapNotNull(String::toLongOrNull)
        }
        return allChats.copy(favorites = pinnedIds.map(::JsonPrimitive))
    }

    override suspend fun clear(chat: ChatTarget, forAll: Boolean) {
        sdk.run { chatsClearHistory(chat.chatId, scope(forAll)) }
    }

    override suspend fun delete(chat: ChatTarget, forAll: Boolean) {
        when (chat.type) {
            DIALOG -> sdk.run { chatsDeleteDialog(chat.chatId, scope(forAll)) }
            GROUP -> if (chat.owned) sdk.run { chatsDeleteGroup(chat.chatId, Ksdk.GROUP_DELETE_FOR_EVERYONE) } else unsupported()
            CHANNEL -> if (chat.owned) sdk.run { chatsDeleteChannel(chat.chatId) } else unsupported()
            else -> unsupported()
        }
    }

    override suspend fun leave(chat: ChatTarget) {
        when (chat.type) {
            GROUP -> sdk.run { chatsLeaveGroup(chat.chatId) }
            CHANNEL -> sdk.run { chatsLeaveChannel(chat.chatId) }
            else -> unsupported()
        }
    }

    private fun scope(forAll: Boolean) = if (forAll) Ksdk.DELETE_FOR_EVERYONE else Ksdk.DELETE_FOR_ME

    private fun unsupported(): Nothing = throw ApiException(ApiError.Rejected("unsupported_capability"))

    private companion object {
        const val DIALOG = "DIALOG"
        const val GROUP = "CHAT"
        const val CHANNEL = "CHANNEL"
    }
}
