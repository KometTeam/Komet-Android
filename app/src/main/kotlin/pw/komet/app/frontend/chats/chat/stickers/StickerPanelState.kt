package pw.komet.app.frontend.chats.chat.stickers

import android.content.Context
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseOutCubic
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.runtime.remember
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Where the sticker panel stands, the original's `StickerPanelController`: it takes the
 * keyboard's place, so the bottom of the composer is always the larger of the keyboard and the
 * visible panel and the field never jumps. Opened over an open keyboard it is there at once in
 * the keyboard's full height and the keyboard drops away over it; opened with none it rises
 * over 240 ms. Typing takes it away only once the keyboard has risen over it (or after a
 * second), so the field does not dip in between.
 *
 * Heights are pixels, measured from the bottom of the screen like the keyboard's inset; the
 * panel pads its own content above the navigation bar.
 */
@Stable
class StickerPanelState(private val scope: CoroutineScope, private val context: Context) {
    var shown by mutableStateOf(false)
        private set

    val reveal = Animatable(0f)

    /** Grows from 0 to 1 while the search field is open: the panel then takes the screen. */
    val expand = Animatable(0f)

    var heightPx by mutableFloatStateOf(KeyboardHeight.of(context).takeIf { it > 0f } ?: FALLBACK_DP * density())
        private set

    private var baseHeightPx = heightPx

    /** The tallest the panel may grow: the screen less the status bar and 160 dp. */
    var maxHeightPx by mutableFloatStateOf(heightPx)

    var searching by mutableStateOf(false)
        private set

    private val modePrefs = context.getSharedPreferences(MODE_PREFS, Context.MODE_PRIVATE)

    /** Emoji or stickers, kept between launches as the original keeps `komet_panel_mode`. */
    var emojiMode by mutableStateOf(modePrefs.getInt(MODE_KEY, MODE_STICKERS) == MODE_EMOJI)
        private set

    fun chooseMode(emoji: Boolean) {
        if (emojiMode == emoji) return
        searchOpened(false)
        emojiMode = emoji
        modePrefs.edit().putInt(MODE_KEY, if (emoji) MODE_EMOJI else MODE_STICKERS).apply()
    }

    private var yielding = false
    private var yieldTimeout: Job? = null

    fun currentHeight(): Float {
        val upper = max(maxHeightPx, heightPx)
        return heightPx + (upper - heightPx) * EaseOutCubic.transform(expand.value)
    }

    fun visibleHeight(): Float = currentHeight() * EaseOutCubic.transform(reveal.value.coerceIn(0f, 1f))

    /** The keyboard was up: the panel stands in its full height at once. */
    fun showInPlaceOfKeyboard(keyboardPx: Float) {
        setBase(keyboardPx)
        shown = true
        scope.launch { reveal.snapTo(1f) }
    }

    /** No keyboard: the panel rises from the bottom at the height the keyboard had last time. */
    fun show() {
        KeyboardHeight.of(context).takeIf { it > 0f }?.let(::setBase)
        shown = true
        scope.launch { reveal.animateTo(1f, tween(SHOW_MILLIS)) }
    }

    fun hide() {
        stopYielding()
        searchOpened(false)
        shown = false
        scope.launch { reveal.animateTo(0f, tween(HIDE_MILLIS)) }
    }

    /** Typing began: the panel holds until the keyboard stands over it. */
    fun yieldToKeyboard() {
        if (!shown) return
        searchOpened(false)
        if (yielding) return
        yielding = true
        yieldTimeout = scope.launch {
            delay(KEYBOARD_WAIT_MILLIS)
            hide()
        }
    }

    /** Fed with every keyboard inset; also remembers a settled keyboard's height for next time. */
    fun keyboardChanged(imePx: Float) {
        if (yielding && imePx > 0f && imePx >= visibleHeight() - 1f) {
            hide()
            scope.launch { reveal.snapTo(0f) }
        }
    }

