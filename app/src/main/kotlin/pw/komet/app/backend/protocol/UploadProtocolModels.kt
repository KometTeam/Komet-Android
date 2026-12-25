package pw.komet.app.backend.protocol

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

/**
 * What a send puts under the text. One type covers every kind because unset fields are
 * dropped, and the server tells them apart by [type] alone.
 */
@Serializable
data class OutgoingAttachment(
    @SerialName("_type") val type: String,
    val photoToken: String? = null,
    val token: String? = null,
    val fileId: Long? = null,
    val videoType: Int? = null,
    val duration: Long? = null,
    val wave: BinaryField? = null,
    val stickerId: Long? = null,
    val title: String? = null,
    val settings: Int? = null,
    val answers: List<OutgoingPollAnswer>? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val zoom: Double? = null,
    val contactId: Long? = null,
    val owner: OutgoingStoryOwner? = null,
    val storyId: Long? = null,
) {
    companion object {
        /**
         * A poll is made by the send itself, as the original's `sendPollMessage`: [settings]
         * is the bits of `multiple` (1) and `anonymous` (4).
         */
        fun poll(title: String, answers: List<String>, settings: Int) = OutgoingAttachment(
            type = "POLL",
            title = title,
            settings = settings,
            answers = answers.map(::OutgoingPollAnswer),
        )

        fun location(latitude: Double, longitude: Double, zoom: Double) =
            OutgoingAttachment(type = "LOCATION", latitude = latitude, longitude = longitude, zoom = zoom)

        fun contact(id: Long) = OutgoingAttachment(type = "CONTACT", contactId = id)

        /** MAX's answer to a story: the message carries the story it answers, by owner and id. */
        fun storyReply(ownerId: Long, ownerType: Int, storyId: Long) =
            OutgoingAttachment(type = "STORY_REPLY", owner = OutgoingStoryOwner(ownerId, ownerType), storyId = storyId)

        /** A sticker is the server's already: it is named, never uploaded. */
        fun sticker(id: Long) = OutgoingAttachment(type = "STICKER", stickerId = id)

        fun photo(token: String) = OutgoingAttachment(type = "PHOTO", photoToken = token)

        /** `videoType` 0 is an ordinary video; 1 would be a round note. */
        fun video(token: String) =
            OutgoingAttachment(type = "VIDEO", token = token, videoType = 0)

        fun file(token: String) = OutgoingAttachment(type = "FILE", token = token)

        /**
         * The server takes the length and the bars on trust: it plays the file but draws the
         * wave, and shows the duration, from what the sender wrote here.
         */
        fun audio(token: String, durationMs: Long, wave: BinaryField) = OutgoingAttachment(
            type = "AUDIO",
            token = token,
            duration = durationMs,
            wave = wave,
        )

        /**
         * A round note is a VIDEO with `videoType` 1. It carries a `wave` too — always 80
         * zeros, since the original sends none of its own and falls back to them.
         */
        fun videoNote(token: String, durationMs: Long) = OutgoingAttachment(
            type = "VIDEO",
            token = token,
            videoType = 1,
            duration = durationMs,
            wave = BinaryField.of(ByteArray(80)),
        )
    }
}

@Serializable
data class OutgoingPollAnswer(val text: String)

/** No defaults: `encodeDefaults = false` would drop a person's type 0, which the server needs. */
@Serializable
data class OutgoingStoryOwner(val ownerId: Long, val type: Int)
