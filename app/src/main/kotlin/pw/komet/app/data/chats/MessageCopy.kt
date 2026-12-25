package pw.komet.app.data.chats

import kotlin.io.encoding.Base64
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import pw.komet.app.backend.protocol.intValue
import pw.komet.app.backend.protocol.longValue
import pw.komet.app.backend.protocol.textValue

/**
 * A message sent again as the account's own, the original's `MessageCopy`: what "forward
 * without the sender" sends instead of a FORWARD link. Its text, formatting and attachments are
 * read from the stored message (from the forwarded original when it is itself a forward), and
 * each attachment is rebuilt as the server takes it on a send — by token or id, never by
 * address. Keyboards and link previews are dropped; anything else that cannot be rebuilt (a
 * poll, a call, a control message) makes the copy impossible, so the sender stays shown. So does a
 * forward with a text of its own: the copy would carry the forwarded content and lose that text
 * (deviation: the original drops it silently; the SDK refuses such a copy too).
 */
class MessageCopy private constructor(
    val text: String,
    val elements: JsonArray,
    val attaches: JsonArray,
    /** Where the stored message is, for a copy the SDK makes from the server's own. */
    val source: Place? = null,
) {
    data class Place(val chatId: Long, val messageId: Long)

    fun from(chatId: Long, messageId: Long): MessageCopy = MessageCopy(text, elements, attaches, Place(chatId, messageId))

    /** The `message` of a MSG_SEND carrying this copy. */
    fun wire(cid: Long): JsonObject = buildJsonObject {
        put("cid", cid)
        if (text.isNotEmpty()) put("text", text)
        put("elements", elements)
        put("attaches", attaches)
    }

    companion object {
        private val stripped = setOf("INLINE_KEYBOARD", "SHARE")

        /** Null when [payload] cannot be sent again as one's own. */
        fun of(payload: JsonObject): MessageCopy? {
            val link = payload["link"] as? JsonObject
            val source = if (link?.get("type").textValue()?.uppercase() == "FORWARD") {
                if (!payload["text"].textValue().isNullOrBlank()) return null
                link?.get("message") as? JsonObject ?: return null
            } else {
                payload
            }
            val text = source["text"].textValue().orEmpty()
            val attaches = mutableListOf<JsonObject>()
            for (attach in (source["attaches"] as? JsonArray).orEmpty()) {
                val raw = attach as? JsonObject ?: continue
                val type = raw["_type"].textValue()?.uppercase()
                if (type in stripped) continue
                attaches += wireAttach(type, raw) ?: return null
            }
            if (text.isBlank() && attaches.isEmpty()) return null
            return MessageCopy(
                text = text,
                elements = (source["elements"] as? JsonArray) ?: JsonArray(emptyList()),
                attaches = JsonArray(attaches),
            )
        }

        private fun wireAttach(type: String?, attach: JsonObject): JsonObject? = when (type) {
            "PHOTO" -> attach["photoToken"]?.let { token -> buildJsonObject { put("_type", "PHOTO"); put("photoToken", token) } }
            "VIDEO" -> (attach["token"] ?: attach["videoToken"])?.let { token ->
                if (attach["videoType"].intValue() != 1) {
                    buildJsonObject { put("videoType", 0); put("_type", "VIDEO"); put("token", token) }
                } else {
                    buildJsonObject {
                        attach["duration"].longValue()?.let { put("duration", it) }
                        put("videoType", 1)
                        put("_type", "VIDEO")
                        put("wave", wave(attach["wave"]))
                        put("token", token)
                        attach["thumbhash"]?.let { put("thumbhash", it) }
                    }
                }
            }
            "AUDIO" -> (attach["token"] ?: attach["audioToken"])?.let { token ->
                buildJsonObject {
                    attach["duration"].longValue()?.let { put("duration", it) }
                    put("_type", "AUDIO")
                    put("wave", wave(attach["wave"]))
                    put("token", token)
                }
            }
            "FILE" -> attach["fileId"].longValue()?.let { id -> buildJsonObject { put("_type", "FILE"); put("fileId", id) } }
                ?: (attach["token"] ?: attach["fileToken"])?.let { token -> buildJsonObject { put("_type", "FILE"); put("token", token) } }
            "STICKER" -> attach["stickerId"].longValue()?.let { id -> buildJsonObject { put("_type", "STICKER"); put("stickerId", id) } }
            "CONTACT" -> attach["contactId"].longValue()?.let { id -> buildJsonObject { put("_type", "CONTACT"); put("contactId", id) } }
            "LOCATION" -> {
                val latitude = (attach["latitude"] as? JsonPrimitive)?.doubleOrNull
                val longitude = (attach["longitude"] as? JsonPrimitive)?.doubleOrNull
                if (latitude == null || longitude == null) {
                    null
                } else {
                    buildJsonObject {
                        put("_type", "LOCATION")
                        put("latitude", latitude)
                        put("longitude", longitude)
                        put("zoom", (attach["zoom"] as? JsonPrimitive)?.doubleOrNull ?: 15.0)
                    }
                }
            }
            else -> null
        }

        /** The original's `_wave`: the amplitudes as they came, or 80 zeros; sent as a `$bin`. */
        private fun wave(raw: JsonElement?): JsonObject {
            val samples: List<Int> = when (raw) {
                is JsonArray -> raw.map { (it as? JsonPrimitive)?.intOrNull ?: 0 }
                is JsonObject -> (raw["\$bin"] as? JsonPrimitive)?.contentOrNull
                    ?.let { runCatching { Base64.Default.decode(it) }.getOrNull() }
                    ?.map { it.toInt() and 0xff }
                    .orEmpty()
                else -> emptyList()
            }
            val bytes = if (samples.isEmpty()) ByteArray(80) else ByteArray(samples.size) { samples[it].toByte() }
            return buildJsonObject { put("\$bin", Base64.Default.encode(bytes)) }
        }
    }
}
