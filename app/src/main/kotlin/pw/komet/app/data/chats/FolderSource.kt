package pw.komet.app.data.chats

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import pw.komet.app.backend.ApiError
import pw.komet.app.backend.ApiException
import pw.komet.app.backend.protocol.ChatFolderPayload
import pw.komet.app.backend.protocol.FolderUpdateResponse
import pw.komet.app.backend.protocol.ProtocolJson
import pw.komet.app.backend.protocol.intValue
import pw.komet.app.backend.sdk.SdkCalls
import pw.komet.app.backend.sdk.SdkWire
import kolibri.sdk.ChatFolder as SdkFolder

/** A folder as written: [existing] is the stored one when it is a change, null when it is new. */
data class FolderWrite(
    val id: String,
    val title: String,
    val include: List<Long>,
    val filters: List<JsonElement>,
    val existing: ChatFolderPayload?,
)

/** Folder writes on the server; failures are thrown. */
interface FolderSource {
    /** The folder as the server holds it after the write. */
    suspend fun save(folder: FolderWrite): ChatFolderPayload

    suspend fun delete(id: String)

    suspend fun reorder(order: List<String>)
}

/**
 * The same through the SDK: a new folder is created, a stored one changed in its title, chats
 * and filters only — the SDK keeps its favourites and the server's options. Filters it takes as
 * numbers; a folder holding a filter of another shape is refused before sending.
 */
class SdkFolders(private val sdk: SdkCalls) : FolderSource {
    override suspend fun save(folder: FolderWrite): ChatFolderPayload {
        val filters = folder.filters.map { it.intValue() ?: throw ApiException(ApiError.Rejected("unsupported_filter")) }
        val input = buildJsonObject {
            put("id", folder.id)
            put("title", folder.title)
            put("include", JsonArray(folder.include.map { JsonPrimitive(it.toString()) }))
            put("filters", JsonArray(filters.map(::JsonPrimitive)))
        }.toString()
        val receipt = if (folder.existing == null) sdk.run { chatsCreateFolder(input) } else sdk.run { chatsEditFolder(input) }
        return payload(receipt.rawMsgpackHex, receipt.folder)
    }

    override suspend fun delete(id: String) {
        sdk.run { chatsDeleteFolder(id) }
    }

    override suspend fun reorder(order: List<String>) {
        val input = JsonArray(order.map(::JsonPrimitive)).toString()
        sdk.run { chatsReorderFolders(input) }
    }

    companion object {
        /** The server's own folder when the answer carries it, else the typed one in its shape. */
        fun payload(raw: String?, folder: SdkFolder): ChatFolderPayload {
            raw?.let { hex ->
                runCatching { SdkWire.decode(hex, FolderUpdateResponse.serializer()).folder }.getOrNull()?.let { return it }
            }
            val wire = buildJsonObject {
                put("id", folder.id)
                folder.title?.let { put("title", it) }
                put("include", JsonArray(folder.include.orEmpty().mapNotNull(String::toLongOrNull).map(::JsonPrimitive)))
                folder.exclude?.let { ids -> put("exclude", JsonArray(ids.mapNotNull(String::toLongOrNull).map(::JsonPrimitive))) }
                folder.favorites?.let { ids -> put("favorites", JsonArray(ids.mapNotNull(String::toLongOrNull).map(::JsonPrimitive))) }
                put("filters", JsonArray(folder.filters.orEmpty().map(::JsonPrimitive)))
                put("options", JsonArray(folder.options.orEmpty().map(::JsonPrimitive)))
            }
            return ProtocolJson.decodeFromJsonElement(ChatFolderPayload.serializer(), wire)
        }
    }
}
