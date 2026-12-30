package pw.komet.app.frontend.calls.call

import android.os.SystemClock
import androidx.camera.core.SurfaceRequest
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.CornerRounding
import androidx.graphics.shapes.RoundedPolygon
import androidx.graphics.shapes.star
import androidx.graphics.shapes.toPath
import com.materialkolor.ktx.harmonizeWithPrimary
import com.materialkolor.ktx.toneColor
import com.materialkolor.palettes.TonalPalette
import com.materialkolor.ktx.from
import kotlinx.coroutines.delay
import pw.komet.app.R
import pw.komet.app.core.calls.AudioRoute
import pw.komet.app.core.calls.CallEnd
import pw.komet.app.core.calls.CallPhase
import pw.komet.app.core.calls.CallQuality
import pw.komet.app.core.calls.CallState
import pw.komet.app.frontend.contacts.ContactAvatar
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols
import pw.komet.app.frontend.widgets.safeBarsPadding
import pw.komet.app.ui.theme.AccentScheme
import pw.komet.app.ui.theme.AvatarFill
import pw.komet.app.ui.theme.UnboundedFontFamily

/**
 * A one-to-one call, drawn anew in plain Material 3 (the owner's wish: not the original's screen,
 * and no Expressive here). A Material You scheme seeded from the peer's own colour, rings
 * spreading from the picture while it rings, 64 dp round filled and tonal toggle icon buttons.
 */
