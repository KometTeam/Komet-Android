package pw.komet.app.backend.protocol

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

@Serializable
data class VideoPlayResponse(
    @SerialName("MP4_1080") val mp4_1080: String? = null,
    @SerialName("MP4_720") val mp4_720: String? = null,
    @SerialName("MP4_480") val mp4_480: String? = null,
    @SerialName("MP4_360") val mp4_360: String? = null,
    @SerialName("MP4_240") val mp4_240: String? = null,
    @SerialName("MP4_144") val mp4_144: String? = null,
    @SerialName("HLS") val hls: String? = null,
    @SerialName("EXTERNAL") val external: String? = null,
) {
    fun mp4Sources(): List<Pair<String, String?>> = listOf(
        "1080p" to mp4_1080,
        "720p" to mp4_720,
        "480p" to mp4_480,
        "360p" to mp4_360,
        "240p" to mp4_240,
        "144p" to mp4_144,
    )
}

@Serializable
data class FileDownloadRequest(
    val fileId: Long,
    val chatId: Long,
    val messageId: Long,
)

@Serializable
data class ContentMessagesResponse(
    @Serializable(with = MessageRows::class)
    val messages: List<ContentMessagePayload>? = null,
    val total: Int? = null,
)

@Serializable
data class ContentMessagePayload(
    val id: JsonElement? = null,
    val sender: JsonElement? = null,
    val time: JsonElement? = null,
    val text: String? = null,
    val attaches: List<ContentAttachmentPayload> = emptyList(),
    val status: String? = null,
    val type: String? = null,
    val link: MessageLinkPayload? = null,
    val reactionInfo: ReactionInfoPayload? = null,
    val elements: List<MessageElementPayload> = emptyList(),
    val delayedAttributes: DelayedAttributesPayload? = null,
    val cid: JsonElement? = null,
) {
    val resolvedId: String? get() = id.textValue()
    /** Set only on a scheduled message: when the server is to send it. */
    val resolvedTimeToFire: Long? get() = delayedAttributes?.timeToFire.longValue()
    val resolvedSender: Long get() = sender.longValue() ?: 0L
    val resolvedTime: Long get() = time.longValue() ?: 0L
}

/** What turns a send into a scheduled send. */
@Serializable
data class DelayedAttributesPayload(
    val timeToFire: JsonElement? = null,
    /** No default: `encodeDefaults = false` would drop it and the sender would get no echo. */
    val notifySender: Boolean,
) {
    constructor(timeToFire: Long) : this(JsonPrimitive(timeToFire), notifySender = true)
}

/** The INLINE_KEYBOARD attach: rows of buttons a bot put under its message. */
@Serializable
data class InlineKeyboardPayload(
    val buttons: List<List<InlineButtonPayload>> = emptyList(),
)

@Serializable
data class InlineButtonPayload(
    val type: String? = null,
    val text: String? = null,
    val url: String? = null,
    val webApp: String? = null,
    val contactId: JsonElement? = null,
    val payload: String? = null,
) {
    val resolvedContactId: Long? get() = contactId.longValue()
}

/** One entry of `elements`: a formatted range of the message text. */
@Serializable
data class MessageElementPayload(
    val type: String? = null,
    val from: JsonElement? = null,
    val length: JsonElement? = null,
    val entityId: JsonElement? = null,
    val entityName: String? = null,
    val attributes: JsonObject? = null,
) {
    val resolvedFrom: Int get() = from.intValue() ?: 0
    val resolvedLength: Int get() = length.intValue() ?: 0
    val resolvedEntityId: Long? get() = entityId.longValue()
    val resolvedUrl: String? get() = (attributes?.get("url") as? JsonPrimitive)?.contentOrNull
    val resolvedAnimojiUrl: String? get() = (attributes?.get("animojiLottieUrl") as? JsonPrimitive)?.contentOrNull
}

@Serializable
data class ReactionInfoPayload(
    val counters: List<ReactionCounterPayload> = emptyList(),
    val yourReaction: String? = null,
    val totalCount: JsonElement? = null,
) {
    val resolvedTotal: Int
        get() = totalCount.intValue() ?: counters.sumOf { it.resolvedCount }
}

@Serializable
data class ReactionCounterPayload(
    val reaction: String? = null,
    val count: JsonElement? = null,
) {
    val resolvedCount: Int get() = count.intValue() ?: 0
}

@Serializable
data class MessageLinkPayload(
    val type: String? = null,
    val message: ContentMessagePayload? = null,
    val messageId: JsonElement? = null,
    val chatId: JsonElement? = null,
    val chatName: String? = null,
    val chatIconUrl: String? = null,
) {
    val resolvedMessageId: String? get() = messageId.textValue()
    val resolvedChatId: Long? get() = chatId.longValue()
}

