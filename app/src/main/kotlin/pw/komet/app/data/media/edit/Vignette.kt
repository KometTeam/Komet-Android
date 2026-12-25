package pw.komet.app.data.media.edit

import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import kotlin.math.min

/**
 * The vignette as the bakes draw it — clear to half the radius, then darkening to the
 * adjust's alpha at 0.9 of the short side — or null when there is none.
 */
fun vignettePaint(adjust: ColorAdjust, width: Float, height: Float): Paint? {
    if (adjust.vignette <= 0f || width <= 0f || height <= 0f) return null
    val alpha = (adjust.vignetteAlpha * 255f).toInt().coerceIn(0, 255)
    return Paint().apply {
        shader = RadialGradient(
            width / 2f,
            height / 2f,
            (ColorAdjust.VIGNETTE_RADIUS * min(width, height)).coerceAtLeast(1f),
            intArrayOf(0, alpha shl 24),
            floatArrayOf(ColorAdjust.VIGNETTE_START, 1f),
            Shader.TileMode.CLAMP,
        )
    }
}
