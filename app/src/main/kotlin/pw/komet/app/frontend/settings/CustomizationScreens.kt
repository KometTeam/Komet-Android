package pw.komet.app.frontend.settings

import pw.komet.app.frontend.widgets.StopScrollWhenHidden
import pw.komet.app.frontend.widgets.TraceScroll
import pw.komet.app.frontend.widgets.LocalScreenHidden
import pw.komet.app.frontend.widgets.LocalScreenNavigator
import pw.komet.app.frontend.widgets.SettingsDivider
import pw.komet.app.frontend.widgets.launchIfPossible
import androidx.compose.ui.unit.Density
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.CompositionLocalProvider
import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.DisposableEffect
import android.os.Build
import android.view.View
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import kotlin.math.roundToInt
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pw.komet.app.R
import pw.komet.app.core.config.AppFont
import pw.komet.app.core.config.AppFonts
import pw.komet.app.core.config.AppIcon
import pw.komet.app.core.config.AppearanceConfig
import pw.komet.app.core.config.BubbleBehavior
import pw.komet.app.core.diagnostics.FrameTracer
import pw.komet.app.frontend.chats.chat.BubbleCorners
import pw.komet.app.frontend.chats.chat.BubbleShape
import pw.komet.app.frontend.widgets.ColorWheelPicker
import pw.komet.app.frontend.widgets.Haptics
import pw.komet.app.frontend.widgets.KometTopBar
import pw.komet.app.frontend.widgets.LocalShowNotification
import pw.komet.app.frontend.widgets.SettingsCard
import pw.komet.app.frontend.widgets.SettingsToggleTile
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols
import pw.komet.app.ui.theme.AccentScheme
import pw.komet.app.ui.theme.LocalSurfaceTintPreview
import pw.komet.app.ui.theme.finishScheme
import pw.komet.app.ui.theme.SurfaceTintPreviewTheme
import pw.komet.app.core.config.ThemeConfig
import pw.komet.app.core.config.NavigationStyle
import pw.komet.app.ui.theme.UnboundedFontFamily

/**
 * Port of `appearance_screen.dart`, the part that applies here: a small chat that wears the
 * choices as they are made, the accent colour (a wheel with brightness, applied 350 ms after the
 * finger stops; "reset" goes back to the system's), the bubble shape and behaviour, and
 * animations. Deviations: no visual-style card (only Material You is ported, the owner's
 * choice), no message-actions style (the original offers it on iOS only), and no spectrum
 * background, which the owner chose never to port.
 */