@Composable
fun CallScreen(
    state: CallState,
    name: String,
    avatarUrl: String?,
    route: AudioRoute,
    routes: List<AudioRoute>,
    onAnswer: () -> Unit,
    onDecline: () -> Unit,
    onHangUp: () -> Unit,
    onResume: () -> Unit,
    onMute: (Boolean) -> Unit,
    onRoute: (AudioRoute) -> Unit,
    onMinimize: () -> Unit,
    onCamera: () -> Unit,
    onFlip: (() -> Unit)? = null,
    preview: SurfaceRequest? = null,
    peerVideo: @Composable () -> Unit = {},
) {
    PeerTheme(name) {
        val cs = MaterialTheme.colorScheme
        val active = state.phase == CallPhase.Active && state.mediaEnabled
        val video = active && state.showingVideo
        var controls by rememberSaveable(video) { mutableStateOf(true) }
        var swapped by rememberSaveable(state.cameraOn) { mutableStateOf(false) }
        Box(Modifier.fillMaxSize().background(cs.surface)) {
            if (active) {
                CallPictures(
                    name = name,
                    avatarUrl = avatarUrl,
                    camera = state.cameraOn,
                    peerVideo = state.peerVideo,
                    peerFrame = state.peerFrame,
                    preview = preview,
                    swapped = swapped && state.cameraOn,
                    onSwap = { swapped = !swapped },
                    onToggleControls = { controls = !controls },
                    peer = peerVideo,
                )
            }
            AnimatedVisibility(visible = !video || controls, enter = fadeIn(), exit = fadeOut()) {
                Column(
                    Modifier.fillMaxSize().safeBarsPadding(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    TopRow(state, onMinimize, if (video) name else null, onFlip)
                    if (video) {
                        Spacer(Modifier.weight(1f))
                        PeerMutedChip(visible = state.peerMuted)
                        Spacer(Modifier.height(16.dp))
                    } else Column(
                        Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        PeerPortrait(state, name, avatarUrl)
                        Spacer(Modifier.height(24.dp))
                        Text(
                            text = name,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp),
                            color = cs.onSurface,
                            style = MaterialTheme.typography.headlineLarge,
                            fontWeight = FontWeight.W600,
                            fontFamily = UnboundedFontFamily,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(8.dp))
                        StatusLine(state)
                        Spacer(Modifier.height(16.dp))
                        PeerMutedChip(visible = active && state.peerMuted)
                    }
                    AnimatedContent(
                        targetState = state.phase == CallPhase.Incoming,
                        transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(150)) },
                        label = "controls",
                    ) { incoming ->
                        if (incoming) {
                            IncomingControls(onAnswer, onDecline)
                        } else {
                            ActiveControls(state, route, routes, onHangUp, onResume, onMute, onRoute, onCamera)
                        }
                    }
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }
}

/** Material You from the peer: their avatar colour seeds the scheme, light or dark as the app is. */
@Composable
internal fun PeerTheme(name: String, content: @Composable () -> Unit) {
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val seed = remember(name) { Color(AvatarFill.argb(name).second) }
    val scheme = remember(seed, dark) { AccentScheme.of(seed, dark) }
    MaterialTheme(colorScheme = scheme, typography = MaterialTheme.typography, shapes = MaterialTheme.shapes, content = content)
}


@Composable
internal fun TopRow(
    state: CallState,
    onMinimize: () -> Unit,
    videoName: String? = null,
    onFlip: (() -> Unit)? = null,
    actions: @Composable () -> Unit = {},
) {
    val cs = MaterialTheme.colorScheme
    var details by remember { mutableStateOf(false) }
    val background = if (videoName != null) Modifier.background(cs.surface.copy(alpha = 0.9f)) else Modifier
    Row(Modifier.fillMaxWidth().height(64.dp).then(background).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        val minimize = stringResource(R.string.call_tooltip_minimize)
        IconButton(onClick = onMinimize, modifier = Modifier.semantics { contentDescription = minimize }) {
            SymbolIcon(Symbols.keyboard_arrow_down, color = cs.onSurfaceVariant, size = 24.dp)
        }
        if (videoName == null) Spacer(Modifier.weight(1f))
        else {
            Column(Modifier.weight(1f)) {
                Text(
                    videoName,
                    fontFamily = UnboundedFontFamily,
                    style = MaterialTheme.typography.titleMedium,
                    color = cs.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val duration = elapsed(state.connectedAt)
                Text(
                    if (state.peerMedia?.screenSharing == true) stringResource(R.string.call_screen_elapsed, duration) else duration,
                    style = MaterialTheme.typography.labelLarge,
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (onFlip != null && state.cameraOn) {
                val flip = stringResource(R.string.call_camera_switch)
                IconButton(onClick = onFlip, modifier = Modifier.semantics { contentDescription = flip }) {
                    SymbolIcon(Symbols.flip_camera_ios, color = cs.onSurface)
                }
            }
        }
        actions()
        AnimatedVisibility(
            visible = state.phase == CallPhase.Active || state.phase == CallPhase.Connecting,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            QualityBadge(state.quality, onClick = { details = true })
        }
        Spacer(Modifier.width(12.dp))
    }
    if (details) CallInfoSheet(state, onDismiss = { details = false })
}

@Composable
private fun QualityBadge(quality: CallQuality?, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val icon = when (quality) {
        CallQuality.Fair -> Symbols.signal_cellular_alt_2_bar
        CallQuality.Poor -> Symbols.signal_cellular_alt_1_bar
        else -> Symbols.signal_cellular_alt
    }
    val poor = quality == CallQuality.Poor
    val title = stringResource(R.string.call_info_title)
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (poor) cs.errorContainer else cs.surfaceContainerHigh,
        modifier = Modifier.semantics { contentDescription = title },
    ) {
        Row(Modifier.height(40.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            SymbolIcon(icon, color = if (poor) cs.onErrorContainer else cs.onSurfaceVariant, size = 20.dp)
            if (poor) {
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.call_quality_poor), color = cs.onErrorContainer, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

private val PortraitSize = 120.dp

@Composable
private fun PeerPortrait(state: CallState, name: String, avatarUrl: String?) {
    val ringing = state.phase in setOf(CallPhase.Incoming, CallPhase.Requesting, CallPhase.Ringing)
    val wave = MaterialTheme.colorScheme.primary
    val loop = rememberInfiniteTransition(label = "portrait")
    val ripple by loop.animateFloat(0f, 1f, infiniteRepeatable(tween(2_400, easing = FastOutSlowInEasing)), label = "ripple")
    val ended by animateFloatAsState(if (state.phase == CallPhase.Ended) 0.5f else 1f, tween(300), label = "ended")
    Box(
        Modifier.fillMaxWidth().height(PortraitSize * 1.8f).graphicsLayer { alpha = ended },
        contentAlignment = Alignment.Center,
    ) {
        if (ringing) {
            Canvas(Modifier.size(PortraitSize * 1.8f)) {
                val base = PortraitSize.toPx() / 2f
                for (index in 0..1) {
                    val t = (ripple + index * 0.5f) % 1f
                    drawCircle(
                        color = wave.copy(alpha = 0.4f * (1f - t)),
                        radius = base * (1.05f + 0.7f * t),
                        style = Stroke(width = 1.5.dp.toPx()),
                    )
                }
            }
        }
        ContactAvatar(name = name, size = PortraitSize, avatarUrl = avatarUrl)
    }
}

@Composable
internal fun StatusLine(state: CallState) {
    val text = if (state.held && state.live) stringResource(R.string.call_status_on_hold) else when (state.phase) {
        CallPhase.Incoming -> stringResource(if (state.video) R.string.call_incoming_video else R.string.call_incoming)
        CallPhase.Requesting, CallPhase.Ringing -> stringResource(R.string.call_status_ringing) + dots()
        CallPhase.Connecting -> stringResource(R.string.call_status_connecting)
        CallPhase.Active -> elapsed(state.connectedAt)
        CallPhase.Ended -> stringResource(endText(state.end))
    }
    AnimatedContent(
        targetState = text,
        modifier = Modifier.fillMaxWidth(),
        transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) },
        contentKey = { state.phase },
        label = "status",
    ) { line ->
        Text(
            text = line,
            modifier = Modifier.fillMaxWidth(),
            color = if (state.phase == CallPhase.Ended && state.end != CallEnd.HungUp) {
                MaterialTheme.colorScheme.error
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
        )
    }
}

@Composable
private fun dots(): String {
    val count by produceState(0) {
        while (true) {
            delay(450)
            value = (value + 1) % 4
        }
    }
    return ".".repeat(count) + "\u2007".repeat(3 - count)
}

@Composable
internal fun elapsed(since: Long?): String {
    val seconds by produceState(0L, since) {
        while (since != null) {
            value = (SystemClock.elapsedRealtime() - since) / 1_000
            delay(1_000 - (SystemClock.elapsedRealtime() - since) % 1_000)
        }
    }
    val h = seconds / 3600
    val m = seconds % 3600 / 60
    val s = seconds % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}

internal fun endText(end: CallEnd?): Int = when (end) {
    CallEnd.Declined -> R.string.call_end_declined
    CallEnd.Busy -> R.string.call_end_busy
    CallEnd.NoAnswer -> R.string.call_end_no_answer
    CallEnd.Missed -> R.string.call_end_missed
    CallEnd.Failed -> R.string.call_end_failed
    CallEnd.Restricted -> R.string.call_end_restricted
    else -> R.string.call_status_ended
}

@Composable
private fun PeerMutedChip(visible: Boolean) {
    val cs = MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth().height(32.dp), contentAlignment = Alignment.Center) {
        AnimatedVisibility(visible, enter = fadeIn() + scaleIn(initialScale = 0.8f), exit = fadeOut() + scaleOut(targetScale = 0.8f)) {
            Surface(shape = RoundedCornerShape(8.dp), color = cs.tertiaryContainer) {
                Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    SymbolIcon(Symbols.mic_off, color = cs.onTertiaryContainer, size = 18.dp)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.call_peer_mic_off), color = cs.onTertiaryContainer, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

/** The answer colour: green, harmonised towards the peer's primary as M3 harmonises custom colours. */
private fun ColorScheme.acceptColors(dark: Boolean): Pair<Color, Color> {
    val palette = TonalPalette.from(harmonizeWithPrimary(Color(0xFF1E8E3E)))
    return if (dark) palette.toneColor(80) to palette.toneColor(20) else palette.toneColor(40) to palette.toneColor(100)
}

@Composable
private fun IncomingControls(onAnswer: () -> Unit, onDecline: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val dark = cs.surface.luminance() < 0.5f
    val (accept, onAccept) = remember(cs, dark) { cs.acceptColors(dark) }
    Row(
        Modifier.fillMaxWidth().widthIn(max = 480.dp).padding(horizontal = 48.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        CallButton(Symbols.call_end, stringResource(R.string.call_decline), cs.error, cs.onError, onClick = onDecline)
        CallButton(Symbols.call, stringResource(R.string.call_accept), accept, onAccept, onClick = onAnswer)
    }
}

@Composable
internal fun ActiveControls(
    state: CallState,
    route: AudioRoute,
    routes: List<AudioRoute>,
    onHangUp: () -> Unit,
    onResume: () -> Unit,
    onMute: (Boolean) -> Unit,
    onRoute: (AudioRoute) -> Unit,
    onCamera: (() -> Unit)? = null,
) {
    val cs = MaterialTheme.colorScheme
    val enabled = state.phase != CallPhase.Ended
    var menu by remember(state.held) { mutableStateOf(false) }
    val choosable = routes.any { it == AudioRoute.Bluetooth || it == AudioRoute.Headset }
    val background = if (state.group == null && state.phase == CallPhase.Active && state.mediaEnabled && state.showingVideo) {
        Modifier.background(cs.surface.copy(alpha = 0.9f), MaterialTheme.shapes.extraLarge).padding(top = 12.dp, bottom = 8.dp)
    } else Modifier
    Row(Modifier.widthIn(max = 480.dp).fillMaxWidth().padding(horizontal = 8.dp).then(background)) {
        if (!state.held) Box(Modifier.weight(1f), contentAlignment = Alignment.TopCenter) {
            ToggleCallButton(
                label = stringResource(routeLabel(route)),
                checked = route != AudioRoute.Earpiece,
                icon = { _, tint -> RouteGlyph(route, tint) },
                enabled = enabled,
                onClick = {
                    if (choosable) {
                        menu = true
                    } else {
                        onRoute(if (route == AudioRoute.Speaker) AudioRoute.Earpiece else AudioRoute.Speaker)
                    }
                },
            )
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                routes.forEach { option ->
                    DropdownMenuItem(
                        text = { Text(stringResource(routeLabel(option))) },
                        leadingIcon = { SymbolIcon(routeIcon(option), color = LocalContentColor.current, size = 24.dp) },
                        trailingIcon = if (option == route) ({ SymbolIcon(Symbols.check, color = LocalContentColor.current, size = 24.dp) }) else null,
                        onClick = {
                            menu = false
                            onRoute(option)
                        },
                    )
                }
            }
        }
        if (state.group == null && !state.held && onCamera != null) CameraControl(state.cameraOn, enabled, onCamera)
        Box(Modifier.weight(1f), contentAlignment = Alignment.TopCenter) {
            if (state.held) {
                CallButton(Symbols.play_arrow, stringResource(R.string.call_resume), cs.primary, cs.onPrimary, enabled, onResume)
            } else {
                ToggleCallButton(
                    label = stringResource(if (state.muted) R.string.call_unmute else R.string.call_mute),
                    checked = state.muted,
                    icon = { container, tint -> MicGlyph(state.muted, tint, container) },
                    enabled = enabled,
                    onClick = { onMute(!state.muted) },
                )
            }
        }
        if (state.group != null && !state.held && onCamera != null) {
            CameraControl(state.cameraOn, enabled && state.mediaEnabled, onCamera)
        }
        Box(Modifier.weight(1f), contentAlignment = Alignment.TopCenter) {
            val end = stringResource(if (state.group == null) R.string.call_end_button else R.string.group_call_leave)
            CallButton(Symbols.call_end, end, cs.error, cs.onError, enabled = enabled, onClick = onHangUp)
        }
    }
}

@Composable
private fun RowScope.CameraControl(checked: Boolean, enabled: Boolean, onCamera: () -> Unit) {
    Box(Modifier.weight(1f), contentAlignment = Alignment.TopCenter) {
        ToggleCallButton(
            label = stringResource(R.string.call_video_label),
            checked = checked,
            icon = { _, tint -> SymbolIcon(Symbols.videocam, color = tint, size = 28.dp, fill = checked) },
            enabled = enabled,
            onClick = onCamera,
        )
    }
}

private fun routeIcon(route: AudioRoute): Int = when (route) {
    AudioRoute.Earpiece -> Symbols.phone_in_talk
    AudioRoute.Speaker -> Symbols.volume_up
    AudioRoute.Bluetooth -> Symbols.bluetooth_audio
    AudioRoute.Headset -> Symbols.headphones
}

private fun routeLabel(route: AudioRoute): Int = when (route) {
    AudioRoute.Earpiece -> R.string.call_route_earpiece
    AudioRoute.Speaker -> R.string.call_speaker
    AudioRoute.Bluetooth -> R.string.call_route_bluetooth
    AudioRoute.Headset -> R.string.call_route_headset
}

private val ButtonSize = 64.dp

@Composable
private fun ToggleCallButton(
    label: String,
    checked: Boolean,
    enabled: Boolean,
    icon: @Composable (container: Color, tint: Color) -> Unit,
    onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    LabeledButton(label) {
        FilledTonalIconToggleButton(
            checked = checked,
            onCheckedChange = { onClick() },
            enabled = enabled,
            modifier = Modifier.size(ButtonSize).semantics { contentDescription = label },
            shape = pressShape(interaction, squared = checked),
            interactionSource = interaction,
            colors = IconButtonDefaults.filledTonalIconToggleButtonColors(
                checkedContainerColor = cs.secondary,
                checkedContentColor = cs.onSecondary,
            ),
        ) {
            val container = if (checked) cs.secondary else cs.secondaryContainer
            icon(container, LocalContentColor.current)
        }
    }
}

/** The microphone with its slash drawn in from the top-left corner when muted, and wiped away when not. */
@Composable
private fun MicGlyph(muted: Boolean, tint: Color, container: Color) {
    val slash by animateFloatAsState(if (muted) 1f else 0f, spring(dampingRatio = 0.8f, stiffness = 500f), label = "slash")
    Box(contentAlignment = Alignment.Center) {
        SymbolIcon(Symbols.mic, color = tint, size = 28.dp, fill = muted)
        Canvas(Modifier.size(28.dp)) {
            if (slash <= 0.01f) return@Canvas
            val start = Offset(size.width * 0.16f, size.height * 0.14f)
            val full = Offset(size.width * 0.84f, size.height * 0.86f)
            val end = start + (full - start) * slash
            drawLine(container, start, end, strokeWidth = 5.dp.toPx(), cap = StrokeCap.Round)
            drawLine(tint, start, end, strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
        }
    }
}

/** The route's icon, turning and growing into the next one as the sound moves. */
@Composable
private fun RouteGlyph(route: AudioRoute, tint: Color) {
    AnimatedContent(
        targetState = route,
        transitionSpec = {
            (fadeIn(tween(160)) + scaleIn(spring(dampingRatio = 0.6f, stiffness = 600f), initialScale = 0.4f)) togetherWith
                (fadeOut(tween(120)) + scaleOut(tween(160), targetScale = 0.4f))
        },
        label = "route",
    ) { shown ->
        val turn = remember { Animatable(-40f) }
        LaunchedEffect(Unit) { turn.animateTo(0f, spring(dampingRatio = 0.5f, stiffness = 500f)) }
        SymbolIcon(
            routeIcon(shown),
            color = tint,
            size = 28.dp,
            fill = shown != AudioRoute.Earpiece,
            modifier = Modifier.graphicsLayer { rotationZ = turn.value },
        )
    }
}

@Composable
private fun CallButton(icon: Int, label: String, container: Color, content: Color, enabled: Boolean = true, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    LabeledButton(label) {
        FilledIconButton(
            onClick = onClick,
            enabled = enabled,
            modifier = Modifier.size(ButtonSize).semantics { contentDescription = label },
            shape = pressShape(interaction, squared = false),
            interactionSource = interaction,
            colors = IconButtonDefaults.filledIconButtonColors(containerColor = container, contentColor = content),
        ) {
            SymbolIcon(icon, color = LocalContentColor.current, size = 28.dp, fill = true)
        }
    }
}

/** Round at rest; springs into a rounded square while pressed, and stays one while switched on. */
@Composable
private fun pressShape(interaction: MutableInteractionSource, squared: Boolean): RoundedCornerShape {
    val pressed by interaction.collectIsPressedAsState()
    val corner by animateDpAsState(
        targetValue = when {
            pressed -> 16.dp
            squared -> 20.dp
            else -> ButtonSize / 2
        },
        animationSpec = spring(dampingRatio = 0.6f, stiffness = 800f),
        label = "corner",
    )
    return RoundedCornerShape(corner)
}

@Composable
private fun LabeledButton(label: String, button: @Composable () -> Unit) {
    Column(Modifier.width(ButtonSize + 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        button()
        Spacer(Modifier.height(8.dp))
        Text(
            text = label,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.labelMedium,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun CallScreenPreview(phase: CallPhase, dark: Boolean) {
    val scheme = AccentScheme.of(Color(0xFF6750A4), dark)
    MaterialTheme(colorScheme = scheme) {
        CallScreen(
            state = CallState(
                key = 1,
                peerId = 7,
                outgoing = false,
                video = false,
                phase = phase,
                connectedAt = SystemClock.elapsedRealtime() - 64_000,
                muted = phase == CallPhase.Active,
                peerMuted = phase == CallPhase.Active,
            ),
            name = "Ivan",
            avatarUrl = null,
            route = AudioRoute.Earpiece,
            routes = listOf(AudioRoute.Earpiece, AudioRoute.Speaker),
            onAnswer = {},
            onDecline = {},
            onHangUp = {},
            onResume = {},
            onMute = {},
            onRoute = {},
            onMinimize = {},
            onCamera = {},
        )
    }
}

@androidx.compose.ui.tooling.preview.Preview(name = "Call · active · light", locale = "ru", widthDp = 412, heightDp = 892)
@Composable
private fun CallActiveLightPreview() = CallScreenPreview(CallPhase.Active, dark = false)

@androidx.compose.ui.tooling.preview.Preview(name = "Call · active · dark", locale = "ru", widthDp = 412, heightDp = 892)
@Composable
private fun CallActiveDarkPreview() = CallScreenPreview(CallPhase.Active, dark = true)

@androidx.compose.ui.tooling.preview.Preview(name = "Call · incoming · light", locale = "ru", widthDp = 412, heightDp = 892)
@Composable
private fun CallIncomingLightPreview() = CallScreenPreview(CallPhase.Incoming, dark = false)

@androidx.compose.ui.tooling.preview.Preview(name = "Call · incoming · dark", locale = "ru", widthDp = 360, heightDp = 780)
@Composable
private fun CallIncomingDarkPreview() = CallScreenPreview(CallPhase.Incoming, dark = true)
