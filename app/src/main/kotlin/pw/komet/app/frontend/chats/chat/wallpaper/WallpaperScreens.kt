package pw.komet.app.frontend.chats.chat.wallpaper

import pw.komet.app.frontend.widgets.launchIfPossible
import pw.komet.app.frontend.widgets.Haptics
import androidx.compose.ui.platform.LocalView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.EaseOutBack
import androidx.compose.animation.core.EaseOutCubic
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pw.komet.app.R
import pw.komet.app.data.wallpaper.ChatWallpaper
import pw.komet.app.data.wallpaper.ChatWallpapers
import pw.komet.app.data.wallpaper.WallpaperImage
import pw.komet.app.data.wallpaper.WallpaperSettings
import pw.komet.app.frontend.widgets.KometTopBar
import pw.komet.app.frontend.widgets.LocalScreenNavigator
import pw.komet.app.frontend.widgets.LocalShowNotification
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols
import pw.komet.app.ui.theme.UnboundedFontFamily
import java.io.File
import kotlin.math.roundToInt

private sealed interface WallpaperChoice {
    data object Inherit : WallpaperChoice
    data object None : WallpaperChoice
    data object Current : WallpaperChoice
}

/**
 * The original's `ChatWallpaperGalleryScreen`, photos only (owner's choice: no preset themes,
 * no SVG pattern, no gradients): the chat drawn small with two sample bubbles over the chosen
 * background, and under it the choices — "Default" (the shared wallpaper; a chat only), "No
 * wallpaper" and the photo already set — with "From gallery" and "Apply". [chatId]
 * [ChatWallpapers.GLOBAL] is the wallpaper of every chat.
 *
 * "From gallery" opens the system picker and then [WallpaperPhotoPreviewScreen]; applying
 * there sets the photo and closes both screens at once.
 */
