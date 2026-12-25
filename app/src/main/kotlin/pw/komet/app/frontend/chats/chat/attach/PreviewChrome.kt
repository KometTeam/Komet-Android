package pw.komet.app.frontend.chats.chat.attach

import pw.komet.app.frontend.widgets.TraceOverlay
import androidx.compose.foundation.layout.WindowInsetsSides
import pw.komet.app.frontend.widgets.safeBarsPadding
import pw.komet.app.frontend.lock.fillScreen
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.platform.LocalView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.materialkolor.rememberDynamicColorScheme
import kotlinx.coroutines.launch
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols

/**
 * The chrome the photo and video previews share, the original's `preview_chrome.dart`: the
 * window they open in, the bar with the selection ring, the caption, the tool bar and the send
 * button.
 *
 * The window is a dialog of its own ABOVE the attachment sheet, which is a window too and has
 * to stay alive behind it. The picture flies out of the tile it was opened from by scaling the
 * whole screen out of that rect — the deviation from the original's image-only hero that
 * `MediaViewerOverlay` already makes.
 */
@Composable
internal fun PreviewWindow(
    origin: Rect?,
    onClose: () -> Unit,
    content: @Composable BoxScope.(close: () -> Unit) -> Unit,
) {
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(
            dismissOnBackPress = false,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        TraceOverlay("AttachmentPreview")
        val dialogWindow = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect { dialogWindow?.let { fillScreen(it, light = false) } }
        val scope = rememberCoroutineScope()
        val flight = remember { Animatable(0f) }
        var closing by remember { mutableStateOf(false) }
        val close = {
            if (!closing) {
                closing = true
                scope.launch {
                    flight.animateTo(0f, tween(CLOSE_MILLIS, easing = FastOutSlowInEasing))
                    onClose()
                }
            }
            Unit
        }
        LaunchedEffect(Unit) { flight.animateTo(1f, tween(OPEN_MILLIS, easing = FastOutSlowInEasing)) }
        BackHandler { close() }
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = flight.value))) {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val p = flight.value
                        if (origin == null) {
                            alpha = p
                            return@graphicsLayer
                        }
                        val start = (origin.width / size.width).coerceIn(0.05f, 1f)
                        val scale = start + (1f - start) * p
                        scaleX = scale
                        scaleY = scale
                        translationX = (origin.center.x - size.width / 2f) * (1f - p)
                        translationY = (origin.center.y - size.height / 2f) * (1f - p)
                    },
            ) {
                content(close)
            }
        }
    }
}

@Composable
internal fun PreviewTopBar(
    ordinal: Int?,
    accent: Color,
    onToggleSelection: (() -> Unit)?,
    onBack: () -> Unit,
    title: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().safeBarsPadding(WindowInsetsSides.Top + WindowInsetsSides.Horizontal).height(56.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(56.dp).clickableNoRipple(onBack), contentAlignment = Alignment.Center) {
            SymbolIcon(Symbols.arrow_back, color = Color.White, size = 24.dp)
        }
        title()
        if (onToggleSelection != null) Box(Modifier.padding(start = 12.dp, end = 14.dp).clickableNoRipple(onToggleSelection)) {
            SelectionRing(ordinal, accent)
        }
    }
}

/** The original's `PreviewSelectionToggle`: 30dp, white rim, the accent and the place in the order. */
@Composable
private fun SelectionRing(ordinal: Int?, accent: Color) {
    Box(
        modifier = Modifier
            .size(30.dp)
            .background(if (ordinal != null) accent else Color.Transparent, CircleShape)
            .border(2.dp, Color.White, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (ordinal != null) {
            Text(
                text = "$ordinal",
                color = Color.White,
                fontSize = 14.sp,
                lineHeight = 14.sp,
                fontWeight = FontWeight.W700,
            )
        }
    }
}

@Composable
internal fun PreviewCaptionField(caption: String, hint: String, onChange: (String) -> Unit, count: Int) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(28.dp))
            .background(EditorBar)
            .padding(start = 20.dp, top = 6.dp, end = 8.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicTextField(
            value = caption,
            onValueChange = onChange,
            textStyle = TextStyle(color = Color.White, fontSize = 15.sp, lineHeight = 20.sp),
            cursorBrush = SolidColor(Color.White),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            maxLines = 5,
            modifier = Modifier.weight(1f),
            decorationBox = { inner ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (caption.isEmpty()) {
                        Text(
                            text = hint,
                            color = Color.White.copy(alpha = 0.54f),
                            fontSize = 15.sp,
                            lineHeight = 20.sp,
                        )
                    }
                    inner()
                }
            },
        )
        Spacer(Modifier.width(8.dp))
        CountBadge(count)
    }
}

/** The original's `PreviewCountBadge`: 22 dashes round a 34dp circle with the count inside. */
@Composable
private fun CountBadge(count: Int) {
    Box(Modifier.size(34.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val inset = 1.5.dp.toPx()
            val sweep = 360f / DASHES
            repeat(DASHES) { index ->
                drawArc(
                    color = Color.White,
                    startAngle = index * sweep,
                    sweepAngle = sweep * DASH_RATIO,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = Size(size.width - inset * 2, size.height - inset * 2),
                    style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round),
                )
            }
        }
        Text(
            text = "$count",
            color = Color.White,
            fontSize = 14.sp,
            lineHeight = 16.8.sp,
            fontWeight = FontWeight.W600,
        )
    }
}

/** The rounded tool bar and, beside it, the send button in the accent. */
@Composable
internal fun PreviewToolbar(accent: Color, onSend: () -> Unit, actionIcon: Int = Symbols.send, tools: @Composable RowScope.() -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(
            modifier = Modifier
                .weight(1f)
                .height(52.dp)
                .clip(RoundedCornerShape(28.dp))
                .background(EditorBar),
            horizontalArrangement = Arrangement.SpaceAround,
            verticalAlignment = Alignment.CenterVertically,
            content = tools,
        )
        Spacer(Modifier.width(10.dp))
        Box(
            modifier = Modifier
                .size(52.dp)
                .background(accent, CircleShape)
                .clickableNoRipple(onSend),
            contentAlignment = Alignment.Center,
        ) {
            SymbolIcon(actionIcon, color = Color.White, size = 24.dp, fill = true)
        }
    }
}

@Composable
internal fun PreviewTool(icon: Int, onTap: () -> Unit, enabled: Boolean = true) {
    Box(
        Modifier.size(52.dp).clickableNoRipple { if (enabled) onTap() },
        contentAlignment = Alignment.Center,
    ) {
        SymbolIcon(icon, color = if (enabled) Color.White else Color.White.copy(alpha = 0.38f), size = 24.dp)
    }
}

/**
 * The original paints the previews' accents from a DARK scheme built on the app's own seed
 * (`MediaAccent`), so they stay legible on black whatever the app's theme is.
 */
@Composable
internal fun previewAccent(): Color =
    rememberDynamicColorScheme(
        seedColor = MaterialTheme.colorScheme.primary,
        isDark = true,
        isAmoled = false,
    ).primary

private const val OPEN_MILLIS = 320
private const val CLOSE_MILLIS = 280
private const val DASHES = 22
private const val DASH_RATIO = 0.55f