@Composable
@OptIn(FlowPreview::class)
fun AppearanceScreen(onBack: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val surfaces = appearanceSurfaces()
    val view = LocalView.current
    val draft = remember { mutableStateOf<Color?>(null) }
    var expanded by remember { mutableStateOf(false) }
    fun commitAccent() {
        val seed = draft.value ?: return
        if (seed != AppearanceConfig.accent) {
            FrameTracer.action("Appearance.accent", "apply")
            AppearanceConfig.chooseAccent(seed)
        }
        draft.value = null
    }
    LaunchedEffect(draft) {
        snapshotFlow { draft.value }.debounce(ACCENT_DEBOUNCE_MILLIS).collect { seed ->
            if (seed != null && draft.value == seed) commitAccent()
        }
    }
    val navigator = LocalScreenNavigator.current
    val leaving by remember(navigator) {
        derivedStateOf { navigator?.closing == true || (navigator?.swipeX ?: 0f) > 0f }
    }
    val editing = !LocalScreenHidden.current.value && !leaving
    DisposableEffect(draft, editing) {
        onDispose { if (editing) commitAccent() }
    }

    Column(Modifier.fillMaxSize().drawBehind { drawRect(surfaces.value.surface) }.safeDrawingPadding()) {
        KometTopBar(title = stringResource(R.string.appearance_title), onBack = onBack)
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val pinPreview = maxHeight >= PinnedPreviewMinHeight
            val scroll = rememberLazyListState()
            StopScrollWhenHidden(scroll)
            TraceScroll("Appearance", scroll)
            PreferHighRefreshWhileScrolling(scroll)
            Column(Modifier.fillMaxSize()) {
                if (pinPreview) {
                    Box(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp)) {
                        ChatPreview(draft)
                    }
                }
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    state = scroll,
                    contentPadding = PaddingValues(
                        start = 16.dp, end = 16.dp, top = if (pinPreview) 16.dp else 12.dp, bottom = 24.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (!pinPreview) {
                        item(key = "preview") { ChatPreview(draft) }
                    }
                    item(key = "accent") {
                        val accent = draft.value ?: AppearanceConfig.accent
                        val primary = cs.primary
                        AccentCard(
                            swatch = accent ?: primary,
                            system = accent == null,
                            expanded = expanded,
                            wheelColor = accent ?: remember(primary) { withFullBrightness(primary) },
                            onToggle = {
                                Haptics.tap(view)
                                expanded = !expanded
                            },
                            onColor = { selected ->
                                FrameTracer.action("Appearance.accent", "input")
                                draft.value = selected.takeUnless { it == AppearanceConfig.accent }
                            },
                            onReset = {
                                Haptics.selection(view)
                                draft.value = null
                                FrameTracer.action("Appearance.accent", "reset")
                                AppearanceConfig.chooseAccent(null)
                            },
                        )
                    }
                    item(key = "surfaceTint") { SurfaceTintCard(view) }
                    item(key = "bubbleRadius") { BubbleRadiusCard(view) }
                    item(key = "bubbleBehavior") {
                        ChoiceCard(
                            title = stringResource(R.string.appearance_bubble_behavior_title),
                            subtitle = stringResource(R.string.appearance_bubble_behavior_subtitle),
                            options = listOf(
                                Triple(BubbleBehavior.Mutable, stringResource(R.string.appearance_bubble_behavior_mutable), Symbols.auto_fix),
                                Triple(BubbleBehavior.Immutable, stringResource(R.string.appearance_bubble_behavior_immutable), Symbols.lock),
                            ),
                            selected = AppearanceConfig.bubbleBehavior,
                        ) {
                            Haptics.selection(view)
                            AppearanceConfig.chooseBubbleBehavior(it)
                        }
                    }
                    item(key = "navigation") {
                        ChoiceCard(
                            title = stringResource(R.string.appearance_navigation_title),
                            subtitle = stringResource(R.string.appearance_navigation_subtitle),
                            options = listOf(
                                Triple(NavigationStyle.Tabs, stringResource(R.string.appearance_navigation_tabs), Symbols.more_horiz),
                                Triple(NavigationStyle.SideMenu, stringResource(R.string.appearance_navigation_side_menu), Symbols.menu),
                            ),
                            selected = AppearanceConfig.navigation,
                        ) {
                            Haptics.selection(view)
                            AppearanceConfig.chooseNavigation(it)
                        }
                    }
                    if (AppearanceConfig.navigation == NavigationStyle.Tabs) {
                        item(key = "tabOptions") {
                            AppearanceToggleCard {
                                SettingsToggleTile(
                                    icon = Symbols.call,
                                    label = stringResource(R.string.appearance_tab_calls),
                                    subtitle = stringResource(R.string.appearance_tab_calls_hint),
                                    value = AppearanceConfig.callsTab,
                                    onChanged = {
                                        Haptics.selection(view)
                                        AppearanceConfig.chooseCallsTab(it)
                                    },
                                )
                                SettingsDivider()
                                SettingsToggleTile(
                                    icon = Symbols.person_pin,
                                    label = stringResource(R.string.appearance_tab_contacts),
                                    subtitle = stringResource(R.string.appearance_tab_contacts_hint),
                                    value = AppearanceConfig.contactsTab,
                                    onChanged = {
                                        Haptics.selection(view)
                                        AppearanceConfig.chooseContactsTab(it)
                                    },
                                )
                                SettingsDivider()
                                SettingsToggleTile(
                                    icon = Symbols.search,
                                    label = stringResource(R.string.appearance_bottom_search),
                                    subtitle = stringResource(R.string.appearance_bottom_search_hint),
                                    value = AppearanceConfig.bottomSearch,
                                    onChanged = {
                                        Haptics.selection(view)
                                        AppearanceConfig.chooseBottomSearch(it)
                                    },
                                )
                                if (AppearanceConfig.bottomSearch) {
                                    SettingsDivider()
                                    SettingsToggleTile(
                                        icon = Symbols.settings,
                                        label = stringResource(R.string.appearance_keep_settings_tab),
                                        subtitle = stringResource(R.string.appearance_keep_settings_tab_hint),
                                        value = AppearanceConfig.showSettingsTabWithSearch,
                                        onChanged = {
                                            Haptics.selection(view)
                                            AppearanceConfig.chooseShowSettingsTabWithSearch(it)
                                        },
                                    )
                                }
                                SettingsDivider()
                                SettingsToggleTile(
                                    icon = Symbols.width_normal,
                                    label = stringResource(R.string.appearance_compact_bar),
                                    subtitle = stringResource(R.string.appearance_compact_bar_hint),
                                    value = AppearanceConfig.compactBar,
                                    onChanged = {
                                        Haptics.selection(view)
                                        AppearanceConfig.chooseCompactBar(it)
                                    },
                                )
                                SettingsDivider()
                                SettingsToggleTile(
                                    icon = Symbols.animation,
                                    label = stringResource(R.string.appearance_show_intermediate_tabs),
                                    subtitle = stringResource(R.string.appearance_show_intermediate_tabs_hint),
                                    value = AppearanceConfig.showIntermediateTabs,
                                    enabled = AppearanceConfig.motion,
                                    onChanged = {
                                        Haptics.selection(view)
                                        AppearanceConfig.chooseShowIntermediateTabs(it)
                                    },
                                )
                            }
                        }
                    }
                    item(key = "motion") {
                        AppearanceToggleCard {
                            SettingsToggleTile(
                                icon = Symbols.animation,
                                label = stringResource(R.string.appearance_animations_title),
                                subtitle = stringResource(R.string.appearance_animations_subtitle),
                                value = AppearanceConfig.motion,
                                onChanged = {
                                    Haptics.selection(view)
                                    AppearanceConfig.chooseMotion(it)
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun appearanceSurfaces(): State<ColorScheme> {
    if (!LocalScreenHidden.current.value) LocalSurfaceTintPreview.current?.let { return it }
    return rememberUpdatedState(MaterialTheme.colorScheme)
}

@Composable
private fun AppearanceToggleCard(content: @Composable ColumnScope.() -> Unit) {
    // Material switches use surface colors for the unchecked track and disabled states.
    SurfaceTintPreviewTheme(visible = !LocalScreenHidden.current.value) { SettingsCard(content) }
}

@Composable
private fun PreferHighRefreshWhileScrolling(scroll: ScrollableState) {
    if (Build.VERSION.SDK_INT < 35 || !scroll.isScrollInProgress || LocalScreenHidden.current.value) return
    val view = LocalView.current
    DisposableEffect(view) {
        val previousRate = view.requestedFrameRate
        view.requestedFrameRate = View.REQUESTED_FRAME_RATE_CATEGORY_HIGH
        onDispose { view.requestedFrameRate = previousRate }
    }
}

/**
 * The preview stays pinned above the settings, as the original's does, only where it leaves most of
 * the screen to them; on a short screen (a phone sideways, a split window) it scrolls away with them.
 */
private val PinnedPreviewMinHeight = 640.dp

private const val ACCENT_DEBOUNCE_MILLIS = 350L

private fun withFullBrightness(color: Color): Color {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(android.graphics.Color.argb(255, (color.red * 255).toInt(), (color.green * 255).toInt(), (color.blue * 255).toInt()), hsv)
    hsv[2] = 1f
    return Color(android.graphics.Color.HSVToColor(hsv))
}

/** The original's `_ChatPreview`: two bubbles of one's own and three of the other side's. */
@Composable
private fun ChatPreview(draft: State<Color?>) {
    val surfaces = appearanceSurfaces()
    val hasDraft by remember(draft) { derivedStateOf { draft.value != null } }
    val scheme = if (hasDraft && !LocalScreenHidden.current.value) {
        val current = surfaces.value
        val dark = current.surface.luminance() < 0.5f
        val amoled = ThemeConfig.amoled
        val tint = AppearanceConfig.visibleSurfaceTint
        produceState(current, draft, dark, amoled, tint) {
            // Complete one palette at a time. While it runs, only the newest input is needed.
            snapshotFlow { draft.value }.collect { seed ->
                if (seed != null) {
                    value = withContext(Dispatchers.Default) { finishScheme(AccentScheme.of(seed, dark), dark, amoled, tint) }
                }
            }
        }
    } else surfaces
    val messages = listOf(
        Triple(stringResource(R.string.appearance_preview_hello), true, BubbleShape.Top),
        Triple(stringResource(R.string.appearance_preview_how_is_it), true, BubbleShape.Bottom),
        Triple(stringResource(R.string.appearance_preview_hello), false, BubbleShape.Top),
        Triple(stringResource(R.string.appearance_preview_hmm), false, BubbleShape.Middle),
        Triple(stringResource(R.string.appearance_preview_not_bad), false, BubbleShape.Bottom),
    )
    val textColor by remember(scheme) {
        derivedStateOf { if (scheme.value.surface.luminance() < 0.5f) Color.White else Color.Black }
    }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .drawBehind { drawRect(scheme.value.surfaceContainerLow) }
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        messages.forEachIndexed { index, (text, isMe, shape) ->
            if (index > 0) Spacer(Modifier.height(if (shape == BubbleShape.Top) 6.dp else 2.dp))
            Box(Modifier.fillMaxWidth(), contentAlignment = if (isMe) Alignment.CenterEnd else Alignment.CenterStart) {
                Text(
                    text,
                    color = textColor,
                    fontSize = 15.sp,
                    lineHeight = 19.5.sp,
                    modifier = Modifier
                        .widthIn(max = 220.dp)
                        .drawWithCache {
                            val corners = BubbleCorners.of(shape, isMe, AppearanceConfig.bubbleRadius, AppearanceConfig.bubbleBehavior)
                            val outline = corners.toShape().createOutline(size, layoutDirection, this)
                            onDrawBehind {
                                val colors = scheme.value
                                drawOutline(outline, if (isMe) colors.primaryContainer else colors.surfaceContainerHighest)
                            }
                        }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun AccentCard(
    swatch: Color,
    system: Boolean,
    expanded: Boolean,
    wheelColor: Color,
    onToggle: () -> Unit,
    onColor: (Color) -> Unit,
    onReset: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val turn by animateFloatAsState(if (expanded) 180f else 0f, tween(200), label = "accentChevron")
    Panel(padding = PaddingValues(0.dp), surfaces = appearanceSurfaces()) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggle)
                .padding(start = 20.dp, end = 16.dp, top = 16.dp, bottom = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(28.dp).background(swatch, CircleShape).border(1.dp, cs.outlineVariant.copy(alpha = 0.5f), CircleShape))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                CardTitle(stringResource(R.string.appearance_accent_color_title))
                Spacer(Modifier.height(2.dp))
                CardSubtitle(stringResource(if (system) R.string.appearance_accent_color_system else R.string.appearance_accent_color_subtitle))
            }
            SymbolIcon(Symbols.expand_more, color = cs.onSurfaceVariant, size = 24.dp, modifier = Modifier.graphicsLayer { rotationZ = turn })
        }
        Column(Modifier.fillMaxWidth().animateContentSize(tween(220))) {
            if (expanded) {
                Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 24.dp)) {
                    ColorWheelPicker(color = wheelColor, onChanged = onColor, minBrightness = AccentScheme.MIN_BRIGHTNESS)
                    Spacer(Modifier.height(20.dp))
                    FilledTonalButton(onClick = onReset, enabled = !system, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                        SymbolIcon(Symbols.auto_awesome, color = if (system) cs.onSurface.copy(alpha = 0.38f) else cs.onSecondaryContainer, size = 18.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(if (system) R.string.appearance_accent_color_system_active else R.string.appearance_accent_color_reset))
                    }
                }
            }
        }
    }
}

/**
 * "Background tint" (deviation, the owner's): how far the backgrounds and cards take the accent,
 * in steps of 5 %, the whole app following while it is dragged and the value kept on release.
 * AMOLED keeps its black, so the card says so instead of offering a slider that does nothing.
 */
@Composable
private fun SurfaceTintCard(view: android.view.View) {
    val cs = MaterialTheme.colorScheme
    val tint = AppearanceConfig.visibleSurfaceTint
    val percent = (tint * 100).roundToInt()
    val edit = rememberSliderEdit("Appearance.surfaceTint", AppearanceConfig::chooseSurfaceTint)
    val amoledDark = ThemeConfig.amoled && cs.surface.luminance() < 0.5f
    Panel(padding = PaddingValues(start = 20.dp, end = 12.dp, top = 20.dp, bottom = 12.dp), surfaces = appearanceSurfaces()) {
        Box(Modifier.padding(end = 8.dp)) {
            Column {
                CardTitle(stringResource(R.string.appearance_surface_tint_title))
                Spacer(Modifier.height(4.dp))
                CardSubtitle(stringResource(if (amoledDark) R.string.appearance_surface_tint_amoled else R.string.appearance_surface_tint_subtitle))
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(18.dp).border(2.dp, cs.onSurfaceVariant, CircleShape))
            Slider(
                value = tint,
                onValueChange = {
                    val next = (it * 100 / TINT_STEP).roundToInt() * TINT_STEP / 100f
                    if (next != AppearanceConfig.visibleSurfaceTint) {
                        Haptics.handleMove(view)
                        edit.update(next)
                    }
                },
                onValueChangeFinished = edit::finish,
                enabled = !amoledDark,
                modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
            )
            Box(Modifier.size(18.dp).background(cs.primary, CircleShape))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("$percent %", color = cs.onSurface, fontSize = 15.sp, fontWeight = FontWeight.W700)
            Spacer(Modifier.weight(1f))
            TextButton(
                onClick = {
                    Haptics.selection(view)
                    edit.reset(0f)
                },
                enabled = tint > 0f && !amoledDark,
            ) { Text(stringResource(R.string.font_settings_reset)) }
        }
    }
}

private const val TINT_STEP = 5

private class SliderEdit(private val control: String, private val choose: (Float, Boolean) -> Unit) {
    private var pending: Float? = null

    fun update(value: Float) {
        FrameTracer.action(control, "input")
        pending = value
        choose(value, false)
    }

    fun finish() {
        val value = pending ?: return
        pending = null
        FrameTracer.action(control, "apply")
        choose(value, true)
    }

    fun reset(value: Float) {
        FrameTracer.action(control, "reset")
        pending = null
        choose(value, true)
    }
}

@Composable
private fun rememberSliderEdit(control: String, choose: (Float, Boolean) -> Unit): SliderEdit {
    val edit = remember(control, choose) { SliderEdit(control, choose) }
    DisposableEffect(edit, LocalScreenHidden.current.value) {
        onDispose(edit::finish)
    }
    return edit
}

/**
 * Message shape as a slider (deviation, the owner's: the original offers two shapes, TG Mobile
 * at 20 dp and TG Desktop at 4): any corner from square to 28 dp, a tick under each finger
 * step, the chat above following while it is dragged and the value kept on release.
 */
@Composable
private fun BubbleRadiusCard(view: android.view.View) {
    val cs = MaterialTheme.colorScheme
    val radius = AppearanceConfig.bubbleRadius
    val edit = rememberSliderEdit("Appearance.bubbleRadius", AppearanceConfig::chooseBubbleRadius)
    val isDefault = radius == AppearanceConfig.DEFAULT_BUBBLE_RADIUS
    Panel(padding = PaddingValues(start = 20.dp, end = 12.dp, top = 20.dp, bottom = 12.dp), surfaces = appearanceSurfaces()) {
        Box(Modifier.padding(end = 8.dp)) {
            Column {
                CardTitle(stringResource(R.string.appearance_bubble_shape_title))
                Spacer(Modifier.height(4.dp))
                CardSubtitle(stringResource(R.string.appearance_bubble_shape_subtitle))
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(18.dp).border(2.dp, cs.onSurfaceVariant, RoundedCornerShape(2.dp)))
            Slider(
                value = radius,
                onValueChange = {
                    val next = it.toInt().toFloat()
                    if (next != AppearanceConfig.bubbleRadius) {
                        Haptics.handleMove(view)
                        edit.update(next)
                    }
                },
                onValueChangeFinished = edit::finish,
                valueRange = AppearanceConfig.MIN_BUBBLE_RADIUS..AppearanceConfig.MAX_BUBBLE_RADIUS,
                modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
            )
            Box(Modifier.size(18.dp).border(2.dp, cs.onSurfaceVariant, RoundedCornerShape(9.dp)))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${radius.toInt()} dp", color = cs.onSurface, fontSize = 15.sp, fontWeight = FontWeight.W700)
            Spacer(Modifier.weight(1f))
            TextButton(
                onClick = {
                    Haptics.selection(view)
                    edit.reset(AppearanceConfig.DEFAULT_BUBBLE_RADIUS)
                },
                enabled = !isDefault,
            ) { Text(stringResource(R.string.font_settings_reset)) }
        }
    }
}

@Composable
private fun <T> ChoiceCard(title: String, subtitle: String, options: List<Triple<T, String, Int>>, selected: T, onSelect: (T) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val surfaces = appearanceSurfaces()
    Panel(surfaces = surfaces) {
        CardTitle(title)
        Spacer(Modifier.height(4.dp))
        CardSubtitle(subtitle)
        Spacer(Modifier.height(16.dp))
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            options.forEachIndexed { index, (value, label, icon) ->
                val chosen = value == selected
                SegmentedButton(
                    selected = chosen,
                    onClick = { if (!chosen) onSelect(value) },
                    colors = if (chosen) SegmentedButtonDefaults.colors() else {
                        SegmentedButtonDefaults.colors(inactiveContainerColor = surfaces.value.surface)
                    },
                    shape = SegmentedButtonDefaults.itemShape(index, options.size),
                    icon = { SymbolIcon(icon, color = if (chosen) cs.onSecondaryContainer else cs.onSurface, size = 18.dp) },
                ) { Text(label, maxLines = 1) }
            }
        }
    }
}

@Composable
private fun Panel(
    padding: PaddingValues = PaddingValues(20.dp),
    surfaces: State<ColorScheme>? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val background = if (surfaces == null) {
        Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh)
    } else {
        Modifier.drawBehind { drawRect(surfaces.value.surfaceContainerHigh) }
    }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .then(background)
            .padding(padding),
        content = content,
    )
}

@Composable
private fun CardTitle(text: String) {
    Text(text, color = MaterialTheme.colorScheme.onSurface, fontSize = 16.sp, fontWeight = FontWeight.W700)
}

@Composable
private fun CardSubtitle(text: String) {
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text.uppercase(),
        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.72f),
        fontSize = 13.sp,
        fontWeight = FontWeight.W600,
        letterSpacing = 0.8.sp,
        modifier = Modifier.padding(start = 6.dp),
    )
}