@Composable
fun ChatWallpaperScreen(accountId: Long, chatId: Long, onBack: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val navigator = LocalScreenNavigator.current
    val showNotification = LocalShowNotification.current
    val haptics = LocalView.current
    val scope = rememberCoroutineScope()
    val ownIndex = remember { (navigator?.depth ?: 1) - 1 }
    val perChat = chatId != ChatWallpapers.GLOBAL
    val own = ChatWallpapers.own(accountId, chatId)
    val inherited = if (perChat) ChatWallpapers.effective(accountId, ChatWallpapers.GLOBAL) else null
    val custom = own as? ChatWallpaper.Photo
    val initial = remember {
        when (own) {
            null -> if (perChat) WallpaperChoice.Inherit else WallpaperChoice.None
            ChatWallpaper.None -> WallpaperChoice.None
            is ChatWallpaper.Photo -> WallpaperChoice.Current
        }
    }
    var choice by remember { mutableStateOf(initial) }
    val tooLarge = stringResource(R.string.chat_wallpaper_sheet_image_too_large)
    val processFailed = stringResource(R.string.contact_local_photo_failed)
    val saveFailed = stringResource(if (perChat) R.string.chat_screen_wallpaper_save_failed else R.string.chat_background_save_failed)
    var preparing by remember { mutableStateOf(false) }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null || preparing) return@rememberLauncherForActivityResult
        preparing = true
        scope.launch {
            val prepared = withContext(Dispatchers.IO) { WallpaperImage.prepare(context, uri) }
            preparing = false
            when (prepared) {
                WallpaperImage.Result.TooLarge -> showNotification(tooLarge)
                WallpaperImage.Result.Failed -> showNotification(processFailed)
                is WallpaperImage.Result.Ready -> navigator?.push("WallpaperPhotoPreview") {
                    WallpaperPhotoPreviewScreen(
                        file = prepared.file,
                        onApply = { settings ->
                            scope.launch {
                                if (ChatWallpapers.setPhoto(accountId, chatId, prepared.file, settings)) {
                                    navigator.dismissFrom(ownIndex)
                                } else {
                                    showNotification(saveFailed)
                                }
                            }
                        },
                        onBack = {
                            prepared.file.delete()
                            navigator.pop()
                        },
                    )
                }
            }
        }
    }

    fun select(next: WallpaperChoice) {
        if (next == choice) return
        Haptics.handleMove(haptics)
        choice = next
    }

    fun apply() {
        when (choice) {
            WallpaperChoice.Inherit -> ChatWallpapers.clear(accountId, chatId)
            WallpaperChoice.None -> if (perChat) ChatWallpapers.setNone(accountId, chatId) else ChatWallpapers.clear(accountId, chatId)
            WallpaperChoice.Current -> Unit
        }
        onBack()
    }

    Column(Modifier.fillMaxSize().background(cs.surface).statusBarsPadding()) {
        KometTopBar(title = stringResource(R.string.chat_wallpaper_sheet_title), onBack = onBack)
        WallpaperPreview(
            incoming = stringResource(R.string.chat_wallpaper_sheet_sample_incoming),
            outgoing = stringResource(R.string.chat_wallpaper_sheet_sample_outgoing),
            modifier = Modifier.weight(1f).padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp),
        ) {
            AnimatedContent(
                targetState = choice,
                transitionSpec = { fadeIn(tween(PREVIEW_SWAP_MILLIS)) togetherWith fadeOut(tween(PREVIEW_SWAP_MILLIS)) },
                label = "wallpaperPreview",
            ) { shown ->
                when (shown) {
                    WallpaperChoice.Inherit -> inherited?.let { ChatWallpaperLayer(it) } ?: Box(Modifier.fillMaxSize())
                    WallpaperChoice.None -> Box(Modifier.fillMaxSize())
                    WallpaperChoice.Current -> custom?.let { ChatWallpaperLayer(it) } ?: Box(Modifier.fillMaxSize())
                }
            }
        }
        Column(
            Modifier
                .fillMaxWidth()
                .background(cs.surfaceContainerLow, RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                .navigationBarsPadding(),
        ) {
            Spacer(Modifier.height(16.dp))
            LazyRow(
                modifier = Modifier.height(TILE_HEIGHT),
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (perChat) {
                    item {
                        WallpaperTile(stringResource(R.string.chat_wallpaper_sheet_inherit), choice == WallpaperChoice.Inherit, { select(WallpaperChoice.Inherit) }) {
                            if (inherited == null) TileIcon(Symbols.forum) else TilePhoto(inherited.path)
                        }
                    }
                }
                item {
                    WallpaperTile(stringResource(R.string.chat_wallpaper_sheet_none), choice == WallpaperChoice.None, { select(WallpaperChoice.None) }) {
                        TileIcon(Symbols.hide_image)
                    }
                }
                if (custom != null) {
                    item {
                        WallpaperTile(stringResource(R.string.chat_wallpaper_sheet_your_photo), choice == WallpaperChoice.Current, { select(WallpaperChoice.Current) }) {
                            TilePhoto(custom.path)
                        }
                    }
                }
            }
            Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 12.dp)) {
                FilledTonalButton(
                    onClick = {
                        if (!pick.launchIfPossible(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))) {
                            showNotification(context.getString(R.string.no_app_for_action))
                        }
                    },
                    enabled = !preparing,
                    modifier = Modifier.weight(1f).height(52.dp),
                    shape = CircleShape,
                ) {
                    SymbolIcon(Symbols.add_photo_alternate, color = cs.onSecondaryContainer, size = 20.dp)
                    Spacer(Modifier.width(8.dp))
                    ButtonLabel(stringResource(R.string.chat_wallpaper_sheet_from_gallery))
                }
                Spacer(Modifier.width(12.dp))
                Button(
                    onClick = ::apply,
                    enabled = choice != initial,
                    modifier = Modifier.weight(1f).height(52.dp),
                    shape = CircleShape,
                ) {
                    ButtonLabel(stringResource(R.string.chat_wallpaper_sheet_apply))
                }
            }
        }
    }
}

