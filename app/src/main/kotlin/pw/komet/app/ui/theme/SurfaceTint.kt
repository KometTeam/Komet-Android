package pw.komet.app.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import com.materialkolor.hct.Hct
import com.materialkolor.palettes.TonalPalette
import kotlin.math.min

/**
 * "Background tint" (deviation, the owner's: the original's surfaces stay near grey): the
 * backgrounds, cards and bars are taken from a tonal palette of the accent's own hue — the
 * Monet-style themes of Telegram's forks — as far as [strength] says, 0 keeping the usual
 * scheme and 1 the full tint. Tones follow Material's surface roles, a little apart so the
 * cards still stand off the background, and kept off the accent containers' tone 90 in a light
 * scheme — a bar of tone 90 swallowed the avatar circles and own bubbles drawn on it; a dark scheme takes less chroma, as its near-black
 * surfaces would otherwise read as muddy colour.
 */
object SurfaceTint {
    const val MAX_CHROMA = 28.0
    private const val DARK_CHROMA_SHARE = 0.55

    private class Tones(
        val surface: Int,
        val dim: Int,
        val bright: Int,
        val lowest: Int,
        val low: Int,
        val container: Int,
        val high: Int,
        val highest: Int,
        val variant: Int,
    )

    private val LightTones = Tones(surface = 96, dim = 87, bright = 98, lowest = 99, low = 95, container = 94, high = 93, highest = 85, variant = 86)
    private val DarkTones = Tones(surface = 7, dim = 7, bright = 22, lowest = 4, low = 10, container = 12, high = 16, highest = 21, variant = 26)

    private data class Cached(val primary: Color, val dark: Boolean, val colors: Tones)
    @Volatile private var last: Cached? = null

    // Only the blend amount changes as the tint slider moves. All target tones stay fixed.
    private fun colors(primary: Color, dark: Boolean): Tones {
        last?.let { if (it.primary == primary && it.dark == dark) return it.colors }
        val accent = Hct.fromInt(primary.toArgb())
        val chroma = min(accent.chroma, MAX_CHROMA) * if (dark) DARK_CHROMA_SHARE else 1.0
        val palette = TonalPalette.fromHueAndChroma(accent.hue, chroma)
        val tones = if (dark) DarkTones else LightTones
        val colors = Tones(
            palette.tone(tones.surface), palette.tone(tones.dim), palette.tone(tones.bright),
            palette.tone(tones.lowest), palette.tone(tones.low), palette.tone(tones.container),
            palette.tone(tones.high), palette.tone(tones.highest), palette.tone(tones.variant),
        )
        last = Cached(primary, dark, colors)
        return colors
    }

    fun apply(scheme: ColorScheme, dark: Boolean, strength: Float): ColorScheme {
        if (strength <= 0f) return scheme
        val tones = colors(scheme.primary, dark)
        val amount = strength.coerceIn(0f, 1f)
        fun tinted(current: Color, argb: Int) = lerp(current, Color(argb), amount)
        return scheme.copy(
            background = tinted(scheme.background, tones.surface),
            surface = tinted(scheme.surface, tones.surface),
            surfaceDim = tinted(scheme.surfaceDim, tones.dim),
            surfaceBright = tinted(scheme.surfaceBright, tones.bright),
            surfaceContainerLowest = tinted(scheme.surfaceContainerLowest, tones.lowest),
            surfaceContainerLow = tinted(scheme.surfaceContainerLow, tones.low),
            surfaceContainer = tinted(scheme.surfaceContainer, tones.container),
            surfaceContainerHigh = tinted(scheme.surfaceContainerHigh, tones.high),
            surfaceContainerHighest = tinted(scheme.surfaceContainerHighest, tones.highest),
            surfaceVariant = tinted(scheme.surfaceVariant, tones.variant),
        )
    }
}
