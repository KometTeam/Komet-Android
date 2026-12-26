package pw.komet.app.data.storage

import android.content.Context
import coil.imageLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import pw.komet.app.core.coroutines.AppScope
import pw.komet.app.data.media.MediaCipher
import pw.komet.app.data.media.VideoStreamCache
import pw.komet.app.data.media.LottieFrameCache
import pw.komet.app.data.downloads.DownloadHistory
import pw.komet.app.data.downloads.FileDownloads
import java.io.File

/**
 * What the app keeps on the device, as the original's `StorageCategory`: the caches, which can
 * be cleared, and the chat history, which cannot. The original's "deleted media" has no
 * counterpart here — nothing is kept of media the server has dropped.
 */
enum class StorageCategory {
    PHOTOS, VIDEOS, FILES, VOICE, STICKERS, DATABASE;

    val clearable: Boolean get() = this != DATABASE
}

data class StorageReport(val bytes: Map<StorageCategory, Long>) {
    fun of(category: StorageCategory): Long = bytes[category] ?: 0L

    val total: Long get() = bytes.values.sum()

    val cache: Long get() = bytes.filterKeys { it.clearable }.values.sum()
}

/**
 * The original's `CacheJanitor`: measures the caches, clears the categories asked for, and keeps
 * everything that can be evicted under [StorageLimit] by removing what was used longest ago.
 * One pass runs at a time. A pass is due a little after the app starts, whenever it leaves the
 * screen, and the moment the limit is lowered.
 *
 * Pictures go through Coil's disk cache (cleared through Coil itself; trimmed by removing an
 * entry's files, which Coil notices and forgets on its next read), videos through media3's
 * cache by its own keys; round notes, voices and Lottie files are plain files.
 */
object StorageJanitor {
    private val mutex = Mutex()
    private var scheduled: Job? = null
    private const val SETTLE_MILLIS = 20_000L
    private const val OPENED_COPY_LIFE_MILLIS = 60 * 60_000L

    private class Area(val category: StorageCategory, val directory: (Context) -> File)

    private val fileAreas = listOf(
        Area(StorageCategory.VIDEOS) { File(it.cacheDir, NOTES) },
        Area(StorageCategory.FILES) { File(it.filesDir, FileDownloads.DIRECTORY) },
        Area(StorageCategory.FILES) { File(it.cacheDir, FileDownloads.OPEN_DIRECTORY) },
        Area(StorageCategory.VOICE) { File(it.cacheDir, VOICE) },
        Area(StorageCategory.STICKERS) { File(it.cacheDir, LOTTIE) },
        Area(StorageCategory.STICKERS) { File(it.cacheDir, LottieFrameCache.DIRECTORY) },
    )

    fun schedule(context: Context) {
        val app = context.applicationContext
        if (scheduled?.isActive == true) return
        scheduled = AppScope.launch {
            delay(SETTLE_MILLIS)
            runCatching { trim(app) }
        }
    }

    suspend fun scan(context: Context): StorageReport = mutex.withLock { io { report(context) } }

    /** Clears [categories] and answers with what was freed and the report after. */
    suspend fun clear(context: Context, categories: Set<StorageCategory>): Pair<Long, StorageReport> =
        mutex.withLock {
            io {
                val before = report(context)
                if (StorageCategory.PHOTOS in categories) {
                    context.imageLoader.memoryCache?.clear()
                    context.imageLoader.diskCache?.clear()
                }
                entries(context)
                    .filter { it.item.category in categories && it.item.category != StorageCategory.PHOTOS }
                    .forEach { runCatching(it.remove) }
                val after = report(context)
                if (StorageCategory.FILES in categories) downloadsChanged(context)
                (before.cache - after.cache).coerceAtLeast(0L) to after
            }
        }

    suspend fun trim(context: Context): StorageReport = mutex.withLock {
        io {
            FileDownloads.sweepOpened(context, System.currentTimeMillis() - OPENED_COPY_LIFE_MILLIS)
            val budget = StorageLimit.get(context)
            val entries = entries(context)
            val doomed = CachePlan.trim(entries.map { it.item }, budget, System.currentTimeMillis())
            val removed = entries.filter { it.item.id in doomed }
            removed.forEach { runCatching(it.remove) }
            if (removed.any { it.item.category == StorageCategory.FILES }) downloadsChanged(context)
            report(context)
        }
    }

    private suspend fun downloadsChanged(context: Context) {
        withContext(Dispatchers.Main) { DownloadHistory.refresh(context) }
    }

    private suspend fun <T> io(block: suspend () -> T): T = withContext(Dispatchers.IO) { block() }

    private fun report(context: Context): StorageReport {
        val bytes = mutableMapOf(
            StorageCategory.PHOTOS to File(context.cacheDir, IMAGES).listFiles().orEmpty()
                .filter { it.isFile && !it.name.startsWith(JOURNAL) }
                .sumOf { it.length() },
            StorageCategory.VIDEOS to sizeOf(File(context.cacheDir, MediaCipher.VIDEO_DIRECTORY)),
            StorageCategory.DATABASE to database(context),
        )
        fileAreas.forEach { area -> bytes[area.category] = (bytes[area.category] ?: 0L) + sizeOf(area.directory(context)) }
        return StorageReport(bytes)
    }

    private fun database(context: Context): Long {
        val directory = context.getDatabasePath(DATABASE).parentFile ?: return 0L
        return directory.listFiles().orEmpty().filter { it.name.startsWith(DATABASE) }.sumOf { it.length() }
    }

    private fun sizeOf(directory: File): Long = directory.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    private class Removable(val item: CacheItem, val remove: () -> Unit)

    private fun entries(context: Context): List<Removable> = buildList {
        File(context.cacheDir, IMAGES).listFiles().orEmpty()
            .filter { it.isFile && !it.name.startsWith(JOURNAL) }
            .groupBy { it.name.substringBefore('.') }
            .forEach { (name, files) ->
                add(
                    Removable(
                        CacheItem("$IMAGES/$name", StorageCategory.PHOTOS, files.sumOf { it.length() }, files.maxOf { it.lastModified() }),
                    ) { files.forEach(File::delete) },
                )
            }
        runCatching { VideoStreamCache.resources(context) }.getOrDefault(emptyList()).forEach { resource ->
            add(
                Removable(CacheItem("video:${resource.key}", StorageCategory.VIDEOS, resource.bytes, resource.lastUsed)) {
                    VideoStreamCache.remove(context, resource.key)
                },
            )
        }
        fileAreas.forEach { area ->
            area.directory(context).walkTopDown()
                .filter { it.isFile && !it.name.endsWith(PART) }
                .forEach { file ->
                    add(Removable(CacheItem(file.path, area.category, file.length(), file.lastModified())) { file.delete() })
                }
        }
    }

    private const val IMAGES = "images"
    private const val NOTES = "notes"
    private const val VOICE = "voice"
    private const val LOTTIE = "lottie_network_cache"
    private const val DATABASE = "komet.db"
    private const val JOURNAL = "journal"
    private const val PART = ".part"
}