/**
 * Settings → Customization → Chat background, the original's `ChatBackgroundScreen`: the
 * wallpaper every chat without its own shows, over the same sample, with the button that opens
 * [ChatWallpaperScreen] for it. Deviation: no "match the interface to the wallpaper" switch.
 */
@Composable
fun ChatBackgroundScreen(accountId: Long, onBack: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val navigator = LocalScreenNavigator.current
    val wallpaper = ChatWallpapers.effective(accountId, ChatWallpapers.GLOBAL)
    Column(Modifier.fillMaxSize().background(cs.surface).statusBarsPadding()) {
        KometTopBar(title = stringResource(R.string.chat_background_title), onBack = onBack)
        WallpaperPreview(
            incoming = stringResource(R.string.chat_background_sample_incoming),
            outgoing = stringResource(R.string.chat_background_sample_outgoing),
            modifier = Modifier.weight(1f).padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp),
        ) {
            if (wallpaper != null) ChatWallpaperLayer(wallpaper)
        }
        Column(
            Modifier
                .fillMaxWidth()
                .background(cs.surfaceContainerLow, RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                .navigationBarsPadding()
                .padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 12.dp),
        ) {
            Text(
                text = stringResource(R.string.chat_background_description),
                color = cs.onSurfaceVariant,
                fontSize = 14.sp,
                lineHeight = 18.9.sp,
            )
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = {
                    navigator?.push("ChatWallpaper") { ChatWallpaperScreen(accountId, ChatWallpapers.GLOBAL, onBack = { navigator.pop() }) }
                },
                modifier = Modifier.fillMaxWidth().height(52.dp),
                shape = CircleShape,
            ) {
                SymbolIcon(Symbols.wallpaper, color = cs.onPrimary, size = 20.dp)
                Spacer(Modifier.width(8.dp))
                ButtonLabel(stringResource(R.string.chat_background_pick))
            }
        }
    }
}

/**
 * The original's `ChatWallpaperPreviewScreen`: the photo full screen, dragged sideways to
 * choose what part shows, the dimming bar on top (a tap or drag sets it, the label turning
 * black where the white fill has reached it), and Blur, Motion and Apply at the bottom, all on
 * frosted glass over the photo. Two sample bubbles show how the chat will read over it.
 */
@Composable
fun WallpaperPhotoPreviewScreen(
    file: File,
    onApply: (WallpaperSettings) -> Unit,
    onBack: () -> Unit,
    initial: WallpaperSettings = WallpaperSettings.INITIAL,
) {
    var settings by remember { mutableStateOf(initial) }
    val haze = remember { HazeState() }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Box(
            Modifier
                .fillMaxSize()
                .hazeSource(haze)
                .pointerInput(Unit) {
                    detectHorizontalDragGestures { change, dx ->
                        change.consume()
                        val width = size.width.toFloat().coerceAtLeast(1f)
                        settings = settings.copy(offsetX = (settings.offsetX - dx / width * 2f).coerceIn(-1f, 1f))
                    }
                },
        ) {
            WallpaperPhotoLayer(file, settings)
            Box(Modifier.fillMaxSize().background(EdgeScrim))
        }
        Column(Modifier.fillMaxSize().systemBarsPadding()) {
            Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(48.dp).clip(CircleShape).clickable(onClick = onBack),
                    contentAlignment = Alignment.Center,
                ) {
                    SymbolIcon(Symbols.arrow_back, color = Color.White, size = 24.dp)
                }
                Text(
                    text = stringResource(R.string.chat_wallpaper_preview_title),
                    color = Color.White,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.W700,
                    fontFamily = UnboundedFontFamily,
                )
            }
            DimmingSlider(
                value = settings.dim,
                haze = haze,
                onChange = { settings = settings.copy(dim = it) },
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp),
            )
            Spacer(Modifier.weight(1f))
            SamplePreview(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp))
            Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp)) {
                Row {
                    ToggleChip(stringResource(R.string.chat_wallpaper_preview_blur), settings.blur, haze, Modifier.weight(1f)) {
                        settings = settings.copy(blur = !settings.blur)
                    }
                    Spacer(Modifier.width(12.dp))
                    ToggleChip(stringResource(R.string.chat_wallpaper_preview_motion), settings.motion, haze, Modifier.weight(1f)) {
                        settings = settings.copy(motion = !settings.motion)
                    }
                }
                Spacer(Modifier.height(12.dp))
                Frosted(radius = 26.dp, haze = haze, modifier = Modifier.fillMaxWidth().height(52.dp).clickable { onApply(settings) }) {
                    Text(
                        text = stringResource(R.string.spoof_button_apply),
                        color = Color.White,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.W700,
                        fontFamily = UnboundedFontFamily,
                    )
                }
            }
        }
    }
}

