package pw.komet.app.core.config

import java.io.InputStream
import java.io.ByteArrayOutputStream
import android.os.Build
import android.graphics.Typeface
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pw.komet.app.R
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder

/** A font of the list: [family] null is the system's; [metricScale] evens out the lower case's height. */
data class AppFont(val id: String, val label: String, val family: FontFamily?, val metricScale: Float = 1f) {
    val isSystem: Boolean get() = family == null
    val isCustom: Boolean get() = id.startsWith(AppFonts.CUSTOM_PREFIX)
}

/**
 * The original's `AppFonts` + `CustomFontService`: the system font, Inter and Unbounded built
 * in, and any family the user added — by its Google Fonts name or address, or from a file — kept
 * in `<files>/custom_fonts` and listed in prefs under the original's `app_custom_fonts`. Google
 * hands a TrueType file only to an old browser, so the CSS is asked for under the original's
 * Android 4.4 user agent.
 */
object AppFonts {
    const val SYSTEM = "system"
    const val CUSTOM_PREFIX = "g:"
    private const val PREFS = "komet_appearance"
    private const val CUSTOM_LIST = "app_custom_fonts"
    private const val USER_AGENT = "Mozilla/5.0 (Linux; U; Android 4.4.2; en-us) AppleWebKit/534.30 (KHTML, like Gecko) Version/4.0 Mobile Safari/534.30"

    val builtIn = listOf(
        AppFont(SYSTEM, "", null),
        AppFont("inter", "Inter", FontFamily(Font(R.font.inter)), 0.967f),
        AppFont("unbounded", "Unbounded", FontFamily(Font(R.font.unbounded)), 0.933f),
    )

    private val customFonts = HashMap<String, AppFont>()

    /** The families added, in the order they were; Compose state, so the list redraws. */
    var custom by mutableStateOf<List<String>>(emptyList())
        private set

    private lateinit var directory: File

    fun install(context: Context) {
        directory = File(context.filesDir, "custom_fonts")
        val names = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(CUSTOM_LIST, null)
            ?.split('\n')?.filter { it.isNotEmpty() }.orEmpty()
        names.forEach { register(it, fileFor(it)) }
        custom = names.filter { it in customFonts }
    }

    fun customId(family: String): String = CUSTOM_PREFIX + family

    fun resolve(id: String): AppFont =
        if (id.startsWith(CUSTOM_PREFIX)) customFonts[id.removePrefix(CUSTOM_PREFIX)] ?: builtIn.first()
        else builtIn.firstOrNull { it.id == id } ?: builtIn.first()

    /** The original's `familyFromInput`: a name, or a fonts.google.com specimen address. */
    fun familyFromInput(input: String): String? {
        var value = input.trim()
        if (value.isEmpty()) return null
        val uri = runCatching { URI(if ("://" in value) value else "https://$value") }.getOrNull()
        if (uri?.host?.contains("fonts.google.com") == true) {
            val segments = uri.path.orEmpty().split('/').filter { it.isNotEmpty() }
            val index = segments.indexOf("specimen")
            if (index != -1 && index + 1 < segments.size) value = segments[index + 1]
        }
        value = runCatching { URLDecoder.decode(value, "UTF-8") }.getOrDefault(value).replace('+', ' ').trim()
        return value.ifEmpty { null }
    }

    /** Downloads [family] from Google Fonts unless it is already here; the family on success. */
    suspend fun addFromGoogle(context: Context, family: String): String? = withContext(Dispatchers.IO) {
        val file = fileFor(family)
        val bytes = file.takeIf { it.exists() }?.readBytes()?.takeIf(FontFile::isFont)
            ?: download(family)?.also { downloaded ->
                directory.mkdirs()
                file.writeBytes(downloaded)
            }
            ?: return@withContext null
        if (!register(family, file, bytes)) return@withContext null
        persist(context, family)
        family
    }

