package pw.komet.app.data.chats

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import pw.komet.app.backend.ApiError
import pw.komet.app.backend.asApiError
import pw.komet.app.backend.protocol.ChatFolderPayload
import pw.komet.app.backend.protocol.intValue
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException

/** The server's folder filter codes, the original's `FolderFilter`; it sends and takes the numbers. */
object FolderFilter {
    const val UNREAD = 0
    const val CHANNEL = 2
    const val CHAT = 3
    const val CONTACT = 8
    const val NOT_CONTACT = 9
    const val BOT = 10
    const val NOT_MUTED = 11

    /** The types the editor offers, in the original's order. */
    val types = listOf(CONTACT, NOT_CONTACT, CHAT, CHANNEL, BOT)

    /** What the editor can change; any other filter a folder carries is kept as it is. */
    val editable = types.toSet() + setOf(UNREAD, NOT_MUTED)
}

/** A folder as the editor holds it. [id] is null for one not created yet. */
data class FolderDraft(
    val id: String?,
    val title: String,
    val types: Set<Int>,
    val chatIds: Set<Long>,
    val onlyUnread: Boolean,
    val onlyNotMuted: Boolean,
    val canEditTitle: Boolean = true,
    val canEditFilters: Boolean = true,
    val canDelete: Boolean = true,
    internal val keptFilters: List<JsonElement> = emptyList(),
    internal val options: List<JsonElement> = emptyList(),
) {
    val canSave: Boolean get() = title.isNotBlank() && (types.isNotEmpty() || chatIds.isNotEmpty())

    companion object {
        const val TITLE_LIMIT = 20

        fun empty() = FolderDraft(null, "", emptySet(), emptySet(), onlyUnread = false, onlyNotMuted = false)
    }
}

/**
 * The original's `FoldersModule` writes: FOLDERS_UPDATE (274) creates a folder under a fresh
 * uuid or rewrites one whole, FOLDERS_REORDER (275) takes the full order, FOLDERS_DELETE (276)
 * the ids. Each answer is applied to the folders `ChatRepository` keeps, so the tabs follow
 * at once; NOTIF_FOLDERS (277) carries the same changes from other devices.
 */
class FoldersRepository(private val chats: ChatRepository, private val source: FolderSource) {
    fun editable(): List<ChatFolderPayload> {
        val order = chats.folderOrder().withIndex().associate { it.value to it.index }
        return chats.folderPayloads()
            .filterNot { it.resolvedId == ALL_CHATS_FOLDER_ID || it.resolvedId == ARCHIVE_FOLDER_ID }
            .sortedBy { order[it.resolvedId] ?: Int.MAX_VALUE }
    }

    fun draftOf(folder: ChatFolderPayload): FolderDraft {
        val filters = folder.filters.mapNotNull { it.intValue() }.toSet()
        val options = folder.options.mapNotNull(::optionCode).toSet()
        return FolderDraft(
            id = folder.resolvedId,
            title = folder.title.orEmpty(),
            types = filters.filterTo(LinkedHashSet()) { it in FolderFilter.types },
            chatIds = folder.includedChatIds(),
            onlyUnread = FolderFilter.UNREAD in filters,
            onlyNotMuted = FolderFilter.NOT_MUTED in filters,
            canEditTitle = OPTION_NO_TITLE_EDIT !in options,
            canEditFilters = OPTION_NO_FILTERS_EDIT !in options,
            canDelete = OPTION_NO_DELETE !in options,
            keptFilters = folder.filters.filter { it.intValue()?.let { code -> code in FolderFilter.editable } != true },
            options = folder.options,
        )
    }

    /** Null on success, else why not. */
    suspend fun save(draft: FolderDraft): ApiError? {
        val existing = draft.id?.let { id -> chats.folderPayloads().firstOrNull { it.resolvedId == id } }
        val filters = draft.types.map { JsonPrimitive(it) } +
            listOfNotNull(
                JsonPrimitive(FolderFilter.UNREAD).takeIf { draft.onlyUnread },
                JsonPrimitive(FolderFilter.NOT_MUTED).takeIf { draft.onlyNotMuted },
            ) + draft.keptFilters
        val write = FolderWrite(
            id = draft.id ?: UUID.randomUUID().toString(),
            title = draft.title.trim(),
            include = draft.chatIds.toList(),
            filters = filters,
            existing = existing,
        )
        return call {
            val folder = source.save(write)
            chats.replaceFolder(folder)
            if (draft.id == null && folder.resolvedId !in chats.folderOrder()) {
                chats.setFolderOrder(chats.folderOrder() + folder.resolvedId)
            }
        }
    }

    suspend fun delete(id: String): ApiError? = call {
        source.delete(id)
        chats.removeFolders(listOf(id))
    }

    /** [ids] is the new order of the folders the user sees; the all-chats folder keeps its place. */
    suspend fun reorder(ids: List<String>): ApiError? {
        val stored = chats.folderOrder().ifEmpty { listOf(ALL_CHATS_FOLDER_ID) }
        val order = splice(stored, ids)
        return call {
            source.reorder(order)
            chats.setFolderOrder(order)
        }
    }

    private suspend fun call(block: suspend () -> Unit): ApiError? = try {
        block()
        null
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        e.asApiError()
    }

    internal companion object {
        private const val OPTION_NO_DELETE = 1
        private const val OPTION_NO_TITLE_EDIT = 2
        private const val OPTION_NO_FILTERS_EDIT = 3
        private val optionNames = mapOf("NO_DELETE" to OPTION_NO_DELETE, "NO_TITLE_EDIT" to OPTION_NO_TITLE_EDIT, "NO_FILTERS_EDIT" to OPTION_NO_FILTERS_EDIT)

        private fun optionCode(value: JsonElement): Int? =
            value.intValue() ?: (value as? JsonPrimitive)?.content?.let(optionNames::get)

        /**
         * The original's `spliceOrder`: the moved folders take the places they held among the
         * stored ids, in their new order, and ones the store did not know go last.
         */
        fun splice(stored: List<String>, moved: List<String>): List<String> {
            val movedIds = moved.toSet()
            var next = 0
            val seen = HashSet<String>()
            val result = stored.mapNotNull { id ->
                if (!seen.add(id)) null else if (id in movedIds) moved[next++] else id
            }
            return result + moved.drop(next)
        }
    }
}