/** The photo screen's frosted glass: what lies under it blurred (σ 24), whitened 14 %, edged in white. */
@Composable
private fun Frosted(radius: Dp, haze: HazeState, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(radius)
    Box(
        modifier
            .clip(shape)
            .hazeEffect(state = haze, style = GlassFrost)
            .border(1.dp, Color.White.copy(alpha = 0.18f), shape),
        contentAlignment = Alignment.Center,
    ) { content() }
}

@Composable
private fun DimmingSlider(value: Float, haze: HazeState, onChange: (Float) -> Unit, modifier: Modifier = Modifier) {
    val fraction = value.coerceIn(0f, 1f)
    val change by rememberUpdatedState(onChange)
    Frosted(
        radius = 14.dp,
        haze = haze,
        modifier = modifier
            .fillMaxWidth()
            .height(48.dp)
            .pointerInput(Unit) {
                detectTapGestures { change((it.x / size.width).coerceIn(0f, 1f)) }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures { pointer, _ ->
                    pointer.consume()
                    change((pointer.position.x / size.width).coerceIn(0f, 1f))
                }
            },
    ) {
        Box(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(fraction).background(Color.White.copy(alpha = 0.85f)))
            DimLabel(fraction, Color.White, Modifier)
            DimLabel(
                fraction,
                Color.Black,
                Modifier.drawWithContent { clipRect(right = size.width * fraction) { this@drawWithContent.drawContent() } },
            )
        }
    }
}

@Composable
private fun DimLabel(value: Float, color: Color, modifier: Modifier) {
    Row(modifier.fillMaxSize().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.chat_wallpaper_preview_dimming), color = color, fontSize = 16.sp, fontWeight = FontWeight.W600, fontFamily = UnboundedFontFamily)
        Spacer(Modifier.weight(1f))
        Text("${(value * 100).roundToInt()}%", color = color, fontSize = 16.sp, fontWeight = FontWeight.W600, fontFamily = UnboundedFontFamily)
    }
}

@Composable
private fun ToggleChip(label: String, value: Boolean, haze: HazeState, modifier: Modifier, onTap: () -> Unit) {
    Frosted(radius = 24.dp, haze = haze, modifier = modifier.height(48.dp).clickable(onClick = onTap)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val fill by animateFloatAsState(if (value) 1f else 0f, tween(140), label = "chipFill")
            Box(
                Modifier
                    .size(24.dp)
                    .background(Color.White.copy(alpha = fill), CircleShape)
                    .border(2.dp, Color.White, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                if (value) SymbolIcon(Symbols.check, color = Color.Black, size = 16.dp)
            }
            Spacer(Modifier.width(10.dp))
            Text(label, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.W600, fontFamily = UnboundedFontFamily)
        }
    }
}

@Composable
private fun SamplePreview(modifier: Modifier) {
    val cs = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth()) {
        SampleBubble(stringResource(R.string.chat_wallpaper_preview_sample_incoming), cs.surfaceContainerHighest.copy(alpha = 0.92f), cs.onSurface, Alignment.Start, 18.dp, 10.dp, UnboundedFontFamily)
        Spacer(Modifier.height(8.dp))
        SampleBubble(stringResource(R.string.chat_wallpaper_preview_sample_outgoing), cs.primary, cs.onPrimary, Alignment.End, 18.dp, 10.dp, UnboundedFontFamily)
    }
}