/**
 * Port of `font_settings_screen.dart`: a preview in the chosen font, the system font, Inter and
 * Unbounded, the families added (each with a bin), "Add font" — a Google Fonts name or address,
 * or a file — and the size, 60–135 % in 5 % steps, followed while dragged and kept on release.
 */
@Composable
fun FontSettingsScreen(onBack: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val showNotification = LocalShowNotification.current
    var adding by remember { mutableStateOf(false) }
    var dialog by remember { mutableStateOf(false) }
    val invalid = stringResource(R.string.font_settings_invalid_input)
    val notFound = stringResource(R.string.font_settings_font_not_found)
    val added = stringResource(R.string.font_settings_font_added)
    val removed = stringResource(R.string.font_settings_font_removed)
    val notAFont = stringResource(R.string.font_settings_not_a_font)
    val currentId = AppearanceConfig.fontId

    fun applyAdded(family: String) {
        AppearanceConfig.chooseFont(AppFonts.customId(family))
        Haptics.send(view)
        showNotification(added.format(family))
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        adding = true
        scope.launch {
            val family = runCatching {
                withContext(Dispatchers.IO) {
                    val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                        ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null } ?: "font.ttf"
                    val bytes = context.contentResolver.openInputStream(uri)?.use(AppFonts::readFont)
                    bytes?.let { AppFonts.addFromFile(context, it, name) }
                }
            }.getOrNull()
            adding = false
            if (family == null) showNotification(notAFont) else applyAdded(family)
        }
    }

    fun addByName(input: String) {
        val family = AppFonts.familyFromInput(input)
        if (family == null) {
            showNotification(invalid)
            return
        }
        adding = true
        scope.launch {
            val result = AppFonts.addFromGoogle(context, family)
            adding = false
            if (result == null) showNotification(notFound.format(family)) else applyAdded(result)
        }
    }

    Column(Modifier.fillMaxSize().background(cs.surface).statusBarsPadding()) {
        KometTopBar(title = stringResource(R.string.font_settings_title), onBack = onBack)
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 120.dp),
        ) {
            FontPreview(AppFonts.resolve(currentId))
            Spacer(Modifier.height(28.dp))
            SectionLabel(stringResource(R.string.font_settings_section_font))
            Spacer(Modifier.height(14.dp))
            AppFonts.builtIn.forEach { font ->
                FontOption(font, selected = font.id == currentId, onTap = {
                    if (font.id != currentId) {
                        Haptics.selection(view)
                        AppearanceConfig.chooseFont(font.id)
                    }
                })
                Spacer(Modifier.height(8.dp))
            }
            AppFonts.custom.forEach { family ->
                val font = AppFonts.resolve(AppFonts.customId(family))
                FontOption(
                    font,
                    selected = font.id == currentId,
                    onTap = {
                        if (font.id != currentId) {
                            Haptics.selection(view)
                            AppearanceConfig.chooseFont(font.id)
                        }
                    },
                    onDelete = {
                        scope.launch {
                            AppFonts.remove(context, family)
                            if (AppearanceConfig.fontId == font.id) AppearanceConfig.chooseFont(AppFonts.SYSTEM)
                            showNotification(removed.format(family))
                        }
                    },
                )
                Spacer(Modifier.height(8.dp))
            }
            Spacer(Modifier.height(4.dp))
            OutlinedButton(
                onClick = { dialog = true },
                enabled = !adding,
                shape = RoundedCornerShape(50),
                contentPadding = PaddingValues(vertical = 14.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                SymbolIcon(if (adding) Symbols.hourglass_top else Symbols.add, color = cs.primary, size = 20.dp)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(if (adding) R.string.font_settings_loading else R.string.font_settings_add_font_title), fontSize = 15.sp)
            }
            Spacer(Modifier.height(30.dp))
            SectionLabel(stringResource(R.string.font_settings_section_font_size))
            Spacer(Modifier.height(6.dp))
            FontSizeControl(view)
        }
    }

    if (dialog) {
        AddFontDialog(
            onDismiss = { dialog = false },
            onName = {
                dialog = false
                addByName(it)
            },
            onFile = {
                dialog = false
                if (!picker.launchIfPossible(arrayOf("*/*"))) showNotification(context.getString(R.string.no_app_for_action))
            },
        )
    }
}

