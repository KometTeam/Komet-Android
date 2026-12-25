package pw.komet.app.frontend.chats.chat.stickers

import pw.komet.app.frontend.widgets.PauseAnimationsWhile
import pw.komet.app.frontend.widgets.GRID_FPS
import pw.komet.app.frontend.widgets.ContentLottie
import androidx.compose.animation.core.RepeatMode
import pw.komet.app.frontend.widgets.SegmentedPillToggle
import pw.komet.app.data.animoji.Animoji
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import kotlin.math.roundToInt
import androidx.compose.ui.unit.offset
import androidx.compose.ui.layout.layout
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.rememberLottieComposition
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import pw.komet.app.R
import pw.komet.app.core.config.EmojiKeywordIndex
import pw.komet.app.data.stickers.Sticker
import pw.komet.app.data.stickers.StickerShelf
import pw.komet.app.frontend.LocalAccountSession
import pw.komet.app.frontend.widgets.ConfirmCard
import pw.komet.app.frontend.widgets.EmptyState
import pw.komet.app.frontend.widgets.LoadingState
import pw.komet.app.frontend.widgets.LocalShowNotification
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols
import pw.komet.app.frontend.widgets.unclippedBounds

/** A run of stickers under one heading, and the tab that jumps to it. */
private data class StickerSection(
    val key: String,
    val title: String,
    val stickerIds: List<Long>,
    val icon: Int? = null,
    val iconUrl: String? = null,
    val clearable: Boolean = false,
)

/**
 * The sticker panel, a port of the original's `StickerPanel` in its stickers mode: a strip of
 * tabs (pinned, recent, then each pack by its cover), and under it one grid with the search
 * field on top and every section after it — a tap on a tab scrolls to its section, scrolling
 * moves the tab. A section loads its stickers as it comes into view and shows shimmering cells
 * meanwhile. Search finds stickers by the emoji they are tagged with, through the same keyword
 * index the reaction picker uses. The handle on top drags the panel taller.
 *
 * A long press lifts the sticker under the finger into [peek]; sliding the finger moves it to
 * the next one, and letting go leaves its actions open.
 *
 * Under it all, the original's toggle bar: the settings and the pack catalogue at its ends
 * (stickers mode only) and the emoji/stickers pill between them; the emoji mode is
 * [EmojiPanel]. Not ported: the "choosing a sticker" activity sent while the panel is open.
 */
