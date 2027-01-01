package pw.komet.app.data.chats

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import pw.komet.app.backend.ApiError
import pw.komet.app.backend.ApiException
import pw.komet.app.backend.asApiError
import pw.komet.app.core.database.KometDatabase
import pw.komet.app.core.database.SyncKeys
import pw.komet.app.core.database.put

/**
 * What can be done to a chat as a whole — the original's `ChatsModule` actions: mute, pin,
 * archive, read, clear, delete, leave. Each writes the server first and the local row after,
 * as the original does, except the archive, shown at once and settled by the server's answer.
 */
class ChatActionsRepository(
    private val accountId: Long,
    private val database: KometDatabase,
    private val chats: ChatRepository,
    private val source: ChatActionsSource,
) {
    private val dao = database.chats()
    private val archiveMove = Mutex()

    /** One chat per request, as the original sends it; the number that failed. */
    suspend fun setMuted(chatIds: Collection<Long>, muted: Boolean, duration: MuteDuration = MuteDuration.Forever): Int {
        val request = duration.request(muted)
        var failed = 0
        for (chatId in chatIds) {
            val ok = attempt("mute $chatId") {
                chats.setDontDisturb(listOf(chatId), source.setMuted(chatId, request))
            }
            if (!ok) failed++
        }
        return failed
    }

    suspend fun nonContactBarHidden(chatId: Long): Boolean =
        database.syncState().value(accountId, SyncKeys.nonContactBarHidden(chatId)) != null

    suspend fun hideNonContactBar(chatId: Long) {
        database.syncState().put(accountId, SyncKeys.nonContactBarHidden(chatId), "1")
        attempt("hide non-contact bar $chatId") { source.hideNonContactBar(chatId) }
    }

    suspend fun stopBot(chatId: Long, deleteChat: Boolean): Boolean {
        val bot = chats.storedBot(chatId) ?: return false
        if (!bot.canStop || (deleteChat && !bot.canStopAndDelete)) return false
        val stopped = attempt("stop bot") {
            source.stopBot(bot.id)
            chats.setBotSuspended(chatId, true)
        }
        return stopped && (!deleteChat || delete(chatId, forAll = false))
    }

    suspend fun markUnread(chatIds: Collection<Long>): Int {
        var failed = 0
        for (chatId in chatIds) {
            val ok = attempt("mark unread $chatId") {
                chats.markChatUnreadLocal(chatId, source.markUnread(chatId))
            }
            if (!ok) failed++
        }
        return failed
    }

    /**
     * Pinning is the all-chats folder's `favorites`; a pin goes to the end of it. Null on
     * success, else the server's reason.
     */
    suspend fun setPinned(chatIds: Collection<Long>, pinned: Boolean): ApiException? {
        val folder = chats.folderPayloads().firstOrNull { it.resolvedId == ALL_CHATS_FOLDER_ID }
            ?: return ApiException(pw.komet.app.backend.ApiError.MalformedResponse)
        return try {
            chats.replaceFolder(source.setPinned(folder, chatIds, pinned))
            null
        } catch (error: ApiException) {
            error
        }
    }

    /**
     * The server's archive folder (the SDK creates it on first use); the chats move at once and
     * go back if the server refuses. Null on success.
     */
    suspend fun setArchived(chatIds: Collection<Long>, archived: Boolean): ApiError? {
        val ids = chatIds.distinct()
        if (ids.isEmpty()) return null
        moveArchiveToServer()?.let { return it }
        chats.expectArchive(ids, archived)
        return try {
            source.setArchived(ids, archived)?.let { apply(it) }
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "archive $ids failed", e)
            e.asApiError()
        } finally {
            withContext(NonCancellable) { chats.settleArchive(ids) }
        }
    }

    /**
     * Once per account: the chats this device archived when the archive was its own go into the
     * server's, and from then on the server's is the archive. Tried again at every LOGIN until
     * it succeeds; null once done.
     */
    suspend fun moveArchiveToServer(): ApiError? = archiveMove.withLock {
        if (chats.archiveOnServer) return null
        val local = chats.localArchivedIds()
        if (local.isNotEmpty()) {
            try {
                source.setArchived(local, true)?.let { apply(it) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "moving the archive failed", e)
                return e.asApiError()
            }
        }
        chats.archiveMovedToServer()
        null
    }

    private suspend fun apply(change: ArchiveChange) {
        chats.replaceFolder(change.folder)
        change.order?.takeIf { it.isNotEmpty() }?.let { chats.setFolderOrder(it) }
    }

    /**
     * CHAT_MARK (50) up to the newest message of every chat given; answers how many the server
     * did not take. A chat is marked here only once the server has it: marked first, a chat read
     * with no connection lost its badge on this device alone and got it back at the next login.
     */
    suspend fun markRead(chatIds: Collection<Long>): Int {
        var failed = 0
        for (chatId in chatIds) {
            val last = chats.lastMessageOf(chatId) ?: continue
            val messageId = last.resolvedId?.toLongOrNull() ?: continue
            val sent = try {
                chats.sendReadMark(chatId, messageId, last.resolvedTime)
                true
            } catch (error: Exception) {
                if (error is kotlinx.coroutines.CancellationException) throw error
                false
            }
            if (sent) chats.markChatReadLocal(chatId, last.resolvedTime) else failed++
        }
        return failed
    }

    /** The stored history goes with it. */
    suspend fun clearHistory(chatId: Long, forAll: Boolean): Boolean {
        val ok = attempt("clear $chatId") { source.clear(target(chatId), forAll) }
        if (ok) {
            HistoryGapStore(accountId, database).clear(chatId)
            chats.clearLastMessage(chatId)
        }
        return ok
    }

    /** Saved messages are never deleted: the server keeps them, and no screen offers it. */
    suspend fun delete(chatId: Long, forAll: Boolean): Boolean {
        if (chatId == 0L) return false
        val ok = attempt("delete $chatId") { source.delete(target(chatId, deleting = true), forAll) }
        if (ok) forget(chatId)
        return ok
    }

    suspend fun leave(chatId: Long): Boolean {
        val ok = attempt("leave $chatId") { source.leave(target(chatId)) }
        if (ok) forget(chatId)
        return ok
    }

    private suspend fun target(chatId: Long, deleting: Boolean = false): ChatTarget {
        val chat = dao.chat(accountId, chatId)?.let(ChatEntityMapper::toPayload)
        val incomplete = chat?.type.isNullOrBlank() || (chat.type != "DIALOG" && chat.resolvedOwner <= 0L)
        val info = if (deleting && incomplete) chats.chatInfo(chatId) else null
        val type = when (val kind = info?.type?.takeIf { it.isNotBlank() } ?: chat?.type) {
            "GROUP_CHAT" -> "CHAT"
            else -> kind
        }
        val owner = info?.resolvedOwner?.takeIf { it > 0L } ?: chat?.resolvedOwner
        val owned = accountId > 0L && owner == accountId
        if (deleting && type != "DIALOG" && (!owned || (type != "CHAT" && type != "CHANNEL"))) {
            throw ApiException(ApiError.Rejected("unsupported_capability"))
        }
        return ChatTarget(chatId, type, owned, chat?.resolvedLastEventTime ?: 0L)
    }

    private suspend fun attempt(what: String, action: suspend () -> Unit): Boolean = try {
        action()
        true
    } catch (e: kotlin.coroutines.cancellation.CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "$what failed", e)
        false
    }

    private suspend fun forget(chatId: Long) {
        HistoryGapStore(accountId, database).clear(chatId)
        database.drafts().delete(accountId, chatId)
        dao.delete(accountId, chatId)
    }

    companion object {
        private const val TAG = "ChatActions"
    }
}
