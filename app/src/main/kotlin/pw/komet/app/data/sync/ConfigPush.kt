package pw.komet.app.data.sync

import kotlinx.serialization.json.JsonObject

/**
 * A section ("chats", "user") of NOTIF_CONFIG (134). The push is the server's word on what
 * another device changed; it is read under `config`, `settings` or at its top, the shapes the
 * LOGIN snapshot and CONFIG's answer use, since the original never reads this push.
 */
fun configSection(payload: JsonObject, name: String): JsonObject? =
    sequenceOf(payload["config"], payload["settings"], payload)
        .mapNotNull { it as? JsonObject }
        .firstNotNullOfOrNull { it[name] as? JsonObject }