@Composable
private fun FontPreview(font: AppFont) {
    val cs = MaterialTheme.colorScheme
    Panel(padding = PaddingValues(24.dp)) {
        Text(
            stringResource(R.string.font_settings_preview_label),
            color = cs.primary,
            fontSize = 12.sp,
            fontWeight = FontWeight.W700,
            letterSpacing = 1.2.sp,
        )
        Spacer(Modifier.height(16.dp))
        Text(
            stringResource(R.string.font_settings_sample_text),
            style = TextStyle(fontFamily = font.family, fontSize = 22.sp, fontWeight = FontWeight.W600, lineHeight = 27.5.sp, color = cs.onSurface),
        )
        Spacer(Modifier.height(10.dp))
        Text(FONT_SAMPLE, style = TextStyle(fontFamily = font.family, fontSize = 15.sp, color = cs.onSurfaceVariant))
    }
}

private const val FONT_SAMPLE = "The quick brown fox 0123"

@Composable
private fun FontOption(font: AppFont, selected: Boolean, onTap: () -> Unit, onDelete: (() -> Unit)? = null) {
    val cs = MaterialTheme.colorScheme
    val label = if (font.isSystem) stringResource(R.string.font_settings_system) else font.label
    val icon = when {
        selected -> Symbols.check_circle
        font.isSystem -> Symbols.smartphone
        else -> Symbols.font_download
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        val colors = if (selected) ButtonDefaults.buttonColors() else ButtonDefaults.filledTonalButtonColors()
        val content = if (selected) cs.onPrimary else cs.onSecondaryContainer
        Button(
            onClick = onTap,
            colors = colors,
            shape = RoundedCornerShape(50),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
            modifier = Modifier.weight(1f),
        ) {
            SymbolIcon(icon, color = content, size = 20.dp, fill = selected)
            Spacer(Modifier.width(8.dp))
            Text(label, style = TextStyle(fontFamily = font.family, fontSize = 16.sp), color = content)
        }
        if (onDelete != null) {
            Spacer(Modifier.width(8.dp))
            IconButton(onClick = onDelete) { SymbolIcon(Symbols.delete, color = cs.onSurfaceVariant) }
        }
    }
}

