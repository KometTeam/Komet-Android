package pw.komet.app.backend.sdk

import kolibri.sdk.DraftElement
import kolibri.sdk.DraftStyle
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import pw.komet.app.backend.protocol.MessageElementPayload
import pw.komet.app.ui.format.TextFormat

/**
 * The app's formatting, in the server's shape, as the SDK's draft takes it. The server and the
 * app count in UTF-16 units, the SDK in code points, so every range is recounted over [text]. A
 * range the SDK cannot carry (a mention or an animoji without its id, a link without its address)
 * is left out rather than failing the whole send.
 */
object SdkDraft {
    fun elements(text: String, elements: List<MessageElementPayload>): List<DraftElement> = elements.mapNotNull { element ->
        val format = TextFormat.fromWireName(element.type) ?: return@mapNotNull null
        val from = element.resolvedFrom.coerceIn(0, text.length)
        val to = (element.resolvedFrom + element.resolvedLength).coerceIn(from, text.length)
        if (to == from) return@mapNotNull null
        val start = text.codePointCount(0, from)
        val length = text.codePointCount(from, to)
        val id = element.resolvedEntityId?.takeIf { it > 0 }
        when (format) {
            TextFormat.Heading -> DraftElement(start, length, DraftStyle.HEADING)
            TextFormat.Strong -> DraftElement(start, length, DraftStyle.BOLD)
            TextFormat.Emphasized -> DraftElement(start, length, DraftStyle.ITALIC)
            TextFormat.Underline -> DraftElement(start, length, DraftStyle.UNDERLINE)
            TextFormat.Strikethrough -> DraftElement(start, length, DraftStyle.STRIKETHROUGH)
            TextFormat.Monospaced -> DraftElement(start, length, DraftStyle.MONOSPACE)
            TextFormat.Quote -> DraftElement(start, length, DraftStyle.QUOTE)
            TextFormat.Link -> element.resolvedUrl?.takeIf { it.isNotBlank() }?.let { DraftElement(start, length, DraftStyle.LINK, url = it) }
            TextFormat.UserMention -> id?.let { DraftElement(start, length, DraftStyle.MENTION, userId = it) }
            TextFormat.Animoji -> id?.let { DraftElement(start, length, DraftStyle.ANIMOJI, assetId = it, lottieUrl = element.resolvedAnimojiUrl) }
        }
    }

    /** `{text, elements}` as `send_formatted` and `schedule_formatted` take it. */
    fun formattedJson(text: String, elements: List<MessageElementPayload>): String = buildJsonObject {
        put("text", text)
        put("elements", Json.encodeToJsonElement(ListSerializer(DraftElement.serializer()), elements(text, elements)))
    }.toString()
}
