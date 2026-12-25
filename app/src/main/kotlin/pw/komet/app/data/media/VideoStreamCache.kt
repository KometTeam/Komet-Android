package pw.komet.app.data.media

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.AesCipherDataSink
import androidx.media3.datasource.AesCipherDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.FileDataSource
import androidx.media3.datasource.cache.CacheDataSink
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.coroutineContext

/**
 * What the videos played in the app have already downloaded, kept on disk: a part watched and
 * swiped away is not fetched again, and a video started and left is resumed from the bytes it
 * already has. Least recently played videos go first once [MAX_BYTES] is reached.
 *
 * The server signs a new address for the same video on every request, so an address is no
 * key: [item] keys an MP4 on the video's id and quality. A stream playlist keeps the player's
 * own keys — its segments are addressed separately, and one key would collapse them.
 *
 * What is written to disk is encrypted with [MediaCipher]'s key in media3's own counter-mode
 * form, so the player still reads from any offset. The sink encrypts into a buffer of its own:
 * the bytes it is handed are the very ones the player reads next.
 */
@OptIn(UnstableApi::class)
object VideoStreamCache {
    private const val MAX_BYTES = 256L * 1024 * 1024
    private const val BUFFER_SIZE = 64 * 1024

    @Volatile
    private var cache: SimpleCache? = null

    private fun cache(context: Context): SimpleCache =
        cache ?: synchronized(this) {
            cache ?: SimpleCache(
                File(context.applicationContext.cacheDir, MediaCipher.VIDEO_DIRECTORY).also { MediaCipher.key(context) },
                LeastRecentlyUsedCacheEvictor(MAX_BYTES),
                StandaloneDatabaseProvider(context.applicationContext),
            ).also { cache = it }
        }

    /** Every cached video or stream segment, with its bytes and when it was last read. */
    internal fun resources(context: Context): List<CachedResource> {
        val cache = cache(context)
        return cache.keys.mapNotNull { key ->
            val spans = cache.getCachedSpans(key)
            if (spans.isEmpty()) return@mapNotNull null
            CachedResource(key, spans.sumOf { it.length }, spans.maxOf { it.lastTouchTimestamp })
        }
    }

    internal fun remove(context: Context, key: String) {
        cache(context).removeResource(key)
    }

    /** A source factory for an ExoPlayer that reads through the cache and fills it. */
    fun mediaSourceFactory(context: Context): MediaSource.Factory {
        val cacheSource by lazy { reading(context.applicationContext) }
        return DefaultMediaSourceFactory(DataSource.Factory { cacheSource.createDataSource() })
    }

    /** An address that changes while what it serves does not, kept under [key]. */
    fun keyedItem(url: String, key: String): MediaItem =
        MediaItem.Builder().setUri(url).setCustomCacheKey(key).build()

    fun item(url: String, videoId: String?, quality: String?): MediaItem {
        val builder = MediaItem.Builder().setUri(url)
        key(videoId, quality)?.let(builder::setCustomCacheKey)
        return builder.build()
    }

    /**
     * Writes the whole video to [target], reading what is cached from disk and fetching only
     * the rest — which also completes the cached copy. A stream playlist cannot be saved as a
     * file, so only an MP4 [quality] is accepted.
     */
    suspend fun export(
        context: Context,
        url: String,
        videoId: String?,
        quality: String?,
        target: File,
    ): Boolean = withContext(Dispatchers.IO) {
        if (quality == VideoSources.AUTO) return@withContext false
        val source = reading(context).createDataSource()
        val spec = DataSpec.Builder().setUri(url).apply { key(videoId, quality)?.let(::setKey) }.build()
        try {
            source.open(spec)
            target.outputStream().use { output ->
                val buffer = ByteArray(BUFFER_SIZE)
                while (true) {
                    coroutineContext.ensureActive()
                    val read = source.read(buffer, 0, buffer.size)
                    if (read == C.RESULT_END_OF_INPUT) break
                    output.write(buffer, 0, read)
                }
            }
            target.length() > 0L
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            target.delete()
            false
        } finally {
            source.close()
        }
    }

    private fun reading(context: Context): CacheDataSource.Factory {
        val cache = cache(context)
        val key = MediaCipher.key(context)
        return CacheDataSource.Factory()
            .setCache(cache)
            .setUpstreamDataSourceFactory(DefaultDataSource.Factory(context.applicationContext))
            .setCacheReadDataSourceFactory { AesCipherDataSource(key, FileDataSource()) }
            .setCacheWriteDataSinkFactory { AesCipherDataSink(key, CacheDataSink(cache, CacheDataSink.DEFAULT_FRAGMENT_SIZE), ByteArray(BUFFER_SIZE)) }
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    }

    private fun key(videoId: String?, quality: String?): String? =
        if (videoId != null && quality != null && quality != VideoSources.AUTO && quality != VideoSources.EXTERNAL) {
            "video:$videoId:$quality"
        } else {
            null
        }
}

internal data class CachedResource(val key: String, val bytes: Long, val lastUsed: Long)
