package pw.komet.app.data.links

import java.net.URI
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/**
 * An address the app opens itself instead of handing it to the browser, a port of the
 * original's `MaxLink` for what is ported: a public name (`max.ru/name`), an invite
 * (`max.ru/join/…`), a user link (`max.ru/u/…`), a post (`max.ru/name/123`, `max.ru/c/42/123`,
 * the id plain or as the 11-letter token), a bot started with `?start=` and the bare `?uid=` /
 * `?cid=` forms, a web or desktop sign-in's QR (`max.ru/:auth/…`) and the scanner for one
 * (`:qr-scanner`), a bot's mini app (`max.ru/name?startapp=…`, `:webapp:root?bot_id=…`,
 * `:settings/webapp?bot_id=…`). `komet://` and `max://` stand for the same paths, as the
 * original's `DeepLinkService` reads them. Sticker sets and the other `:route` addresses
 * are not ported and stay with the browser.
 */
sealed interface MaxLink {
    enum class Kind { Public, Invite, User, Post }

    /**
     * [lookup] is what LINK_INFO is asked about first and [baseUrl] what it is asked about when
     * the server knows no post there; [url] is the address itself, which CHAT_JOIN takes.
     * [messageId] is the linked post, [startPayload] what a bot is started with.
     */
    data class Content(
        val kind: Kind,
        val url: String,
        val lookup: String,
        val baseUrl: String = url,
        val messageId: Long? = null,
        val startPayload: String? = null,
    ) : MaxLink

    data class ContactId(val userId: Long) : MaxLink

    data class ChatId(val chatId: Long) : MaxLink

    data class Call(val url: String) : MaxLink

    /** What a web or desktop sign-in's QR holds; AUTH_QR_APPROVE is sent it as it came. */
    data class Auth(val qrLink: String) : MaxLink

    data object QrScanner : MaxLink

    /**
     * A bot's mini app: named by its public address ([lookup], asked of LINK_INFO for the bot) or
     * by id ([botId], from `:webapp:root` and `:settings/webapp`); [startParam] is `startapp`.
     */
    data class WebApp(
        val lookup: String?,
        val botId: Long?,
        val startParam: String?,
        val chatId: Long? = null,
        val entryPoint: String? = null,
    ) : MaxLink

    class Callback(val value: DigitalIdCallback) : MaxLink

