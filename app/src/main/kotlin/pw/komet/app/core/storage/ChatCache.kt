package pw.komet.app.core.storage

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import org.json.JSONArray
import pw.komet.app.backend.protocol.ChatConfigPayload
import pw.komet.app.backend.protocol.ChatFolderPayload
import pw.komet.app.backend.protocol.ChatPayload
import pw.komet.app.backend.protocol.ContentMessagePayload
import pw.komet.app.backend.protocol.ProtocolJson
import java.io.File

/**
 * The pre-Room file cache, now read-only: it exists so `JsonCacheMigration` can import
 * what an older install left behind before the files are dropped.
 */
class ChatCache(private val root: File) {
    constructor(context: Context) :
        this(File(context.applicationContext.filesDir, "chatcache"))

    fun loadChats(accountId: Long): CachedChatsSnapshot? {
        val content = read(accountFile(accountId, "chats.json")) ?: return null
        return runCatching {
            ProtocolJson.decodeFromString(CachedChatsSnapshot.serializer(), content)
        }.getOrNull()
    }

    fun loadContacts(accountId: Long): List<CachedContactRef>? {
        val payload = readArray(accountFile(accountId, "contacts.json")) ?: return null
        return buildList {
            for (index in 0 until payload.length()) {
                val contact = payload.optJSONObject(index) ?: continue
                val id = contact.optLong("id", 0L)
                val name = contact.optString("name")
                if (id == 0L || name.isEmpty()) continue
                add(
                    CachedContactRef(
                        id = id,
                        name = name,
                        verified = contact.optBoolean("verified", false),
                        avatarUrl = contact.optString("avatarUrl").ifEmpty { null },
                        saved = contact.optBoolean("saved", false),
                    ),
                )
            }
        }
    }

    fun loadMessages(accountId: Long, chatId: Long): List<ContentMessagePayload>? {
        val content = read(messagesFile(accountId, chatId)) ?: return null
        return runCatching {
            ProtocolJson.decodeFromString(ListSerializer(ContentMessagePayload.serializer()), content)
        }.getOrNull()
    }

    fun clearAccount(accountId: Long) {
        File(root, accountId.toString()).deleteRecursively()
    }

    fun clearAll() {
        root.deleteRecursively()
    }

    private fun accountFile(accountId: Long, name: String): File =
        File(File(root, accountId.toString()), name)

    private fun messagesFile(accountId: Long, chatId: Long): File =
        File(File(File(root, accountId.toString()), "messages"), "$chatId.json")

    private fun readArray(file: File): JSONArray? {
        if (!file.exists()) return null
        return runCatching { JSONArray(file.readText()) }.getOrNull()
    }

    private fun read(file: File): String? {
        if (!file.exists()) return null
        return runCatching { file.readText() }.getOrNull()
    }
}

@Serializable
data class CachedChatsSnapshot(
    val chats: List<ChatPayload>,
    val config: Map<String, ChatConfigPayload> = emptyMap(),
    val folders: List<ChatFolderPayload> = emptyList(),
    val foldersOrder: List<String> = emptyList(),
)

data class CachedContactRef(
    val id: Long,
    val name: String,
    val verified: Boolean,
    val avatarUrl: String?,
    val saved: Boolean,
)
