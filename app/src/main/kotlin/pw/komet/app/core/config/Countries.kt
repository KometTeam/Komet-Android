package pw.komet.app.core.config

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class Country(
    val code: String,
    val en: String,
    val ru: String,
    val phoneCode: String,
    val phoneDigits: Int,
    val phoneMask: String,
    val phoneGroupSizes: List<Int>,
    val phoneGroupSeparators: List<String>,
    /**
     * Where numbers come in more than one length (a German mobile has 10 or 11 digits), the
     * shortest; [phoneDigits] is then the longest. Deviation: the original's table, which this
     * was extracted from, takes one length only and had some of them wrong — a Romanian mobile
     * could never be entered, a Caribbean number's mask counted its area code twice.
     */
    val phoneDigitsMin: Int? = null,
) {
    fun acceptsLength(length: Int): Boolean = length in (phoneDigitsMin ?: phoneDigits)..phoneDigits

    fun displayName(languageCode: String): String = if (languageCode == "ru") ru else en

    val phoneMaskHint: String get() = phoneMask.replace('#', '0')

    fun formatPhone(digits: String): String {
        val sb = StringBuilder()
        var idx = 0
        for (i in phoneGroupSizes.indices) {
            if (idx >= digits.length) break
            sb.append(phoneGroupSeparators[i])
            val take = minOf(phoneGroupSizes[i], digits.length - idx)
            sb.append(digits, idx, idx + take)
            idx += take
        }
        if (idx == digits.length &&
            digits.length == phoneDigits &&
            phoneGroupSeparators.size > phoneGroupSizes.size
        ) {
            sb.append(phoneGroupSeparators.last())
        }
        return sb.toString()
    }
}

object Countries {
    @Volatile
    private var cache: List<Country>? = null

    fun all(context: Context): List<Country> {
        cache?.let { return it }
        synchronized(this) {
            cache?.let { return it }
            val json = context.assets.open("countries.json").bufferedReader().use { it.readText() }
            val parsed = Json.decodeFromString<List<Country>>(json)
            cache = parsed
            return parsed
        }
    }

    fun byCode(context: Context, code: String): Country? =
        all(context).firstOrNull { it.code == code.uppercase() }

    fun default(context: Context): Country = byCode(context, "RU") ?: all(context).first()

    /**
     * The registration list the server dictates: [codes] mapped to local country
     * data (which carries the phone masks the server never sends), in server order,
     * with the detected [home] country pinned to the top. Falls back to the full
     * local catalogue when the handshake carried no country list.
     */
    fun registration(context: Context, codes: List<String>?, home: String?): List<Country> {
        val all = all(context)
        if (codes.isNullOrEmpty()) return all
        val byCode = all.associateBy { it.code }
        val ordered = codes.mapNotNull { byCode[it.uppercase()] }.toMutableList()
        if (ordered.isEmpty()) return all
        if (home != null) {
            val homeCountry = byCode[home.uppercase()]
            if (homeCountry != null && ordered.none { it.code == homeCountry.code }) {
                ordered.add(0, homeCountry)
            }
        }
        return ordered
    }
}