    companion object {
        private val segment = Regex("^[A-Za-z0-9_]+$")
        private val inviteToken = Regex("[A-Za-z0-9_-]{1,2048}")
        private val callToken = Regex("[A-Za-z0-9_.-]{1,256}")
        private val reserved = setOf("login", "ps", "tos", "privacy", "about", "help")

        internal fun callUrl(joinLink: String?): String? {
            val link = joinLink?.trim() ?: return null
            val address = when {
                callToken.matches(link) -> "https://max.ru/joincall/$link"
                link.startsWith("joincall/") -> "https://max.ru/$link"
                else -> link
            }
            return (parse(address) as? Call)?.url
        }

        fun parse(input: String): MaxLink? {
            DigitalIdCallback.parse(input)?.let { return Callback(it) }
            val uri = canonical(input) ?: return null
            val segments = uri.rawPath.orEmpty().split('/').filter { it.isNotEmpty() }
            val params = query(uri.rawQuery)
            val url = "https://max.ru" + uri.rawPath.orEmpty().ifEmpty { "/" } +
                (uri.rawQuery?.let { "?$it" } ?: "")
            if (segments.isEmpty()) {
                params["uid"]?.toLongOrNull()?.takeIf { it > 0 }?.let { return ContactId(it) }
                params["cid"]?.toLongOrNull()?.takeIf { it != 0L }?.let { return ChatId(it) }
                return null
            }
            val first = segments.first()
            val lower = first.lowercase()
            if (lower == "joincall") {
                if (!uri.scheme.equals("https", ignoreCase = true) || !uri.rawAuthority.equals(uri.host, ignoreCase = true)) return null
                val id = segments.getOrNull(1) ?: return null
                if (uri.rawPath.removeSuffix("/") != "/$first/$id" || !callToken.matches(id) || id == "." || id == "..") return null
                return Call("https://max.ru/joincall/$id")
            }
            if (lower == ":auth") return Auth(qrLink(input, url))
            if (lower == ":qr-scanner" && segments.size == 1) return QrScanner
            val startApp = params["start_param"] ?: params["startapp"] ?: params["startApp"]
            val entryPoint = decoded(params["entry_point"])
            if ((lower == ":webapp:root" && segments.size == 1) ||
                (lower == ":settings" && segments.size == 2 && segments[1].lowercase() == "webapp")
            ) {
                val botId = params["bot_id"]?.toLongOrNull()?.takeIf { it > 0 } ?: return null
                return WebApp(null, botId, decoded(startApp), params["chat_id"]?.toLongOrNull()?.takeIf { it != 0L }, entryPoint)
            }
            if (first.startsWith(":")) return null
            return when {
                segments.size == 1 -> publicName(first)?.let { name ->
                    if (startApp != null) {
                        WebApp("https://max.ru/$name", null, decoded(startApp), entryPoint = entryPoint)
                    } else {
                        Content(Kind.Public, url, url, baseUrl = "https://max.ru/$name", startPayload = startPayload(params))
                    }
                }
                lower == "join" -> {
                    if (segments.size != 2 || !inviteToken.matches(segments[1])) return null
                    val invite = "https://max.ru/join/${segments[1]}"
                    Content(Kind.Invite, invite, invite)
                }
                segments.size == 2 && lower == "u" -> Content(Kind.User, url, url)
                segments.size == 2 && lower == "stickerset" -> null
                segments.size == 2 -> {
                    val name = publicName(first) ?: return null
                    val messageId = messageId(segments[1]) ?: return null
                    Content(Kind.Post, url, "$name/${segments[1]}", baseUrl = "https://max.ru/$name", messageId = messageId)
                }
                lower == "c" && segments.size == 3 -> {
                    val chatId = segments[1].toLongOrNull() ?: return null
                    val messageId = messageId(segments[2]) ?: return null
                    Content(Kind.Post, url, "/c/$chatId/${segments[2]}", baseUrl = "https://max.ru/c/$chatId", messageId = messageId)
                }
                else -> null
            }
        }

        /** The address as it came when it was a web one, the QR's own text; a `komet://` form as `max.ru`. */
        private fun qrLink(input: String, canonical: String): String {
            val trimmed = input.trim()
            return if (trimmed.startsWith("https://", ignoreCase = true) || trimmed.startsWith("http://", ignoreCase = true)) {
                trimmed
            } else {
                canonical
            }
        }

        private fun canonical(input: String): URI? {
            var value = input.trim()
            if (value.isEmpty()) return null
            if (!value.contains("://")) {
                if (!Regex("^(?:www\\.)?max\\.ru(?:[/?#]|$)", RegexOption.IGNORE_CASE).containsMatchIn(value)) return null
                value = "https://$value"
            }
            val uri = runCatching { URI(value) }.getOrNull() ?: return null
            val scheme = uri.scheme?.lowercase() ?: return null
            val host = uri.host?.lowercase().orEmpty()
            return when (scheme) {
                "https", "http" -> uri.takeIf { host == "max.ru" || host == "www.max.ru" }
                "komet", "max" -> {
                    val head = uri.rawAuthority?.takeIf { it.isNotEmpty() && it.lowercase() != "max.ru" }
                    val path = listOfNotNull(head).plus(uri.rawPath.orEmpty().split('/').filter { it.isNotEmpty() })
                    if (path.isEmpty()) return null
                    if (path.first().equals("joincall", ignoreCase = true) && "//" in uri.rawPath.orEmpty()) return null
                    runCatching {
                        URI("https://max.ru/" + path.joinToString("/") + (uri.rawQuery?.let { "?$it" } ?: ""))
                    }.getOrNull()
                }
                else -> null
            }
        }

        private val token = Regex("^[A-Za-z0-9_-]{11}$")

        /** A post's id, written plainly or as the original's `MessageLinkToken`: 8 big-endian bytes in unpadded base64url. */
        @OptIn(ExperimentalEncodingApi::class)
        internal fun messageId(segment: String): Long? {
            segment.toLongOrNull()?.let { return it.takeIf { id -> id > 0 } }
            if (!token.matches(segment)) return null
            val bytes = runCatching { Base64.UrlSafe.decode("$segment=") }.getOrNull() ?: return null
            if (bytes.size != 8) return null
            val value = bytes.fold(0L) { acc, byte -> (acc shl 8) or (byte.toLong() and 0xff) }
            return value.takeIf { it != 0L }
        }

        /** The original's `MessageLinkToken.encode`. */
        @OptIn(ExperimentalEncodingApi::class)
        internal fun messageToken(messageId: Long): String? {
            if (messageId == 0L) return null
            val bytes = ByteArray(8) { i -> (messageId ushr (56 - 8 * i)).toByte() }
            return Base64.UrlSafe.encode(bytes).trimEnd('=')
        }

        /** The original's `messageUrl`: under the chat's public address, else `max.ru/c/<chat>/`. */
        fun messageUrl(chatId: Long, messageId: Long, publicLink: String?): String? {
            val token = messageToken(messageId) ?: return null
            val base = publicLink?.trim()?.trimEnd('/')?.ifEmpty { null } ?: "https://max.ru/c/$chatId"
            return "$base/$token"
        }

        private fun decoded(value: String?): String? =
            value?.let { runCatching { java.net.URLDecoder.decode(it, "UTF-8") }.getOrDefault(it) }?.trim()?.ifEmpty { null }

        private fun startPayload(params: Map<String, String>): String? =
            params["start"]?.let { java.net.URLDecoder.decode(it, "UTF-8") }?.trim()?.ifEmpty { null }

        internal fun isPublicName(name: String): Boolean = segment.matches(name) && name.lowercase() !in reserved

        private fun publicName(segment: String): String? = segment.removePrefix("@").takeIf(::isPublicName)

        private fun query(raw: String?): Map<String, String> = raw.orEmpty()
            .split('&')
            .filter { it.isNotEmpty() }
            .associate { pair ->
                val index = pair.indexOf('=')
                if (index < 0) pair to "" else pair.substring(0, index) to pair.substring(index + 1)
            }
    }
}
