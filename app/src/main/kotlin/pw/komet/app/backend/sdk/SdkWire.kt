package pw.komet.app.backend.sdk

import java.math.BigInteger
import java.nio.ByteBuffer
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kolibri.sdk.Message
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import pw.komet.app.backend.ApiError
import pw.komet.app.backend.ApiException
import pw.komet.app.backend.protocol.ContentMessagePayload
import pw.komet.app.backend.protocol.ProtocolJson

/**
 * A server object as the SDK hands it over beside its typed fields (`raw_msgpack_hex`), turned
 * into the JSON the app's models and stored rows are written in. The rules are those of the
 * bridge the app has read every answer through so far (`kolibri_mpjson.c`): bytes are
 * `{"$bin":…}`, extensions `{"$ext":…,"data":…}`, map keys strings, 64 levels at most.
 */
object SdkWire {
    fun message(item: Message): ContentMessagePayload =
        decode(item.rawMsgpackHex, ContentMessagePayload.serializer())

    fun history(items: List<Message>): List<ContentMessagePayload> =
        items.mapNotNull { runCatching { message(it) }.getOrNull() }.distinctBy { it.resolvedId }

    fun decode(hex: String?): JsonElement {
        val bytes = hex?.let(::fromHex) ?: malformed()
        val buffer = ByteBuffer.wrap(bytes)
        val value = try {
            read(buffer, 0)
        } catch (_: RuntimeException) {
            malformed()
        }
        if (buffer.hasRemaining()) malformed()
        return value
    }

    fun <T> decode(hex: String?, serializer: KSerializer<T>): T {
        val element = decode(hex)
        return try {
            ProtocolJson.decodeFromJsonElement(serializer, element)
        } catch (_: SerializationException) {
            malformed()
        } catch (_: IllegalArgumentException) {
            malformed()
        }
    }

    private fun malformed(): Nothing = throw ApiException(ApiError.MalformedResponse)

    private fun fromHex(hex: String): ByteArray? {
        if (hex.length % 2 != 0) return null
        return ByteArray(hex.length / 2) { index ->
            val high = Character.digit(hex[index * 2], 16)
            val low = Character.digit(hex[index * 2 + 1], 16)
            if (high < 0 || low < 0) return null
            ((high shl 4) or low).toByte()
        }
    }

    private fun read(buffer: ByteBuffer, depth: Int): JsonElement {
        val head = buffer.get().toInt() and 0xFF
        return when {
            head <= 0x7F -> JsonPrimitive(head)
            head >= 0xE0 -> JsonPrimitive(head - 0x100)
            head in 0x80..0x8F -> map(buffer, head and 0x0F, depth)
            head in 0x90..0x9F -> array(buffer, head and 0x0F, depth)
            head in 0xA0..0xBF -> JsonPrimitive(text(buffer, head and 0x1F))
            else -> when (head) {
                0xC0 -> JsonNull
                0xC2 -> JsonPrimitive(false)
                0xC3 -> JsonPrimitive(true)
                0xC4 -> binary(buffer, buffer.unsigned8())
                0xC5 -> binary(buffer, buffer.unsigned16())
                0xC6 -> binary(buffer, buffer.int)
                0xC7 -> extension(buffer, buffer.unsigned8())
                0xC8 -> extension(buffer, buffer.unsigned16())
                0xC9 -> extension(buffer, buffer.int)
                0xCA -> floating(buffer.float.toDouble())
                0xCB -> floating(buffer.double)
                0xCC -> JsonPrimitive(buffer.unsigned8())
                0xCD -> JsonPrimitive(buffer.unsigned16())
                0xCE -> JsonPrimitive(buffer.int.toLong() and 0xFFFFFFFFL)
                0xCF -> unsigned64(buffer.long)
                0xD0 -> JsonPrimitive(buffer.get().toInt())
                0xD1 -> JsonPrimitive(buffer.short.toInt())
                0xD2 -> JsonPrimitive(buffer.int)
                0xD3 -> JsonPrimitive(buffer.long)
                in 0xD4..0xD8 -> extension(buffer, 1 shl (head - 0xD4))
                0xD9 -> JsonPrimitive(text(buffer, buffer.unsigned8()))
                0xDA -> JsonPrimitive(text(buffer, buffer.unsigned16()))
                0xDB -> JsonPrimitive(text(buffer, buffer.int))
                0xDC -> array(buffer, buffer.unsigned16(), depth)
                0xDD -> array(buffer, buffer.int, depth)
                0xDE -> map(buffer, buffer.unsigned16(), depth)
                0xDF -> map(buffer, buffer.int, depth)
                else -> malformed()
            }
        }
    }

    private fun array(buffer: ByteBuffer, size: Int, depth: Int): JsonArray {
        if (depth >= MAX_DEPTH || size < 0 || size > buffer.remaining()) malformed()
        return JsonArray(List(size) { read(buffer, depth + 1) })
    }

    private fun map(buffer: ByteBuffer, size: Int, depth: Int): JsonObject {
        if (depth >= MAX_DEPTH || size < 0 || size > buffer.remaining()) malformed()
        val entries = LinkedHashMap<String, JsonElement>(size)
        repeat(size) {
            val key = key(buffer, depth)
            entries[key] = read(buffer, depth + 1)
        }
        return JsonObject(entries)
    }

    @OptIn(ExperimentalEncodingApi::class)
    private fun key(buffer: ByteBuffer, depth: Int): String {
        val head = buffer.get(buffer.position()).toInt() and 0xFF
        if (head in 0xC4..0xC6) {
            buffer.get()
            val size = when (head) {
                0xC4 -> buffer.unsigned8()
                0xC5 -> buffer.unsigned16()
                else -> buffer.int
            }
            return Base64.encode(take(buffer, size))
        }
        val value = read(buffer, depth + 1)
        return (value as? JsonPrimitive)?.content ?: ""
    }

    private fun take(buffer: ByteBuffer, size: Int): ByteArray {
        if (size < 0 || size > buffer.remaining()) malformed()
        return ByteArray(size).also { buffer.get(it) }
    }

    private fun text(buffer: ByteBuffer, size: Int): String = take(buffer, size).toString(Charsets.UTF_8)

    @OptIn(ExperimentalEncodingApi::class)
    private fun binary(buffer: ByteBuffer, size: Int): JsonObject =
        JsonObject(mapOf("\$bin" to JsonPrimitive(Base64.encode(take(buffer, size)))))

    @OptIn(ExperimentalEncodingApi::class)
    private fun extension(buffer: ByteBuffer, size: Int): JsonObject {
        val type = buffer.get().toInt()
        return JsonObject(
            mapOf("\$ext" to JsonPrimitive(type), "data" to JsonPrimitive(Base64.encode(take(buffer, size)))),
        )
    }

    private fun floating(value: Double): JsonElement = when {
        value.isNaN() || value.isInfinite() -> JsonNull
        value == Math.floor(value) && Math.abs(value) < 1e17 -> JsonPrimitive(value.toLong())
        else -> JsonPrimitive(value)
    }

    private fun unsigned64(value: Long): JsonPrimitive =
        if (value >= 0) JsonPrimitive(value)
        else JsonPrimitive(BigInteger.valueOf(value).add(BigInteger.ONE.shiftLeft(64)))

    private fun ByteBuffer.unsigned8(): Int = get().toInt() and 0xFF

    private fun ByteBuffer.unsigned16(): Int = short.toInt() and 0xFFFF

    private const val MAX_DEPTH = 64
}
