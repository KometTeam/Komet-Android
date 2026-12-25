package pw.komet.app.core.config

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * What the app needs to know about a font file, read straight from its tables as the
 * original's `FontFileInfo` and `FontMetrics` do: whether it is one at all, its family name,
 * and how much to scale it so its lower case stands as tall as the default font's.
 */
object FontFile {
    private const val COLLECTION = 0x74746366
    private const val REFERENCE_X_HEIGHT = 0.528f
    private const val MIN_SCALE = 0.85f
    private const val MAX_SCALE = 1.15f

    /** TrueType, OpenType or a collection. */
    fun isFont(bytes: ByteArray): Boolean {
        if (bytes.size < 4) return false
        val tag = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN).int
        return tag == 0x00010000 || tag == 0x4F54544F || tag == 0x74727565 || tag == COLLECTION
    }

    /** The typographic family name, else the family name; the US English one when there is a choice. */
    fun familyName(bytes: ByteArray): String? = runCatching {
        val data = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
        val fontOffset = if (data.getInt(0) == COLLECTION) data.getInt(12) else 0
        val table = tableOffset(bytes, data, fontOffset, "name") ?: return null
        pickName(bytes, data, table, 16) ?: pickName(bytes, data, table, 1)
    }.getOrNull()

    /** A name made from the file's when the font names none: weights and "Variable" dropped. */
    fun familyFromFileName(fileName: String): String {
        val base = fileName.substringAfterLast('/').substringAfterLast('\\')
        val stem = base.substringBeforeLast('.', base).ifEmpty { base }
        val cleaned = stem
            .replace(Regex("[-_ ]?(Regular|Bold|Italic|Medium|Light|Thin|Black|SemiBold|ExtraBold|ExtraLight|VariableFont.*|Variable)$", RegexOption.IGNORE_CASE), "")
            .replace(Regex("[_-]+"), " ")
            .trim()
        return cleaned.ifEmpty { stem }
    }

    /** The original's `scaleForXHeight`: the default font's x-height over this one's, at most 15 % either way. */
    fun metricScale(bytes: ByteArray): Float {
        val ratio = xHeightRatio(bytes) ?: return 1f
        if (ratio <= 0f) return 1f
        return (REFERENCE_X_HEIGHT / ratio).coerceIn(MIN_SCALE, MAX_SCALE)
    }

    fun xHeightRatio(bytes: ByteArray): Float? = runCatching {
        if (bytes.size < 12) return null
        val data = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
        if (data.getInt(0) == COLLECTION) return null
        val head = tableOffset(bytes, data, 0, "head") ?: return null
        val os2 = tableOffset(bytes, data, 0, "OS/2") ?: return null
        if (head + 20 > bytes.size || os2 + 88 > bytes.size) return null
        val unitsPerEm = data.getShort(head + 18).toInt() and 0xFFFF
        if (unitsPerEm == 0) return null
        if ((data.getShort(os2).toInt() and 0xFFFF) < 2) return null
        val xHeight = data.getShort(os2 + 86).toInt()
        if (xHeight <= 0) return null
        xHeight.toFloat() / unitsPerEm
    }.getOrNull()

    private fun tableOffset(bytes: ByteArray, data: ByteBuffer, fontOffset: Int, tag: String): Int? {
        val count = data.getShort(fontOffset + 4).toInt() and 0xFFFF
        for (i in 0 until count) {
            val record = fontOffset + 12 + i * 16
            if (record + 16 > bytes.size) return null
            if (String(bytes, record, 4, Charsets.ISO_8859_1) == tag) return data.getInt(record + 8)
        }
        return null
    }

    private fun pickName(bytes: ByteArray, data: ByteBuffer, table: Int, nameId: Int): String? {
        val count = data.getShort(table + 2).toInt() and 0xFFFF
        val storage = table + (data.getShort(table + 4).toInt() and 0xFFFF)
        var fallback: String? = null
        for (i in 0 until count) {
            val record = table + 6 + i * 12
            if (record + 12 > bytes.size) break
            if ((data.getShort(record + 6).toInt() and 0xFFFF) != nameId) continue
            val platform = data.getShort(record).toInt() and 0xFFFF
            val language = data.getShort(record + 4).toInt() and 0xFFFF
            val length = data.getShort(record + 8).toInt() and 0xFFFF
            val start = storage + (data.getShort(record + 10).toInt() and 0xFFFF)
            if (start + length > bytes.size) continue
            val value = when (platform) {
                0, 3 -> String(bytes, start, length, Charsets.UTF_16BE)
                1 -> String(bytes, start, length, Charsets.ISO_8859_1)
                else -> null
            }?.trim()
            if (value.isNullOrEmpty()) continue
            if (platform == 3 && language == 0x0409) return value
            if (fallback == null) fallback = value
        }
        return fallback
    }
}