    /** Takes a picked font file; its family on success, null when it is no font. */
    suspend fun addFromFile(context: Context, bytes: ByteArray, fileName: String): String? = withContext(Dispatchers.IO) {
        if (!FontFile.isFont(bytes)) return@withContext null
        val family = FontFile.familyName(bytes) ?: FontFile.familyFromFileName(fileName)
        val file = fileFor(family)
        directory.mkdirs()
        file.writeBytes(bytes)
        if (!register(family, file, bytes)) return@withContext null
        persist(context, family)
        family
    }

    suspend fun remove(context: Context, family: String) = withContext(Dispatchers.IO) {
        customFonts.remove(family)
        fileFor(family).delete()
        save(context, custom - family)
    }

    private fun register(family: String, file: File, known: ByteArray? = null): Boolean {
        if (!file.exists()) return false
        if (file.length() > MAX_FONT_BYTES) return false
        val bytes = known ?: runCatching { file.readBytes() }.getOrNull() ?: return false
        if (!FontFile.isFont(bytes) || !loads(file)) return false
        val fontFamily = runCatching { FontFamily(Font(file)) }.getOrNull() ?: return false
        customFonts[family] = AppFont(customId(family), family, fontFamily, FontFile.metricScale(bytes))
        return true
    }

    /**
     * The platform really reads it. A file that starts like a font but whose tables are broken
     * passed the header check, became the app's font, and the first text drawn at every start
     * threw — the app could not be opened again.
     */
    private fun loads(file: File): Boolean = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Typeface.Builder(file).build() != null
        } else {
            Typeface.createFromFile(file)
            true
        }
    }.getOrDefault(false)

    /** At most [MAX_FONT_BYTES] of [input], or null when there is more: a picked "font" may be anything. */
    fun readFont(input: InputStream): ByteArray? {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) return out.toByteArray()
            out.write(buffer, 0, read)
            if (out.size() > MAX_FONT_BYTES) return null
        }
    }

    private fun persist(context: Context, family: String) {
        if (family !in custom) save(context, custom + family)
    }

    private fun save(context: Context, list: List<String>) {
        custom = list
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putString(CUSTOM_LIST, list.joinToString("\n")) }
    }

    /** The original's `_fileFor`: unsafe characters become underscores, a hash keeps non-ASCII names apart. */
    private fun fileFor(family: String): File {
        val safe = family.replace(Regex("[^A-Za-z0-9_-]"), "_")
        val ascii = family.matches(Regex("^[A-Za-z0-9 _-]*$"))
        return File(directory, if (ascii) "$safe.ttf" else "${safe}_${stableHash(family)}.ttf")
    }

    private fun stableHash(value: String): String {
        var hash = 0x811c9dc5L
        for (unit in value) hash = ((hash xor unit.code.toLong()) * 0x01000193L) and 0xffffffffL
        return hash.toString(16).padStart(8, '0')
    }

    private fun download(family: String): ByteArray? {
        val encoded = URLEncoder.encode(family, "UTF-8")
        val variants = listOf(
            "https://fonts.googleapis.com/css2?family=$encoded",
            "https://fonts.googleapis.com/css2?family=$encoded:wght@400",
            "https://fonts.googleapis.com/css2?family=$encoded:wght@100..900",
        )
        val urlPattern = Regex("url\\((https://[^)]+)\\)")
        for (variant in variants) {
            val css = fetch(variant)?.toString(Charsets.UTF_8) ?: continue
            for (match in urlPattern.findAll(css)) {
                val bytes = fetch(match.groupValues[1]) ?: continue
                if (FontFile.isFont(bytes)) return bytes
            }
        }
        return null
    }

    private fun fetch(address: String): ByteArray? = runCatching {
        val connection = URL(address).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            connection.setRequestProperty("User-Agent", USER_AGENT)
            if (connection.responseCode != HttpURLConnection.HTTP_OK) return@runCatching null
            connection.inputStream.use(::readFont)
        } finally {
            connection.disconnect()
        }
    }.getOrNull()
}

private const val MAX_FONT_BYTES = 30 * 1024 * 1024
