package pw.komet.app.ui.theme

import android.graphics.Color as AndroidColor
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.materialkolor.PaletteStyle
import com.materialkolor.contrast.Contrast
import com.materialkolor.dynamiccolor.DynamicColor
import com.materialkolor.dynamiccolor.MaterialDynamicColors
import com.materialkolor.dynamicColorScheme
import com.materialkolor.hct.Hct
import com.materialkolor.ktx.toDynamicScheme
import com.materialkolor.palettes.TonalPalette

/**
 * The original's `accentSchemeFromSeed`: the scheme of the chosen colour's hue at full
 * brightness — monochrome for a grey one — and then, the darker the chosen colour, the
 * deeper its accents and containers are taken towards fixed tone floors, each foreground
 * kept readable against its fill.
 */
object AccentScheme {
    const val MIN_BRIGHTNESS = 0.2f
    private const val ACHROMATIC_CHROMA = 10.0
    private const val ACCENT_CONTRAST = 7.0
    private const val CONTAINER_CONTRAST = 4.5

    private data class Cached(val seed: Color, val dark: Boolean, val scheme: ColorScheme)

    @Volatile private var last: Cached? = null

    // The picker calculates on a worker; committing its preview can reuse the same palette.
    fun of(seed: Color, dark: Boolean): ColorScheme {
        last?.let { if (it.seed == seed && it.dark == dark) return it.scheme }
        return create(seed, dark).also { last = Cached(seed, dark, it) }
    }

    private fun create(seed: Color, dark: Boolean): ColorScheme {
        val hueSource = withValue(seed, 1f)
        val style = if (isAchromatic(hueSource)) PaletteStyle.Monochrome else PaletteStyle.TonalSpot
        val base = dynamicColorScheme(seedColor = hueSource, isDark = dark, isAmoled = false, style = style)
        val depth = depth(seed)
        if (depth == 0f) return base
        val scheme = hueSource.toDynamicScheme(dark, style)
        val colors = MaterialDynamicColors()
        val accentFloor = if (dark) 65.0 else 20.0
        val containerFloor = if (dark) 15.0 else 60.0

        fun deepen(palette: TonalPalette, fill: DynamicColor, onFill: DynamicColor, floor: Double, contrast: Double): Pair<Color, Color> {
            val fillTone = fill.getTone(scheme)
            val tone = if (fillTone > floor) fillTone - (fillTone - floor) * depth else fillTone
            val onTone = onFill.getTone(scheme)
            val readable = if (Contrast.ratioOfTones(onTone, tone) >= contrast) onTone else DynamicColor.foregroundTone(tone, contrast)
            return Color(palette.getHct(tone).toInt()) to Color(palette.getHct(readable).toInt())
        }

        val primary = deepen(scheme.primaryPalette, colors.primary(), colors.onPrimary(), accentFloor, ACCENT_CONTRAST)
        val primaryContainer = deepen(scheme.primaryPalette, colors.primaryContainer(), colors.onPrimaryContainer(), containerFloor, CONTAINER_CONTRAST)
        val secondary = deepen(scheme.secondaryPalette, colors.secondary(), colors.onSecondary(), accentFloor, ACCENT_CONTRAST)
        val secondaryContainer = deepen(scheme.secondaryPalette, colors.secondaryContainer(), colors.onSecondaryContainer(), containerFloor, CONTAINER_CONTRAST)
        val tertiary = deepen(scheme.tertiaryPalette, colors.tertiary(), colors.onTertiary(), accentFloor, ACCENT_CONTRAST)
        val tertiaryContainer = deepen(scheme.tertiaryPalette, colors.tertiaryContainer(), colors.onTertiaryContainer(), containerFloor, CONTAINER_CONTRAST)
        return base.copy(
            primary = primary.first,
            onPrimary = primary.second,
            primaryContainer = primaryContainer.first,
            onPrimaryContainer = primaryContainer.second,
            secondary = secondary.first,
            onSecondary = secondary.second,
            secondaryContainer = secondaryContainer.first,
            onSecondaryContainer = secondaryContainer.second,
            tertiary = tertiary.first,
            onTertiary = tertiary.second,
            tertiaryContainer = tertiaryContainer.first,
            onTertiaryContainer = tertiaryContainer.second,
            surfaceTint = primary.first,
        )
    }

    /** 0 for a colour at full brightness, 1 at the darkest the wheel offers. */
    fun depth(seed: Color): Float = ((1f - hsv(seed)[2]) / (1f - MIN_BRIGHTNESS)).coerceIn(0f, 1f)

    private fun isAchromatic(color: Color): Boolean = Hct.fromInt(color.toArgb()).chroma < ACHROMATIC_CHROMA

    private fun hsv(color: Color): FloatArray = FloatArray(3).also { AndroidColor.colorToHSV(color.toArgb(), it) }

    private fun withValue(color: Color, value: Float): Color {
        val hsv = hsv(color)
        hsv[2] = value
        return Color(AndroidColor.HSVToColor(hsv))
    }
}
