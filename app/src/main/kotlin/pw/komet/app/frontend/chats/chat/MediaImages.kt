package pw.komet.app.frontend.chats.chat

import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import pw.komet.app.core.config.ChatPreferences
import androidx.compose.ui.platform.LocalContext
import coil.request.CachePolicy
import coil.request.ImageRequest

/**
 * What a picture of [media] is cached under. The server signs its addresses afresh on every
 * history page — a new `r=` and `expires` for the same photo — so a key taken from the address
 * misses the cache each time a chat refreshes, and every picture on screen blanks out and
 * loads again. The photo's or video's own id does not change.
 */
fun MediaAttach.imageCacheKey(): String? = identity?.let { "media:${kind.name}:$it" }

/**
 * An image request for [url] that hits the cache under [MediaAttach.imageCacheKey] and, when it
 * has to load, fades in over the preview the way Telegram's `ImageReceiver` does (150 ms). A
 * picture already in memory is drawn at once — Coil does not cross-fade a memory hit.
 */
@Composable
fun rememberMediaImage(url: String, media: MediaAttach, network: Boolean = true): ImageRequest {
    val context = LocalContext.current
    val key = media.imageCacheKey()
    return remember(url, key, network) {
        ImageRequest.Builder(context)
            .data(url)
            .crossfade(CROSSFADE_MILLIS)
            .networkCachePolicy(if (network) CachePolicy.ENABLED else CachePolicy.DISABLED)
            .apply {
                if (key != null) {
                    memoryCacheKey(key)
                    diskCacheKey(key)
                    placeholderMemoryCacheKey(key)
                }
            }
            .build()
    }
}

private const val CROSSFADE_MILLIS = 150

/**
 * The original's `AutoDownloadGate`: whether a bubble may fetch [MediaAttach]'s picture by
 * itself — its kind's auto-download switch, or a tap on that very picture in this process.
 */
object MediaAutoDownload {
    private val loaded = mutableStateMapOf<String, Boolean>()

    fun allows(media: MediaAttach): Boolean {
        val flag = if (media.kind == MediaKind.PHOTO) ChatPreferences.Flag.AUTO_DOWNLOAD_PHOTO else ChatPreferences.Flag.AUTO_DOWNLOAD_VIDEO
        return ChatPreferences[flag] || loaded[media.gateKey()] == true
    }

    fun load(media: MediaAttach) {
        loaded[media.gateKey()] = true
    }

    private fun MediaAttach.gateKey(): String = imageCacheKey() ?: (url ?: thumbnailUrl).orEmpty()
}
