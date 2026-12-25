package pw.komet.app.data.downloads

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** What a downloaded file is, by its extension — the original's `downloadKindForName`. */
enum class DownloadKind {
    PHOTO, VIDEO, GIF, AUDIO, FILE;

    companion object {
        fun of(name: String): DownloadKind = when (name.substringAfterLast('.', "").lowercase()) {
            "gif" -> GIF
            "mp4", "mkv", "mov", "webm", "avi", "m4v" -> VIDEO
            "mp3", "ogg", "opus", "wav", "m4a", "flac" -> AUDIO
            "jpg", "jpeg", "png", "webp", "heic", "bmp" -> PHOTO
            else -> FILE
        }
    }
}

@Immutable
@Serializable
data class DownloadRecord(
    val accountId: Long,
    val fileId: Long,
    val name: String,
    val sourceName: String,
    val size: Long,
    val downloadedAt: Long,
    val chatId: Long,
    val messageId: String,
    val messageTime: Long,
) {
    val kind: DownloadKind get() = DownloadKind.of(name)
}

/**
 * The original's `DownloadHistory`: the last [MAX_ENTRIES] files downloaded, newest first, a
 * file downloaded again moving back to the top. Device-wide prefs `recent_downloads`, read
 * synchronously at start; the screen shows the active account's records only. A record whose
 * file is gone — cleared in Storage — is dropped by [refresh].
 */
object DownloadHistory {
    const val MAX_ENTRIES = 200
    private const val PREFS = "recent_downloads"
    private const val KEY = "records"

    private val json = Json { ignoreUnknownKeys = true }
    private var prefs: SharedPreferences? = null

    var records by mutableStateOf<List<DownloadRecord>>(emptyList())
        private set

    fun install(context: Context) {
        val stored = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = stored
        records = decode(stored.getString(KEY, null))
    }

    internal fun record(context: Context, request: FileDownloadRequest, size: Long) {
        val entry = DownloadRecord(
            accountId = request.accountId,
            fileId = request.fileId,
            name = request.name,
            sourceName = request.sourceName,
            size = size.takeIf { it > 0 } ?: request.size,
            downloadedAt = System.currentTimeMillis(),
            chatId = request.chatId,
            messageId = request.messageId,
            messageTime = request.messageTime,
        )
        save(add(records, entry))
    }

    fun clear(accountId: Long) = save(records.filter { it.accountId != accountId })

    fun remove(fileId: Long) = save(records.filter { it.fileId != fileId })

    suspend fun refresh(context: Context) {
        val seen = records
        val gone = withContext(Dispatchers.IO) {
            seen.filterNot { FileDownloads.isDownloaded(context, it.fileId) }.mapTo(HashSet()) { it.fileId }
        }
        if (gone.isEmpty()) return
        save(records.filter { it.fileId !in gone })
        FileDownloads.changed()
    }

    private fun save(next: List<DownloadRecord>) {
        records = next
        prefs?.edit()?.putString(KEY, encode(next))?.apply()
    }

    internal fun add(current: List<DownloadRecord>, entry: DownloadRecord): List<DownloadRecord> =
        (listOf(entry) + current.filter { it.fileId != entry.fileId }).take(MAX_ENTRIES)

    internal fun encode(values: List<DownloadRecord>): String = json.encodeToString(ListSerializer(DownloadRecord.serializer()), values)

    internal fun decode(raw: String?): List<DownloadRecord> =
        if (raw.isNullOrEmpty()) {
            emptyList()
        } else {
            runCatching { json.decodeFromString(ListSerializer(DownloadRecord.serializer()), raw) }.getOrDefault(emptyList())
        }
}
