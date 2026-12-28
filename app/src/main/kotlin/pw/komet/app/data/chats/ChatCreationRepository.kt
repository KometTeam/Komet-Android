package pw.komet.app.data.chats

import java.io.File
import kotlin.coroutines.cancellation.CancellationException

/**
 * New groups and channels, the original's `_createChat`. There is no "create chat" request:
 * a chat is born from a MSG_SEND (64) with no chat id and a CONTROL attach `event: "new"`,
 * and the answer carries the new chat. Its picture goes up afterwards — PHOTO_UPLOAD, the
 * CDN, then CHAT_UPDATE (55) with the token — so a failed photo never costs the chat.
 */
class ChatCreationRepository(
    private val chats: ChatRepository,
    private val source: ChatCreationSource,
) {
    enum class Kind(val wire: String) { Group("CHAT"), Channel("CHANNEL") }

    sealed interface PhotoResult {
        data object Done : PhotoResult
        data object Failed : PhotoResult
    }

    /** The new chat's id, or null when the server refused. */
    suspend fun create(kind: Kind, title: String, memberIds: List<Long>): Long? {
        val chat = try {
            source.create(kind, title.trim(), memberIds, System.currentTimeMillis())
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return null
        }
        val id = chat.resolvedIdOrNull?.takeIf { it != 0L } ?: return null
        chats.storeNewChat(chat, kind)
        return id
    }

    suspend fun setPhoto(chatId: Long, picture: File): PhotoResult = try {
        source.setPhoto(chatId, picture)?.let { chats.storeCreated(it) }
        PhotoResult.Done
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        PhotoResult.Failed
    } finally {
        picture.delete()
    }
}