/**
 * The slider applies the scale while it is dragged, and the scale is part of [LocalDensity]: a
 * slider under the changed density restarted its gesture at every step, so it moved one notch
 * per touch. It is measured in dp only, so it keeps a density with no font scale.
 */
@Composable
private fun FontSizeControl(view: android.view.View) {
    val cs = MaterialTheme.colorScheme
    val scale = AppearanceConfig.fontScale
    val isDefault = kotlin.math.abs(scale - AppearanceConfig.DEFAULT_FONT_SCALE) < 0.001f
    val steps = ((AppearanceConfig.MAX_FONT_SCALE - AppearanceConfig.MIN_FONT_SCALE) / 0.05f).toInt() - 1
    Panel(padding = PaddingValues(start = 20.dp, end = 12.dp, top = 16.dp, bottom = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("А", color = cs.onSurfaceVariant, fontSize = 14.sp)
            val pixels = LocalDensity.current.density
            val fixedDensity = remember(pixels) { Density(pixels, 1f) }
            CompositionLocalProvider(LocalDensity provides fixedDensity) {
                Slider(
                    value = scale,
                    onValueChange = { AppearanceConfig.chooseFontScale(it, persist = false) },
                    onValueChangeFinished = {
                        Haptics.selection(view)
                        AppearanceConfig.chooseFontScale(AppearanceConfig.fontScale)
                    },
                    valueRange = AppearanceConfig.MIN_FONT_SCALE..AppearanceConfig.MAX_FONT_SCALE,
                    steps = steps,
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                )
            }
            Text("А", color = cs.onSurfaceVariant, fontSize = 24.sp)
        }
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${(scale * 100).toInt()}%", color = cs.onSurface, fontSize = 15.sp, fontWeight = FontWeight.W700)
            Spacer(Modifier.weight(1f))
            TextButton(
                onClick = {
                    Haptics.selection(view)
                    AppearanceConfig.chooseFontScale(AppearanceConfig.DEFAULT_FONT_SCALE)
                },
                enabled = !isDefault,
            ) { Text(stringResource(R.string.font_settings_reset)) }
        }
    }
}