/** The small chat of the wallpaper screens: [layer] behind two sample bubbles, in a 32 dp frame. */
@Composable
private fun WallpaperPreview(incoming: String, outgoing: String, modifier: Modifier, layer: @Composable () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(32.dp)
    Box(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(cs.surface)
            .border(1.dp, cs.outlineVariant.copy(alpha = 0.5f), shape),
    ) {
        layer()
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 16.dp)) {
            SampleBubble(incoming, cs.surfaceContainerHighest, cs.onSurface, Alignment.Start, 20.dp, 9.dp, null)
            Spacer(Modifier.height(6.dp))
            SampleBubble(outgoing, cs.primaryContainer, cs.onPrimaryContainer, Alignment.End, 20.dp, 9.dp, null)
        }
    }
}

@Composable
private fun SampleBubble(
    text: String,
    color: Color,
    textColor: Color,
    alignment: Alignment.Horizontal,
    radius: Dp,
    vertical: Dp,
    font: androidx.compose.ui.text.font.FontFamily?,
) {
    Box(Modifier.fillMaxWidth(), contentAlignment = if (alignment == Alignment.Start) Alignment.CenterStart else Alignment.CenterEnd) {
        Text(
            text = text,
            color = textColor,
            fontSize = 15.sp,
            lineHeight = 19.5.sp,
            fontFamily = font,
            modifier = Modifier
                .widthIn(max = 260.dp)
                .background(color, RoundedCornerShape(radius))
                .padding(horizontal = 14.dp, vertical = vertical),
        )
    }
}

/**
 * One choice of [ChatWallpaperScreen]: a 76 × 104 dp card and its name; the chosen one gets a
 * 2.5 dp ring 3 dp out, its corners growing from 18 to 26 dp, and a tick that pops in.
 */
@Composable
private fun WallpaperTile(label: String, selected: Boolean, onTap: () -> Unit, content: @Composable () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val outer by animateDpAsState(if (selected) 26.dp else 18.dp, tween(TILE_MILLIS, easing = EaseOutCubic), label = "tileRadius")
    val tick by animateFloatAsState(if (selected) 1f else 0f, tween(TILE_MILLIS, easing = EaseOutBack), label = "tileTick")
    Column(
        Modifier
            .width(76.dp)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onTap),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(104.dp)
                .border(2.5.dp, if (selected) cs.primary else Color.Transparent, RoundedCornerShape(outer))
                .padding(3.dp)
                .clip(RoundedCornerShape(outer - 3.dp))
                .background(cs.surfaceContainerHighest),
        ) {
            content()
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .scale(tick)
                    .background(cs.primary, CircleShape)
                    .padding(2.dp),
            ) {
                SymbolIcon(Symbols.check, color = cs.onPrimary, size = 14.dp)
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = label,
            color = if (selected) cs.onSurface else cs.onSurfaceVariant,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.W600 else FontWeight.W500,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun TileIcon(icon: Int) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        SymbolIcon(icon, color = MaterialTheme.colorScheme.onSurfaceVariant, size = 26.dp)
    }
}

@Composable
private fun TilePhoto(path: String) {
    AsyncImage(model = File(path), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
}

@Composable
private fun ButtonLabel(text: String) {
    Text(text, fontSize = 15.sp, fontWeight = FontWeight.W600, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

private val EdgeScrim = Brush.verticalGradient(
    0f to Color(0x59000000),
    0.16f to Color.Transparent,
    0.74f to Color.Transparent,
    1f to Color(0x66000000),
)

private val GlassFrost = HazeStyle(
    backgroundColor = Color.Black,
    tint = HazeTint(Color.White.copy(alpha = 0.14f)),
    blurRadius = ((24f - 0.5f) / 0.57735f).dp,
    noiseFactor = 0f,
)

private val TILE_HEIGHT = 134.dp
private const val TILE_MILLIS = 220
private const val PREVIEW_SWAP_MILLIS = 260
