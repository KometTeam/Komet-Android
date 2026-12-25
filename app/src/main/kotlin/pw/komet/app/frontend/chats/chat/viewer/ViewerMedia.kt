package pw.komet.app.frontend.chats.chat.viewer

import androidx.compose.runtime.Immutable
import pw.komet.app.frontend.chats.chat.MediaAttach
import pw.komet.app.frontend.chats.chat.MediaKind
import pw.komet.app.frontend.chats.info.SharedContentItem

/** One page of the viewer. [id] is the feed's key when the media can be found in the feed. */
@Immutable
data class ViewerMedia(
    val id: String,
    val media: MediaAttach,
    val messageId: String,
    val senderId: Long,
    val time: Long,
    val caption: String?,
) {
    val isVideo: Boolean get() = media.kind == MediaKind.VIDEO

    /** What the video's bytes are cached under: its id, never its signed address. */
    val videoKey: String? get() = media.identity ?: media.videoId.takeIf { it != 0L }?.toString()
}

/**
 * The key a media has in the chat's feed — the same one [SharedContentItem.key] is built
 * from — or null when it cannot be looked up there: not sent yet, or without an identity.
 */
fun mediaFeedKey(messageId: String, media: MediaAttach): String? {
    if (messageId.isEmpty() || media.identity.isNullOrEmpty()) return null
    return "$messageId:${media.kind.name}:${media.identity}"
}

/**
 * The media of one message as pages, newest first like the feed: an album is laid out
 * reversed, so that in the viewer's reversed pager it still reads left to right.
 */
fun localViewerItems(
    messageId: String,
    senderId: Long,
    time: Long,
    caption: String?,
    media: List<MediaAttach>,
): List<ViewerMedia> = media.indices.reversed().map { at ->
    val attach = media[at]
    ViewerMedia(
        id = mediaFeedKey(messageId, attach) ?: "local:$messageId:$at",
        media = attach,
        messageId = messageId,
        senderId = senderId,
        time = time,
        caption = caption,
    )
}.distinctBy { it.id }

/** The feed as pages: newest first, each message's own media reversed — the original's `_feedItems`. */
fun feedViewerItems(feed: List<SharedContentItem>): List<ViewerMedia> {
    val out = ArrayList<ViewerMedia>(feed.size)
    var start = 0
    while (start < feed.size) {
        var end = start
        while (end + 1 < feed.size && feed[end + 1].messageId == feed[start].messageId) end++
        for (at in end downTo start) {
            val item = feed[at]
            val media = item.media?.takeIf { !it.isNote } ?: continue
            out += ViewerMedia(
                id = item.key,
                media = media,
                messageId = item.messageId,
                senderId = item.senderId,
                time = item.time,
                caption = item.text,
            )
        }
        start = end + 1
    }
    return out
}
