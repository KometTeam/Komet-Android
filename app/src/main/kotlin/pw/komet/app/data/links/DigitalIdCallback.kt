package pw.komet.app.data.links

import java.net.URI
import java.net.URISyntaxException
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import kotlin.io.encoding.Base64

class DigitalIdCallback private constructor(
    val url: String,
    private val uid: Long?,
    private val valid: Boolean,
    private val hasPhotoFields: Boolean,
) {
    fun accepts(accountId: Long): Boolean = valid && accountId > 0 && (uid == null || uid == accountId)

    internal fun withPhoto(digitalId: String, userId: Long, photo: ByteArray): String? {
        if (hasPhotoFields || digitalId.isBlank() || userId <= 0 || photo.isEmpty()) return null
        if (url.length + digitalId.length > MAX_BYTES || photo.size > MAX_BYTES / 4 * 3) return null
        val fields = "&digitalId=${encode(digitalId)}&oid=$userId&photo=${encode(Base64.Default.encode(photo))}"
        val end = url.indexOf('#').takeIf { it >= 0 } ?: url.length
        return url.replaceRange(end, end, fields).takeIf(::fits)
    }

    companion object {
        private const val MAX_BYTES = 256 * 1024

        fun parse(raw: String): DigitalIdCallback? {
            val queryStart = raw.indexOf('?')
            if (queryStart < 0) return null
            val end = raw.indexOf('#').takeIf { it >= 0 } ?: raw.length
            if (end <= queryStart) return null
            val uri = parseUri(raw)
            val origin = uri ?: parseUri(raw.substring(0, queryStart + 1)) ?: return null
            when (origin.scheme?.lowercase()) {
                "https" -> if (!origin.rawAuthority.equals("max.ru", ignoreCase = true)) return null
                "max", "komet" -> if (!raw.startsWith("//", origin.scheme.length + 1)) return null
                else -> return null
            }

            var callback = false
            var markerCount = 0
            var uid: Long? = null
            var valid = uri != null
            var hasPhotoFields = false
            for (pair in raw.substring(queryStart + 1, end).splitToSequence('&')) {
                when (decode(pair.substringBefore('='))) {
                    "externalCallback" -> {
                        markerCount++
                        if (decode(pair.substringAfter('=', "")) == "1") callback = true
                    }
                    "uid" -> {
                        val value = decode(pair.substringAfter('=', ""))
                        val id = value?.takeIf { it.all { c -> c in '0'..'9' } }?.toLongOrNull()
                        if (uid != null || id == null || id <= 0) valid = false
                        uid = id
                    }
                    "digitalId", "oid", "photo" -> hasPhotoFields = true
                }
            }
            if (!callback) return null
            return DigitalIdCallback(raw, uid, valid && markerCount == 1 && fits(raw), hasPhotoFields)
        }

        private fun parseUri(url: String): URI? = try {
            URI(url)
        } catch (_: URISyntaxException) {
            null
        }

        private fun fits(url: String) = url.length <= MAX_BYTES && url.toByteArray().size <= MAX_BYTES

        private fun decode(value: String): String? = try {
            URLDecoder.decode(value, "UTF-8")
        } catch (_: IllegalArgumentException) {
            null
        }

        private fun encode(value: String) = URLEncoder.encode(value, "UTF-8").replace("+", "%20")
    }
}

class DigitalIdCallbackHistory {
    private val claims = mutableMapOf<String, Long>()

    @Synchronized
    fun claim(url: String, nowMillis: Long): Boolean {
        val key = Base64.Default.encode(MessageDigest.getInstance("SHA-256").digest(url.toByteArray()))
        claims.entries.removeAll { nowMillis - it.value >= 60_000L }
        if (key in claims || claims.size >= 64) return false
        claims[key] = nowMillis
        return true
    }
}