@Serializable
data class ContentAttachmentPayload(
    @SerialName("_type") val type: String? = null,
    val photoId: JsonElement? = null,
    val videoId: JsonElement? = null,
    val fileId: JsonElement? = null,
    val audioId: JsonElement? = null,
    val shareId: JsonElement? = null,
    val baseUrl: String? = null,
    val url: String? = null,
    val fileUrl: String? = null,
    val name: String? = null,
    val title: String? = null,
    val description: String? = null,
    val host: String? = null,
    val size: JsonElement? = null,
    val duration: JsonElement? = null,
    val width: JsonElement? = null,
    val height: JsonElement? = null,
    val token: String? = null,
    val videoToken: String? = null,
    /** What a photo is sent again by — kept so "forward without the sender" can copy it. */
    val photoToken: String? = null,
    val audioToken: String? = null,
    val fileToken: String? = null,
    val thumbhash: JsonElement? = null,
    val thumbnail: String? = null,
    /** A photo that is an animation: [mp4Url] is the clip it plays, [previewUrl] its still. */
    val gif: JsonElement? = null,
    val previewUrl: String? = null,
    val mp4Url: String? = null,
    val videoType: JsonElement? = null,
    val previewData: JsonElement? = null,
    val wave: JsonElement? = null,
    val preview: ContentImagePayload? = null,
    val image: ContentImagePayload? = null,
    val event: String? = null,
    val userIds: List<JsonElement> = emptyList(),
    val shortMessage: String? = null,
    val callType: String? = null,
    val hangupType: String? = null,
    val joinLink: JsonElement? = null,
    val pinnedMessage: ContentMessagePayload? = null,
    val callbackId: String? = null,
    val keyboard: InlineKeyboardPayload? = null,
    val lottieUrl: String? = null,
    val stickerId: JsonElement? = null,
    val latitude: JsonElement? = null,
    val longitude: JsonElement? = null,
    val zoom: JsonElement? = null,
    val address: String? = null,
    val pollId: JsonElement? = null,
    val id: JsonElement? = null,
    val question: String? = null,
    val userId: JsonElement? = null,
    val contactId: JsonElement? = null,
    val firstName: String? = null,
    val lastName: String? = null,
    val phoneNumber: JsonElement? = null,
    val photoUrl: String? = null,
    val owner: JsonElement? = null,
    val storyId: JsonElement? = null,
    val expirationTime: JsonElement? = null,
) {
    val resolvedPhotoId: String? get() = photoId.textValue()
    val resolvedGif: Boolean get() = gif.booleanValue()
    val resolvedVideoId: Long get() = videoId.longValue() ?: 0L
    val resolvedVideoIdentity: String? get() = videoId.textValue()
    val resolvedFileId: Long get() = fileId.longValue() ?: 0L
    val resolvedFileIdentity: String? get() = fileId.textValue()
    val resolvedAudioIdentity: String? get() = audioId.textValue()
    val resolvedShareIdentity: String? get() = shareId.textValue()
    val resolvedSize: Long get() = size.longValue() ?: 0L
    val resolvedDuration: Long get() = duration.longValue() ?: 0L
    val resolvedWidth: Int get() = width.intValue() ?: 0
    val resolvedHeight: Int get() = height.intValue() ?: 0
    val resolvedVideoType: Int get() = videoType.intValue() ?: 0
    override fun toString(): String = "ContentAttachmentPayload(type=$type)"
    val hasJoinLink: Boolean get() = joinLink != null && joinLink !is JsonNull
    /** A list for "add", a single `userId` for "remove". */
    fun resolvedUserIds(): List<Long> =
        userIds.mapNotNull { it.longValue() }.ifEmpty { listOfNotNull(userId.longValue()) }
    fun previewByteValues(): List<Int>? = (previewData as? JsonArray)?.map { value ->
        (value as? JsonPrimitive)?.intOrNull ?: 0
    }
    fun previewBase64Value(): String? = (previewData as? JsonPrimitive)?.contentOrNull

    /**
     * A voice message's amplitudes. The server has sent them three ways — a byte array, a
     * string whose characters are the bytes, and a `$bin` blob — so all three are read.
     */
    @OptIn(ExperimentalEncodingApi::class)
    fun waveAmplitudes(): List<Int> = when (val raw = wave) {
        is JsonArray -> thinned(raw.size) { (raw[it] as? JsonPrimitive)?.intOrNull?.and(0xff) ?: 0 }
        is JsonPrimitive -> raw.contentOrNull?.let { text -> thinned(text.length) { text[it].code and 0xff } }.orEmpty()
        is JsonObject -> (raw["\$bin"] as? JsonPrimitive)?.contentOrNull
            ?.let { runCatching { Base64.Default.decode(it) }.getOrNull() }
            ?.let { bytes -> thinned(bytes.size) { bytes[it].toInt() and 0xff } }
            .orEmpty()
        else -> emptyList()
    }

    /**
     * At most [MAX_WAVE_BARS] values, evenly taken: the bubble draws a bar for each, on every
     * frame, and the sender decides how many there are.
     */
    private inline fun thinned(size: Int, at: (Int) -> Int): List<Int> {
        if (size <= MAX_WAVE_BARS) return List(size, at)
        return List(MAX_WAVE_BARS) { at((it.toLong() * size / MAX_WAVE_BARS).toInt()) }
    }
}

@Serializable
data class ContentImagePayload(
    val baseUrl: String? = null,
)

private const val MAX_WAVE_BARS = 200
