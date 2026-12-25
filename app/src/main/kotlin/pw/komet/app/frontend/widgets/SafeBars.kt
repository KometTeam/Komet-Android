package pw.komet.app.frontend.widgets

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed

/**
 * The bars and the camera cutout together, without the keyboard: what a full-screen window laid
 * out under the cutout (`fillScreen`, the viewer) must keep its controls clear of. Sideways, the
 * cutout and the navigation bar sit at the sides, which the bars' top and bottom alone miss.
 */
val WindowInsets.Companion.safeBars: WindowInsets
    @Composable get() = systemBars.union(displayCutout)

fun Modifier.safeBarsPadding(): Modifier = composedSafeBars(null)

fun Modifier.safeBarsPadding(sides: WindowInsetsSides): Modifier = composedSafeBars(sides)

private fun Modifier.composedSafeBars(sides: WindowInsetsSides?): Modifier = composed {
    val insets = WindowInsets.safeBars
    windowInsetsPadding(if (sides == null) insets else insets.only(sides))
}