@OptIn(FlowPreview::class)
@Composable
fun StickerPanel(
    state: StickerPanelState,
    peek: StickerPeekState,
    onSend: (Sticker) -> Unit,
    onEmoji: (Animoji) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenSets: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val density = LocalDensity.current
    val repository = LocalAccountSession.current.stickers
    val shelf by repository.shelf.collectAsStateWithLifecycle()
    val sets by repository.sets.collectAsStateWithLifecycle()
    val stickers = repository.stickers.collectAsStateWithLifecycle()
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { failed = !repository.ensureLoaded() }

    val pinnedTitle = stringResource(R.string.sticker_panel_pinned)
    val recentTitle = stringResource(R.string.emoji_panel_recent)
    val sections = remember(shelf, sets) { sectionsOf(shelf, sets, pinnedTitle, recentTitle) }

    val imeInsets = WindowInsets.ime
    PauseAnimationsWhile { state.reveal.isRunning || state.expand.isRunning }
    val barInsets = WindowInsets.navigationBars

    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Sticker>?>(null) }
    val focus = LocalFocusManager.current
    val searchFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        snapshotFlow { query.trim() }
            .distinctUntilChanged()
            .debounce(SEARCH_DEBOUNCE_MILLIS)
            .collect { text ->
                if (text.isEmpty()) {
                    results = null
                    return@collect
                }
                results = null
                EmojiKeywordIndex.ensureLoaded(context)
                repository.ensureAllStickers()
                results = repository.searchByTags(EmojiKeywordIndex.search(text))
            }
    }
    LaunchedEffect(state.searching) {
        if (!state.searching && query.isNotEmpty()) query = ""
    }
    fun clearSearch() {
        query = ""
        focus.clearFocus()
        state.searchOpened(false)
    }

    var confirmClear by remember { mutableStateOf(false) }
    val showNotification = LocalShowNotification.current
    val clearFailed = stringResource(R.string.sticker_panel_clear_recent_failed)
    val scope = rememberCoroutineScope()

    Column(
        Modifier
            .fillMaxWidth()
            .wrapContentHeight(align = Alignment.Top, unbounded = true)
            .layout { measurable, constraints ->
                val height = state.currentHeight().roundToInt().coerceAtLeast(0)
                val placeable = measurable.measure(constraints.copy(minHeight = height, maxHeight = height))
                layout(placeable.width, height) { placeable.place(0, 0) }
            }
            .background(cs.surface)
            .layout { measurable, constraints ->
                val bar = barInsets.getBottom(this)
                val bottom = if (state.searching) maxOf(imeInsets.getBottom(this), bar) else bar
                val placeable = measurable.measure(constraints.offset(vertical = -bottom))
                layout(placeable.width, placeable.height + bottom) { placeable.place(0, 0) }
            },
    ) {
        if (!state.searching) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(RESIZE_HANDLE_HEIGHT)
                    .pointerInput(state) {
                        detectVerticalDragGestures { change, dragAmount ->
                            change.consume()
                            state.resizeBy(-dragAmount)
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .size(width = 38.dp, height = 4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(cs.onSurfaceVariant.copy(alpha = 0.35f)),
                )
            }
        }
        Box(Modifier.weight(1f)) {
            if (state.emojiMode) {
                EmojiPanel(onEmoji)
            } else when {
                shelf == null && !failed -> LoadingState(Modifier.fillMaxSize())
                failed || sections.isEmpty() -> EmptyState(
                    stringResource(if (failed) R.string.sticker_panel_load_failed else R.string.sticker_panel_empty),
                    Modifier.fillMaxSize(),
                )
                else -> BoxWithConstraints(Modifier.fillMaxSize()) {
                    val columns = (maxWidth.value / CELL_TARGET_DP).toInt().coerceIn(4, 8)
                    val grid = rememberLazyGridState()
                    PauseAnimationsWhile { grid.isScrollInProgress }
                    val tabs = rememberLazyListState()
                    val headerIndex = remember(sections) {
                        var index = 1
                        sections.map { section -> index.also { index += 1 + section.stickerIds.size } }
                    }
                    val selected by remember(headerIndex) {
                        derivedStateOf {
                            val first = grid.firstVisibleItemIndex
                            headerIndex.indexOfLast { it <= first + 1 }.coerceAtLeast(0)
                        }
                    }
                    LaunchedEffect(selected) {
                        val layout = tabs.layoutInfo
                        val shown = layout.visibleItemsInfo.any {
                            it.index == selected && it.offset >= 0 && it.offset + it.size <= layout.viewportEndOffset
                        }
                        if (!shown && sections.isNotEmpty()) tabs.animateScrollToItem((selected - 1).coerceIn(0, sections.lastIndex))
                    }
                    Column(Modifier.fillMaxSize()) {
                        LazyRow(
                            state = tabs,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(TAB_BAR_HEIGHT),
                            contentPadding = PaddingValues(horizontal = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            itemsIndexed(sections, key = { _, section -> section.key }) { index, section ->
                                StickerTab(
                                    section = section,
                                    selected = index == selected && results == null,
                                    onClick = {
                                        if (query.isNotEmpty()) clearSearch()
                                        scope.launch { grid.animateScrollToItem(headerIndex[index]) }
                                    },
                                )
                            }
                        }
                        HorizontalDivider(thickness = 1.dp, color = cs.outlineVariant.copy(alpha = 0.3f))
                        Box(
                            Modifier
                                .fillMaxSize()
                                .stickerPeekGestures(peek),
                        ) {
                            LazyVerticalGrid(
                                columns = GridCells.Fixed(columns),
                                state = grid,
                                modifier = Modifier.fillMaxSize(),
                            ) {
                                item(key = "search", span = { GridItemSpan(maxLineSpan) }) {
                                    SearchField(
                                        query = query,
                                        onQuery = { query = it },
                                        onClear = ::clearSearch,
                                        focusRequester = searchFocus,
                                        onFocused = { state.searchOpened(true) },
                                    )
                                }
                                val found = results
                                if (query.isNotBlank()) {
                                    if (found == null) {
                                        item(key = "searching", span = { GridItemSpan(maxLineSpan) }) {
                                            LoadingState(Modifier.fillMaxWidth().height(160.dp))
                                        }
                                    } else if (found.isEmpty()) {
                                        item(key = "nothing", span = { GridItemSpan(maxLineSpan) }) {
                                            EmptyState(stringResource(R.string.contacts_search_empty), Modifier.fillMaxWidth().height(160.dp))
                                        }
                                    } else {
                                        found.forEach { sticker ->
                                            item(key = "found:${sticker.id}") {
                                                StickerCell(sticker, "found:${sticker.id}", peek) {
                                                    onSend(sticker)
                                                    clearSearch()
                                                }
                                            }
                                        }
                                    }
                                } else {
                                    sections.forEach { section ->
                                        item(key = "header:${section.key}", span = { GridItemSpan(maxLineSpan) }) {
                                            SectionHeader(section, onClear = { confirmClear = true })
                                            LaunchedEffect(section.stickerIds) { repository.ensureStickers(section.stickerIds) }
                                        }
                                        section.stickerIds.forEachIndexed { index, id ->
                                            val key = "${section.key}:$index"
                                            item(key = key) {
                                                val known = remember(id) { derivedStateOf { stickers.value[id] } }
                                                val sticker = known.value
                                                if (sticker == null) {
                                                    ShimmerCell()
                                                } else if (sticker.url.isNotEmpty() || sticker.lottieUrl != null) {
                                                    StickerCell(sticker, key, peek) { onSend(sticker) }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        PanelToggleBar(
            emojiMode = state.emojiMode,
            onMode = state::chooseMode,
            onSettings = onOpenSettings,
            onSets = onOpenSets,
        )
    }

    if (confirmClear) {
        ConfirmCard(
            title = stringResource(R.string.sticker_panel_clear_recent_title),
            message = stringResource(R.string.sticker_panel_clear_recent_body),
            confirmLabel = stringResource(R.string.downloads_clear_confirm),
            cancelLabel = stringResource(android.R.string.cancel),
            destructive = true,
            onConfirm = {
                confirmClear = false
                scope.launch {
                    val cleared = runCatching { repository.clearRecents() }.getOrDefault(false)
                    if (!cleared) showNotification(clearFailed)
                }
            },
            onDismiss = { confirmClear = false },
        )
    }
}

/** The original's `_buildToggleBar`: 48 dp under a hairline, the two side buttons fading out in emoji mode. */
@Composable
private fun PanelToggleBar(emojiMode: Boolean, onMode: (Boolean) -> Unit, onSettings: () -> Unit, onSets: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val sidesAlpha by animateFloatAsState(if (emojiMode) 0f else 1f, tween(SIDE_FADE_MILLIS), label = "toggleSides")
    HorizontalDivider(thickness = 1.dp, color = cs.outlineVariant.copy(alpha = 0.3f))
    Row(Modifier.fillMaxWidth().height(TOGGLE_BAR_HEIGHT), verticalAlignment = Alignment.CenterVertically) {
        BarAction(Symbols.settings, sidesAlpha, enabled = !emojiMode, onClick = onSettings)
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            SegmentedPillToggle(
                labels = listOf(stringResource(R.string.sticker_panel_emoji_tab), stringResource(R.string.sticker_panel_stickers_tab)),
                selected = if (emojiMode) 0 else 1,
                onChanged = { onMode(it == 0) },
            )
        }
        BarAction(Symbols.add, sidesAlpha, enabled = !emojiMode, onClick = onSets)
    }
}

@Composable
private fun BarAction(icon: Int, alpha: Float, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .width(TOGGLE_BAR_HEIGHT + 8.dp)
            .fillMaxHeight()
            .graphicsLayer { this.alpha = alpha }
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        SymbolIcon(icon, color = MaterialTheme.colorScheme.onSurfaceVariant, size = 24.dp)
    }
}


private fun sectionsOf(
    shelf: StickerShelf?,
    sets: Map<Long, pw.komet.app.data.stickers.StickerSet>,
    pinnedTitle: String,
    recentTitle: String,
): List<StickerSection> {
    shelf ?: return emptyList()
    return buildList {
        if (shelf.pinnedIds.isNotEmpty()) add(StickerSection("pinned", pinnedTitle, shelf.pinnedIds, icon = Symbols.push_pin))
        if (shelf.recentIds.isNotEmpty()) {
            add(StickerSection("recent", recentTitle, shelf.recentIds, icon = Symbols.schedule, clearable = true))
        }
        shelf.setIds.forEach { id ->
            val set = sets[id] ?: return@forEach
            if (set.stickerIds.isNotEmpty()) add(StickerSection("set:$id", set.name, set.stickerIds, iconUrl = set.iconUrl))
        }
    }
}

@Composable
private fun StickerTab(section: StickerSection, selected: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Box(
        Modifier
            .padding(horizontal = 2.dp, vertical = 4.dp)
            .size(44.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) cs.surfaceContainerHighest else cs.surface.copy(alpha = 0f))
            .clickable(onClick = onClick)
            .padding(8.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (section.icon != null) {
            SymbolIcon(section.icon, color = if (selected) cs.primary else cs.onSurfaceVariant, size = 24.dp)
        } else {
            AsyncImage(
                model = section.iconUrl,
                contentDescription = section.title,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
private fun SectionHeader(section: StickerSection, onClear: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .height(if (section.clearable) 48.dp else 34.dp)
            .padding(start = 14.dp, end = if (section.clearable) 0.dp else 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            section.title,
            modifier = Modifier.weight(1f),
            color = cs.onSurfaceVariant,
            fontSize = 13.sp,
            fontWeight = FontWeight.W600,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (section.clearable) {
            Box(
                Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onClear),
                contentAlignment = Alignment.Center,
            ) {
                SymbolIcon(Symbols.close, color = cs.onSurfaceVariant, size = 18.dp)
            }
        }
    }
}

@Composable
private fun SearchField(
    query: String,
    onQuery: (String) -> Unit,
    onClear: () -> Unit,
    focusRequester: FocusRequester,
    onFocused: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Box(Modifier.padding(start = 10.dp, end = 10.dp, top = 2.dp, bottom = 6.dp)) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(42.dp)
                .clip(RoundedCornerShape(21.dp))
                .background(cs.surfaceContainerHighest),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Spacer(Modifier.width(12.dp))
            SymbolIcon(Symbols.search, color = cs.onSurfaceVariant, size = 22.dp)
            Spacer(Modifier.width(8.dp))
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (query.isEmpty()) {
                    Text(stringResource(R.string.chat_info_members_search_hint), color = cs.onSurfaceVariant, fontSize = 15.sp)
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQuery,
                    singleLine = true,
                    textStyle = TextStyle(color = cs.onSurface, fontSize = 15.sp),
                    cursorBrush = SolidColor(cs.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                        .onFocusChanged { if (it.isFocused) onFocused() },
                )
            }
            if (query.isEmpty()) {
                Spacer(Modifier.width(12.dp))
            } else {
                Box(
                    Modifier
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onClear,
                        )
                        .padding(horizontal = 10.dp),
                ) {
                    SymbolIcon(Symbols.close, color = cs.onSurfaceVariant, size = 20.dp)
                }
            }
        }
    }
}

@Composable
private fun StickerCell(sticker: Sticker, key: String, peek: StickerPeekState, onClick: () -> Unit) {
    Box(
        Modifier
            .aspectRatio(1f)
            .onGloballyPositioned { peek.cells[key] = PeekCell(sticker, it.unclippedBounds()) }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(6.dp),
    ) {
        StickerImage(sticker.url, sticker.lottieUrl, Modifier.fillMaxSize())
    }
    DisposableEffect(key) { onDispose { peek.cells.remove(key) } }
}

/** The still picture, replaced by the looping Lottie once it is in when the sticker has one. */
@Composable
internal fun StickerImage(url: String?, lottieUrl: String?, modifier: Modifier) {
    val composition = lottieUrl?.let { rememberLottieComposition(LottieCompositionSpec.Url(it)).value }
    if (composition != null) {
        ContentLottie(composition = composition, modifier = modifier, maxFps = GRID_FPS, cacheKey = lottieUrl)
    } else if (!url.isNullOrEmpty()) {
        AsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Fit, modifier = modifier)
    }
}

/** The pulse is read while drawing, so a waiting cell repaints without recomposing every frame. */
@Composable
private fun ShimmerCell() {
    val base = MaterialTheme.colorScheme.surfaceContainerHighest
    val shimmer = rememberInfiniteTransition(label = "stickerShimmer").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(SHIMMER_MILLIS), RepeatMode.Reverse),
        label = "stickerShimmerValue",
    )
    Box(
        Modifier
            .aspectRatio(1f)
            .padding(6.dp)
            .clip(RoundedCornerShape(12.dp))
            .drawBehind { drawRect(base.copy(alpha = 0.35f + 0.4f * shimmer.value)) },
    )
}

/**
 * The original's `StickerPeekScope` gesture: a long press anywhere over the cells lifts the one
 * under the finger, the finger then slides from cell to cell, and letting go opens the actions.
 * Moves are taken before the grid sees them, so the grid does not scroll under a lifted sticker,
 * and the release is taken too, so no cell reads it as a tap.
 */
private fun Modifier.stickerPeekGestures(peek: StickerPeekState): Modifier = this
    .onGloballyPositioned { peek.origin = it.positionInRoot() }
    .pointerInput(peek) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val held = awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
            if (!peek.lift(peek.origin + held.position)) return@awaitEachGesture
            held.consume()
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                change.consume()
                if (!change.pressed) {
                    peek.release()
                    break
                }
                peek.slideTo(peek.origin + change.position)
            }
        }
    }

private val TAB_BAR_HEIGHT = 52.dp
private val TOGGLE_BAR_HEIGHT = 48.dp
private const val SIDE_FADE_MILLIS = 160
private val RESIZE_HANDLE_HEIGHT = 16.dp
private const val CELL_TARGET_DP = 84f
private const val SHIMMER_MILLIS = 900
private const val SEARCH_DEBOUNCE_MILLIS = 220L