@Composable
private fun AddFontDialog(onDismiss: () -> Unit, onName: (String) -> Unit, onFile: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    var input by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = cs.surfaceContainerHigh,
        shape = RoundedCornerShape(24.dp),
        title = {
            Text(
                stringResource(R.string.font_settings_add_font_title),
                fontFamily = UnboundedFontFamily,
                fontWeight = FontWeight.W600,
                fontSize = 18.sp,
                color = cs.onSurface,
            )
        },
        text = {
            Column {
                Text(stringResource(R.string.font_settings_add_font_description), color = cs.onSurfaceVariant, fontSize = 13.sp, lineHeight = 17.5.sp)
                Spacer(Modifier.height(18.dp))
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    singleLine = true,
                    placeholder = { Text("fonts.google.com/specimen/Roboto") },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(16.dp))
                OutlinedButton(onClick = onFile, modifier = Modifier.fillMaxWidth()) {
                    SymbolIcon(Symbols.upload_file, color = cs.primary, size = 20.dp)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.font_settings_pick_file))
                }
                Spacer(Modifier.height(6.dp))
                Text(stringResource(R.string.font_settings_pick_file_hint), color = cs.outline, fontSize = 12.sp)
            }
        },
        confirmButton = {
            Button(onClick = { input.trim().takeIf { it.isNotEmpty() }?.let(onName) ?: onDismiss() }) {
                Text(stringResource(R.string.font_settings_add_font_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.font_settings_cancel), color = cs.onSurfaceVariant) }
        },
    )
}