    fun keyboardSettled(imePx: Float) {
        if (imePx >= MIN_DP * density()) KeyboardHeight.remember(context, imePx)
        if (yielding && imePx > 0f) {
            hide()
            scope.launch { reveal.snapTo(0f) }
        }
    }

    fun searchOpened(value: Boolean) {
        if (searching == value) return
        searching = value
        scope.launch { expand.animateTo(if (value) 1f else 0f, tween(EXPAND_MILLIS)) }
    }

    /** The handle on top drags the panel between the keyboard's height and the tallest it may be. */
    fun resizeBy(deltaPx: Float) {
        val upper = max(maxHeightPx, baseHeightPx)
        heightPx = (heightPx + deltaPx).coerceIn(baseHeightPx, upper)
    }

    private fun setBase(px: Float) {
        if (px < MIN_DP * density()) return
        baseHeightPx = px
        heightPx = px
    }

    private fun stopYielding() {
        yielding = false
        yieldTimeout?.cancel()
        yieldTimeout = null
    }

    private fun density() = context.resources.displayMetrics.density

    private companion object {
        const val MIN_DP = 120f
        const val MODE_PREFS = "sticker_panel"
        const val MODE_KEY = "komet_panel_mode"
        const val MODE_EMOJI = 0
        const val MODE_STICKERS = 1
        const val FALLBACK_DP = 300f
        const val SHOW_MILLIS = 240
        const val HIDE_MILLIS = 200
        const val EXPAND_MILLIS = 300
        const val KEYBOARD_WAIT_MILLIS = 1000L
    }
}

@Composable
internal fun StickerPanelState.composerToggle(focus: FocusRequester): () -> Unit {
    val keyboard = LocalSoftwareKeyboardController.current
    val manager = LocalFocusManager.current
    val ime = WindowInsets.ime
    val density = LocalDensity.current
    return {
        if (shown) {
            yieldToKeyboard()
            focus.requestFocus()
            keyboard?.show()
        } else {
            val height = ime.getBottom(density).toFloat()
            if (height > with(density) { 120.dp.toPx() }) {
                showInPlaceOfKeyboard(height)
                manager.clearFocus()
            } else {
                show()
            }
        }
    }
}

/**
 * The bottom of the composer: as tall as the keyboard, the navigation bar or the visible panel,
 * whichever is most, with the panel drawn at its full height from the top and clipped to what
 * shows. Everything is read during layout, so neither the keyboard nor the panel's rise
 * recomposes the composer frame by frame.
 */
@Composable
fun StickerPanelSlot(state: StickerPanelState, panel: @Composable () -> Unit) {
    val ime = WindowInsets.ime
    val navigation = WindowInsets.navigationBars
    val present by remember(state) { derivedStateOf { state.shown || state.reveal.value > 0f } }
    Layout(
        content = {
            Box(Modifier.clipToBounds(), contentAlignment = Alignment.TopCenter) {
                if (present) panel()
            }
        },
    ) { measurables, constraints ->
        val keyboard = ime.getBottom(this).toFloat()
        val bar = navigation.getBottom(this).toFloat()
        val visible = state.visibleHeight()
        val height = max(max(keyboard, bar), visible).roundToInt()
        val placeable = measurables.first().measure(
            Constraints.fixed(constraints.maxWidth, height),
        )
        layout(constraints.maxWidth, height) { placeable.place(0, 0) }
    }
}

/** The keyboard's last settled height, kept across launches as the original keeps it. */
internal object KeyboardHeight {
    private const val PREFS = "keyboard_height"
    private const val PORTRAIT = "portrait"
    private const val LANDSCAPE = "landscape"

    fun of(context: Context): Float =
        prefs(context).getFloat(key(context), 0f)

    fun remember(context: Context, px: Float) {
        if (kotlin.math.abs(of(context) - px) < 1f) return
        prefs(context).edit().putFloat(key(context), px).apply()
    }

    private fun key(context: Context): String {
        val metrics = context.resources.displayMetrics
        return if (metrics.widthPixels > metrics.heightPixels) LANDSCAPE else PORTRAIT
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
