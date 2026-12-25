package pw.komet.app.backend.protocol

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonDecoder

/**
 * A list read row by row: a row the models cannot take is left out and the rest stand. Decoded
 * whole, one field of the wrong type in one chat's last message — which the other side of a
 * chat writes — failed LOGIN itself, or a whole page of history, for as long as that row was
 * there.
 */
open class LenientListSerializer<T>(private val row: KSerializer<T>) : KSerializer<List<T>> {
    private val whole = ListSerializer(row)

    override val descriptor: SerialDescriptor = whole.descriptor

    override fun serialize(encoder: Encoder, value: List<T>) = whole.serialize(encoder, value)

    override fun deserialize(decoder: Decoder): List<T> {
        val input = decoder as? JsonDecoder ?: return whole.deserialize(decoder)
        val rows = input.decodeJsonElement() as? JsonArray ?: return emptyList()
        return rows.mapNotNull { element ->
            try {
                input.json.decodeFromJsonElement(row, element)
            } catch (_: SerializationException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            }
        }
    }
}

object ChatRows : LenientListSerializer<ChatPayload>(ChatPayload.serializer())

object MessageRows : LenientListSerializer<ContentMessagePayload>(ContentMessagePayload.serializer())