/**
 * Port of `app_icon_screen.dart`: the two icons with their previews. Choosing one swaps the
 * launcher aliases ([AppIcon]) and, as in the original, closes the app 250 ms later so the
 * launcher picks up the new icon.
 */
@Composable
fun AppIconScreen(onBack: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val view = LocalView.current
    val showNotification = LocalShowNotification.current
    var current by remember { mutableStateOf(AppIcon.current(context)) }
    val changed = stringResource(R.string.app_icon_screen_changed)
    val failed = stringResource(R.string.app_icon_screen_change_failed)
    LaunchedEffect(Unit) { current = AppIcon.current(context) }

    Column(Modifier.fillMaxSize().background(cs.surface).statusBarsPadding()) {
        KometTopBar(title = stringResource(R.string.app_icon_screen_title), onBack = onBack)
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 120.dp),
        ) {
            Panel(padding = PaddingValues(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 12.dp)) {
                CardTitle(stringResource(R.string.app_icon_screen_appearance))
                Spacer(Modifier.height(4.dp))
                Text(stringResource(R.string.app_icon_screen_hint), color = cs.onSurfaceVariant, fontSize = 13.sp, lineHeight = 17.5.sp)
                Spacer(Modifier.height(12.dp))
                AppIcon.entries.forEach { icon ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable {
                                if (icon == current) return@clickable
                                Haptics.selection(view)
                                runCatching { AppIcon.apply(context, icon) }
                                    .onSuccess {
                                        current = icon
                                        showNotification(changed.format(icon.title))
                                        Handler(Looper.getMainLooper()).postDelayed({ (context as? Activity)?.finishAndRemoveTask() }, CLOSE_DELAY_MILLIS)
                                    }
                                    .onFailure { showNotification(failed.format(it.message ?: it.javaClass.simpleName)) }
                            }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Image(
                            painterResource(icon.preview),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(56.dp).clip(RoundedCornerShape(14.dp)),
                        )
                        Spacer(Modifier.width(16.dp))
                        Text(icon.title, color = cs.onSurface, fontSize = 16.sp, fontWeight = FontWeight.W600, modifier = Modifier.weight(1f))
                        RadioButton(selected = icon == current, onClick = null)
                    }
                }
            }
        }
    }
}

private const val CLOSE_DELAY_MILLIS = 250L
