package pw.komet.app.backend.sdk

import kolibri.sdk.EventConfigChanged
import kolibri.sdk.KolibriEvent
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import pw.komet.app.backend.ApiException
import pw.komet.app.backend.Opcode
import pw.komet.app.backend.protocol.ServerPush
import pw.komet.app.backend.protocol.ServerPushDecoder

/**
 * A server event of the SDK as the push the app has always handled. Every server event carries
 * the packet it came in (with raw data on), which the app's own decoder reads as before; a
 * settings change comes typed only and is written back as NOTIF_CONFIG (134). Events of the
 * connection itself, and anything unreadable, are no push.
 */
object SdkPushes {
    fun of(event: KolibriEvent): ServerPush? {
        if (event.kind == "config.changed") {
            val change = runCatching { event.decodeData(EventConfigChanged.serializer()) }.getOrNull() ?: return null
            return ServerPushDecoder.decode(Opcode.NOTIF_CONFIG.wireValue, SdkLogin.configPush(change.config).toString())
        }
        val packet = (event.data as? JsonObject)?.get("packet") as? JsonObject ?: return null
        val opcode = packet["opcode"]?.jsonPrimitive?.intOrNull ?: return null
        val payload = try {
            SdkWire.decode(packet["payload_hex"]?.jsonPrimitive?.contentOrNull)
        } catch (_: ApiException) {
            return null
        }
        return ServerPushDecoder.decode(opcode, payload.toString())
    }
}
