package pw.komet.app.data.media.edit

/**
 * The six sliders of the adjust editor, a port of the original's `ColorAdjust`.
 *
 * What they mean is one 4x5 colour matrix in 0..255 space, which the editor hands to Compose
 * and the baker to Android — the same two renderers the crop step already builds its own
 * matrix for. The numbers stay plain, so the order the sliders compose in is testable without
 * a screen.
 */
data class ColorAdjust(
    val enhance: Float = 0f,
    val exposure: Float = 0f,
    val contrast: Float = 0f,
    val saturation: Float = 0f,
    val warmth: Float = 0f,
    val vignette: Float = 0f,
) {
    val pristine: Boolean
        get() = colorPristine && vignette == 0f

    val colorPristine: Boolean
        get() = enhance == 0f && exposure == 0f && contrast == 0f && saturation == 0f && warmth == 0f

    /** The darkness the vignette reaches at the corners, as the original's gradient does. */
    val vignetteAlpha: Float
        get() = (vignette * 0.6f).coerceIn(0f, 1f)

    fun matrix(): FloatArray {
        var m = identityMatrix()
        m = mulMatrix(brightnessMatrix(1f + exposure), m)
        m = mulMatrix(contrastMatrix(1f + contrast), m)
        m = mulMatrix(saturationMatrix(1f + saturation), m)
        m = mulMatrix(warmthMatrix(warmth), m)
        if (enhance > 0f) {
            m = mulMatrix(contrastMatrix(1f + enhance * 0.35f), m)
            m = mulMatrix(saturationMatrix(1f + enhance * 0.4f), m)
            m = mulMatrix(brightnessMatrix(1f + enhance * 0.05f), m)
        }
        return m
    }

    companion object {
        const val VIGNETTE_RADIUS = 0.9f
        const val VIGNETTE_START = 0.5f
    }
}

internal fun identityMatrix() = floatArrayOf(
    1f, 0f, 0f, 0f, 0f,
    0f, 1f, 0f, 0f, 0f,
    0f, 0f, 1f, 0f, 0f,
    0f, 0f, 0f, 1f, 0f,
)

internal fun brightnessMatrix(f: Float) = floatArrayOf(
    f, 0f, 0f, 0f, 0f,
    0f, f, 0f, 0f, 0f,
    0f, 0f, f, 0f, 0f,
    0f, 0f, 0f, 1f, 0f,
)

internal fun contrastMatrix(c: Float): FloatArray {
    val t = 127.5f * (1f - c)
    return floatArrayOf(
        c, 0f, 0f, 0f, t,
        0f, c, 0f, 0f, t,
        0f, 0f, c, 0f, t,
        0f, 0f, 0f, 1f, 0f,
    )
}

internal fun saturationMatrix(s: Float): FloatArray {
    val i = 1f - s
    return floatArrayOf(
        LUMA_R * i + s, LUMA_G * i, LUMA_B * i, 0f, 0f,
        LUMA_R * i, LUMA_G * i + s, LUMA_B * i, 0f, 0f,
        LUMA_R * i, LUMA_G * i, LUMA_B * i + s, 0f, 0f,
        0f, 0f, 0f, 1f, 0f,
    )
}

/** Warmth is the original's: red up and blue down by the same offset, in 0..255 space. */
internal fun warmthMatrix(w: Float): FloatArray {
    val o = w * 25f
    return floatArrayOf(
        1f, 0f, 0f, 0f, o,
        0f, 1f, 0f, 0f, 0f,
        0f, 0f, 1f, 0f, -o,
        0f, 0f, 0f, 1f, 0f,
    )
}

internal fun mulMatrix(a: FloatArray, b: FloatArray): FloatArray {
    fun at(m: FloatArray, row: Int, column: Int): Float =
        if (row < 4) m[row * 5 + column] else if (column == 4) 1f else 0f

    val out = FloatArray(20)
    for (row in 0 until 4) {
        for (column in 0 until 5) {
            var sum = 0f
            for (k in 0 until 5) sum += at(a, row, k) * at(b, k, column)
            out[row * 5 + column] = sum
        }
    }
    return out
}

private const val LUMA_R = 0.2126f
private const val LUMA_G = 0.7152f
private const val LUMA_B = 0.0722f

/**
 * The matrix over pixels rather than over a renderer: the bake works on the bytes it is about
 * to write, so nothing beyond this file has to know the 0..255 convention the matrix carries.
 */
fun applyColorMatrix(pixels: IntArray, matrix: FloatArray, from: Int = 0, count: Int = pixels.size) {
    for (index in from until from + count) {
        val pixel = pixels[index]
        val r = ((pixel shr 16) and 0xFF).toFloat()
        val g = ((pixel shr 8) and 0xFF).toFloat()
        val b = (pixel and 0xFF).toFloat()
        val a = ((pixel ushr 24) and 0xFF).toFloat()
        val red = (matrix[0] * r + matrix[1] * g + matrix[2] * b + matrix[3] * a + matrix[4]).toInt()
        val green = (matrix[5] * r + matrix[6] * g + matrix[7] * b + matrix[8] * a + matrix[9]).toInt()
        val blue = (matrix[10] * r + matrix[11] * g + matrix[12] * b + matrix[13] * a + matrix[14]).toInt()
        val alpha = (matrix[15] * r + matrix[16] * g + matrix[17] * b + matrix[18] * a + matrix[19]).toInt()
        pixels[index] = (alpha.coerceIn(0, 255) shl 24) or
            (red.coerceIn(0, 255) shl 16) or
            (green.coerceIn(0, 255) shl 8) or
            blue.coerceIn(0, 255)
    }
}
