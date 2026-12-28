package pw.komet.app.data.media

import pw.komet.app.backend.sdk.SdkRuntime
import kotlinx.coroutines.CancellationException
import pw.komet.app.backend.protocol.VideoPlayResponse
import pw.komet.app.backend.sdk.SdkCalls

/** VIDEO_PLAY's answer for one video; failures are thrown as `ApiException`. */
fun interface VideoPlaySource {
    suspend fun play(chatId: Long, messageId: Long, videoId: Long, token: String?, postId: Long?): VideoPlayResponse
}

class SdkVideoPlay(private val sdk: SdkCalls) : VideoPlaySource {
    override suspend fun play(chatId: Long, messageId: Long, videoId: Long, token: String?, postId: Long?): VideoPlayResponse {
        val sources = sdk.run {
            if (postId == null) messagesVideoPlayback(chatId, messageId, videoId)
            else messagesCommentVideoPlayback(chatId, postId, messageId, videoId, token)
        }.sources
        fun mp4(height: Long) = sources.firstOrNull { it.format == "mp4" && it.height == height }?.url
        return VideoPlayResponse(
            mp4_1080 = mp4(1080),
            mp4_720 = mp4(720),
            mp4_480 = mp4(480),
            mp4_360 = mp4(360),
            mp4_240 = mp4(240),
            mp4_144 = mp4(144),
            hls = sources.firstOrNull { it.format == "hls" }?.url,
            external = sources.firstOrNull { it.format == "external" }?.url,
        )
    }
}

/**
 * VIDEO_PLAY (83): the addresses a video can be played from, keyed by quality label and
 * highest first. A stream playlist or an external address is offered only when the server
 * names no MP4 at all. Empty when the video cannot be played.
 */
object VideoSources {
    const val AUTO = "auto"
    const val EXTERNAL = "external"

    @Volatile
    var source: VideoPlaySource = SdkVideoPlay(SdkRuntime.calls)

    suspend fun fetch(
        chatId: Long,
        messageId: String,
        videoId: Long,
        token: String?,
        postId: Long? = null,
    ): LinkedHashMap<String, String> {
        val sources = LinkedHashMap<String, String>()
        val id = messageId.toLongOrNull() ?: return sources
        if (id <= 0L || videoId == 0L) return sources
        if (postId == null && token.isNullOrEmpty()) return sources
        if (postId != null && postId <= 0L) return sources
        val response: VideoPlayResponse = try {
            source.play(chatId, id, videoId, token?.ifEmpty { null }, postId)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            return sources
        }
        for ((label, url) in response.mp4Sources()) {
            if (!url.isNullOrEmpty()) sources[label] = url
        }
        if (sources.isEmpty()) {
            response.hls?.takeIf { it.isNotEmpty() }?.let { sources[AUTO] = it }
            response.external?.takeIf { it.isNotEmpty() }?.let { sources[EXTERNAL] = it }
        }
        return sources
    }
}
