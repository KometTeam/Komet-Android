package pw.komet.app.frontend.chats.info

import kotlinx.coroutines.CancellationException
import pw.komet.app.backend.session.AccountSession
import pw.komet.app.data.media.FileAddress
import pw.komet.app.backend.protocol.ContentAttachmentPayload
import pw.komet.app.backend.protocol.ContentMessagePayload
import pw.komet.app.backend.protocol.ContentMessagesResponse
import pw.komet.app.frontend.chats.chat.MediaAttach
import pw.komet.app.frontend.chats.chat.parseMedia
import kolibri.sdk.Ksdk
import pw.komet.app.backend.sdk.SdkCalls
import pw.komet.app.backend.sdk.SdkWire

enum class SharedContentKind(val attachTypes: List<String>) {
    MEDIA(listOf("PHOTO", "VIDEO")),
    FILES(listOf("FILE")),
    VOICE(listOf("AUDIO")),
    LINKS(listOf("SHARE")),
}

data class SharedContentItem(
    val key: String,
    val messageId: String,
    val senderId: Long,
    val time: Long,
    val text: String?,
    val kind: SharedContentKind,
    val media: MediaAttach? = null,
    val title: String? = null,
    val description: String? = null,
    val url: String? = null,
    val previewUrl: String? = null,
    val host: String? = null,
    val size: Long = 0L,
    val durationMs: Long = 0L,
    val fileId: Long = 0L,
)

/**
 * [next] is where the following page starts when the source says so (the SDK's cursor); without
 * it the page after is asked from the oldest item. [end] is true once the source has no more.
 */
data class SharedContentPage(
    val items: List<SharedContentItem>,
    val total: Int,
    val next: String? = null,
    val end: Boolean = false,
)

/** Where a chat's shared content is read from; null when it could not be. */
interface SharedContentSource {
    /** The newest message's id, which the first page is asked around; null in an empty chat. */
    suspend fun newestMessage(chatId: Long): String?

    suspend fun page(chatId: Long, anchor: String, kind: SharedContentKind, initial: Boolean): SharedContentPage?
}

/**
 * The first page is opened at the anchor message, 60 each way as Komet asks; every later one
 * follows the SDK's cursor toward older messages. Voices are asked with round notes, the SDK's
 * one filter for both, and the notes are left out by kind.
 */
class SdkSharedContent(private val sdk: SdkCalls) : SharedContentSource {
    override suspend fun newestMessage(chatId: Long): String? = quietly {
        sdk.run { messagesHistory(chatId, System.currentTimeMillis() + 86_400_000L, 1) }.items.firstOrNull()?.id?.value
    }

    override suspend fun page(chatId: Long, anchor: String, kind: SharedContentKind, initial: Boolean): SharedContentPage? = quietly {
        val page = sdk.run { if (initial) messagesChatMediaPage(chatId, filter(kind), anchor.toLongOrNull() ?: 0L, PAGE_SIZE) else messagesChatMediaNext(anchor) }
        val parsed = parseSharedContentPage(SdkWire.decode(page.rawMsgpackHex, ContentMessagesResponse.serializer()), kind)
        parsed.copy(
            total = maxOf(parsed.total, page.total.toIntOrNull() ?: 0),
            next = page.nextCursor,
            end = page.nextCursor == null,
        )
    }

    private fun filter(kind: SharedContentKind): Int = when (kind) {
        SharedContentKind.MEDIA -> Ksdk.CHAT_MEDIA_PHOTOS_VIDEOS
        SharedContentKind.FILES -> Ksdk.CHAT_MEDIA_FILES
        SharedContentKind.VOICE -> Ksdk.CHAT_MEDIA_AUDIO_VIDEO_MESSAGES
        SharedContentKind.LINKS -> Ksdk.CHAT_MEDIA_LINKS
    }

    private companion object {
        const val PAGE_SIZE = 60
    }

    private suspend fun <T> quietly(block: suspend () -> T): T? = try {
        block()
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        null
    }
}

/** CHAT_MEDIA (51). */
class SharedContentService(
    private val account: AccountSession,
    private val source: SharedContentSource = account.sharedContentSource,
) {
    suspend fun resolveAnchor(chatId: Long, knownAnchor: String?): String? {
        if (!knownAnchor.isNullOrEmpty()) return knownAnchor
        return source.newestMessage(chatId)
    }

    suspend fun fetch(
        chatId: Long,
        anchorMessageId: String,
        kind: SharedContentKind,
        initial: Boolean,
    ): SharedContentPage = source.page(chatId, anchorMessageId, kind, initial) ?: SharedContentPage(emptyList(), 0)

    suspend fun fileUrl(chatId: Long, item: SharedContentItem): String? {
        if (item.fileId == 0L) return item.url
        return FileAddress.url(chatId, item.messageId.toLongOrNull() ?: 0L, item.fileId)
    }
}

internal fun parseSharedContentPage(
    payload: ContentMessagesResponse,
    kind: SharedContentKind,
): SharedContentPage {
    val messages = payload.messages.orEmpty()
    val items = ArrayList<SharedContentItem>()
    val seen = HashSet<String>()
    for (message in messages) {
        val messageId = message.resolvedId ?: continue
        for (attach in message.attaches) {
            val type = attach.type?.uppercase().orEmpty()
            if (type !in kind.attachTypes) continue
            val item = parseSharedItem(messageId, message, attach, kind) ?: continue
            if (seen.add(item.key)) items += item
        }
    }
    items.sortByDescending(SharedContentItem::time)
    return SharedContentPage(items, (payload.total ?: items.size).coerceAtLeast(items.size))
}

private fun parseSharedItem(
    messageId: String,
    message: ContentMessagePayload,
    attach: ContentAttachmentPayload,
    kind: SharedContentKind,
): SharedContentItem? {
    val type = attach.type?.uppercase().orEmpty()
    val identity = when (type) {
        "PHOTO" -> attach.resolvedPhotoId ?: attach.baseUrl.orEmpty()
        "VIDEO" -> attach.resolvedVideoIdentity ?: attach.baseUrl.orEmpty()
        "FILE" -> attach.resolvedFileIdentity ?: attach.name.orEmpty()
        "AUDIO" -> attach.resolvedAudioIdentity ?: attach.fileUrl.orEmpty()
        "SHARE" -> attach.resolvedShareIdentity ?: attach.url.orEmpty()
        else -> return null
    }
    val media = if (kind == SharedContentKind.MEDIA) {
        parseMedia(listOf(attach)).firstOrNull() ?: return null
    } else {
        null
    }
    val duration = attach.resolvedDuration
    return SharedContentItem(
        key = "$messageId:$type:$identity",
        messageId = messageId,
        senderId = message.resolvedSender,
        time = message.resolvedTime,
        text = message.text?.ifEmpty { null },
        kind = kind,
        media = media,
        title = attach.name.orEmpty()
            .ifEmpty { attach.title.orEmpty() }
            .ifEmpty { message.text.orEmpty() }
            .ifEmpty { null },
        description = attach.description?.ifEmpty { null },
        url = attach.fileUrl.orEmpty()
            .ifEmpty { attach.url.orEmpty() }
            .ifEmpty { attach.baseUrl.orEmpty() }
            .ifEmpty { null },
        previewUrl = attach.preview?.baseUrl?.ifEmpty { null }
            ?: attach.image?.baseUrl?.ifEmpty { null }
            ?: attach.thumbnail?.ifEmpty { null },
        host = attach.host?.ifEmpty { null },
        size = attach.resolvedSize,
        durationMs = if (duration in 1..86_400) duration * 1000L else duration,
        fileId = attach.resolvedFileId,
    )
}
