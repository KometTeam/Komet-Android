package pw.komet.app.ui.theme

import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import com.materialkolor.rememberDynamicColorScheme
import kotlinx.coroutines.delay
import androidx.compose.material3.Typography
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Density
import pw.komet.app.core.config.AppFonts
import pw.komet.app.core.config.AppThemeMode
import pw.komet.app.core.config.AppearanceConfig
import pw.komet.app.core.config.ThemeConfig
import java.util.Calendar

private val FallbackSeed = Color(0xFFC1C4FF)

/** Shared by the visible editor, navigation bar and window background while choosing a tint. */
internal val LocalSurfaceTintPreview = staticCompositionLocalOf<State<ColorScheme>?> { null }

@Composable
internal fun SurfaceTintPreviewTheme(visible: Boolean, content: @Composable () -> Unit) {
    val scheme = if (visible) LocalSurfaceTintPreview.current?.value else null
    MaterialTheme(colorScheme = scheme ?: MaterialTheme.colorScheme, content = content)
}

private fun Color.blendOver(base: Color, alpha: Float): Color =
    copy(alpha = alpha).compositeOver(base)

private fun adjustLightScheme(base: ColorScheme): ColorScheme = base.copy(
    surface = base.primary.blendOver(Color(0xFFF5F5FA), 0.06f),
    surfaceContainerHigh = base.primary.blendOver(Color(0xFFEAEAF2), 0.08f),
    surfaceContainerHighest = base.primary.blendOver(Color(0xFFDEDEE8), 0.11f),
)

private fun adjustDarkScheme(base: ColorScheme, amoled: Boolean): ColorScheme {
    if (amoled) {
        return base.copy(
            surface = Color.Black,
            surfaceContainerLowest = Color.Black,
            surfaceContainerLow = Color(0xFF080808),
            surfaceContainer = Color(0xFF101010),
            surfaceContainerHigh = Color(0xFF161616),
            surfaceContainerHighest = Color(0xFF1C1C1C),
        )
    }
    return base.copy(
        surface = base.primary.blendOver(Color(0xFF0D0D14), 0.05f),
        surfaceContainerHigh = base.primary.blendOver(Color(0xFF1A1A26), 0.08f),
        surfaceContainerHighest = base.primary.blendOver(Color(0xFF262636), 0.12f),
    )
}

/**
 * The bars' icons follow the app's own theme, not the system's: `enableEdgeToEdge` alone reads the
 * system's night mode, and the app set dark under a light system wore dark icons on its dark bars.
 * Run only when the theme changes, so a screen that turns the icons for a while (the profile's
 * photo, the lock) is not overridden meanwhile. The scrims are AndroidX's defaults.
 */
private fun ComponentActivity.followTheme(dark: Boolean) {
    enableEdgeToEdge(
        statusBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT) { dark },
        navigationBarStyle = SystemBarStyle.auto(LightNavScrim, DarkNavScrim) { dark },
    )
}

private val LightNavScrim = android.graphics.Color.argb(0xe6, 0xFF, 0xFF, 0xFF)
private val DarkNavScrim = android.graphics.Color.argb(0x80, 0x1b, 0x1b, 0x1b)

private tailrec fun Context.activity(): ComponentActivity? = when (this) {
    is ComponentActivity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}

/** Komet's surface blends over [base], then the chosen background tint; AMOLED keeps its black. */
fun finishScheme(base: ColorScheme, dark: Boolean, amoled: Boolean, tint: Float): ColorScheme {
    val surfaces = if (dark) adjustDarkScheme(base, amoled) else adjustLightScheme(base)
    return if (dark && amoled) surfaces else SurfaceTint.apply(surfaces, dark, tint)
}

@Composable
private fun effectiveDark(): Boolean {
    val systemDark = isSystemInDarkTheme()
    return when (ThemeConfig.mode) {
        AppThemeMode.System -> systemDark
        AppThemeMode.Light -> false
        AppThemeMode.Dark -> true
        AppThemeMode.Schedule -> {
            val schedule = ThemeConfig.schedule
            val dark by produceState(initialValue = schedule.isDarkAt(nowMinutes()), schedule) {
                while (true) {
                    value = schedule.isDarkAt(nowMinutes())
                    delay(30_000)
                }
            }
            dark
        }
    }
}

private fun nowMinutes(): Int {
    val cal = Calendar.getInstance()
    return cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
}

@Composable
fun KometTheme(
    content: @Composable () -> Unit,
) {
    val darkTheme = effectiveDark()
    val context = LocalContext.current
    LaunchedEffect(darkTheme) { context.activity()?.followTheme(darkTheme) }
    val amoled = ThemeConfig.amoled
    val accent = AppearanceConfig.accent
    val base = when {
        accent != null -> remember(accent, darkTheme) { AccentScheme.of(accent, darkTheme) }
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> remember(context, LocalConfiguration.current, darkTheme) {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        else -> rememberDynamicColorScheme(seedColor = FallbackSeed, isDark = darkTheme, isAmoled = false)
    }
    val scheme = remember(base, darkTheme, amoled) {
        derivedStateOf { finishScheme(base, darkTheme, amoled, AppearanceConfig.surfaceTint) }
    }
    val preview = remember(base, darkTheme, amoled, scheme) {
        derivedStateOf {
            val tint = AppearanceConfig.visibleSurfaceTint
            if (tint == AppearanceConfig.surfaceTint) scheme.value else finishScheme(base, darkTheme, amoled, tint)
        }
    }
    val font = AppFonts.resolve(AppearanceConfig.fontId)
    val typography = remember(font.family) { typographyFor(font.family) }
    val density = LocalDensity.current
    val scale = AppearanceConfig.fontScale * font.metricScale
    val scaledDensity = remember(density, scale) { Density(density.density, density.fontScale * scale) }
    MaterialTheme(colorScheme = scheme.value, typography = typography) {
        CompositionLocalProvider(LocalDensity provides scaledDensity, LocalSurfaceTintPreview provides preview, content = content)
    }
}

/** The app's text in the chosen family; the system font keeps Material's own. */
private fun typographyFor(family: FontFamily?): Typography {
    val base = Typography()
    if (family == null) return base
    fun TextStyle.inFamily() = copy(fontFamily = family)
    return base.copy(
        displayLarge = base.displayLarge.inFamily(),
        displayMedium = base.displayMedium.inFamily(),
        displaySmall = base.displaySmall.inFamily(),
        headlineLarge = base.headlineLarge.inFamily(),
        headlineMedium = base.headlineMedium.inFamily(),
        headlineSmall = base.headlineSmall.inFamily(),
        titleLarge = base.titleLarge.inFamily(),
        titleMedium = base.titleMedium.inFamily(),
        titleSmall = base.titleSmall.inFamily(),
        bodyLarge = base.bodyLarge.inFamily(),
        bodyMedium = base.bodyMedium.inFamily(),
        bodySmall = base.bodySmall.inFamily(),
        labelLarge = base.labelLarge.inFamily(),
        labelMedium = base.labelMedium.inFamily(),
        labelSmall = base.labelSmall.inFamily(),
    )
}
