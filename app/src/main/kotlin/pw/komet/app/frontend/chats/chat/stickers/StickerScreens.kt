package pw.komet.app.frontend.chats.chat.stickers

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import pw.komet.app.R
import pw.komet.app.data.stickers.StickerSet
import pw.komet.app.frontend.LocalAccountSession
import pw.komet.app.frontend.widgets.ConfirmCard
import pw.komet.app.frontend.widgets.EmptyState
import pw.komet.app.frontend.widgets.Haptics
import pw.komet.app.frontend.widgets.KometTopBar
import pw.komet.app.frontend.widgets.LoadingState
import pw.komet.app.frontend.widgets.LocalScreenNavigator
import pw.komet.app.frontend.widgets.LocalShowNotification
import pw.komet.app.frontend.widgets.SettingsCard
import pw.komet.app.frontend.widgets.SettingsDivider
import pw.komet.app.frontend.widgets.SettingsNavTile
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols

/** Recent or pinned: the two lists the sticker settings lead to. */
enum class StickerCollection { Recent, Favorites }

/**
 * The original's `StickerSettingsScreen`: the recent and the pinned stickers, each with its
 * count, each opening [StickerCollectionScreen].
 */
@Composable
fun StickerSettingsScreen(onBack: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val repository = LocalAccountSession.current.stickers
    val navigator = LocalScreenNavigator.current
    val shelf by repository.shelf.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { repository.ensureLoaded() }
    fun open(collection: StickerCollection) {
        navigator?.push("StickerCollection") { StickerCollectionScreen(collection, onBack = { navigator.pop() }) }
    }
    Column(Modifier.fillMaxSize().background(cs.surface).statusBarsPadding()) {
        KometTopBar(title = stringResource(R.string.sticker_settings_title), onBack = onBack)
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp)) {
            SettingsCard {
                val recent = shelf?.recentIds?.size ?: 0
                val pinned = shelf?.pinnedIds?.size ?: 0
                SettingsNavTile(
                    label = stringResource(R.string.sticker_settings_recent),
                    icon = Symbols.history,
                    subtitle = pluralStringResource(R.plurals.sticker_pack_sheet_sticker_count, recent, recent),
                    onTap = { open(StickerCollection.Recent) },
                )
                SettingsDivider()
                SettingsNavTile(
                    label = stringResource(R.string.sticker_settings_favorites),
                    icon = Symbols.bookmark,
                    subtitle = pluralStringResource(R.plurals.sticker_pack_sheet_sticker_count, pinned, pinned),
                    isLast = true,
                    onTap = { open(StickerCollection.Favorites) },
                )
            }
        }
    }
}

/**
 * The original's `StickerSetsScreen`, behind the panel's +: every pack the catalogue offers,
 * favourites first, each with its first five stickers and Add or Remove; the bar searches the
 * packs by name and leads to the settings. A tap on a pack opens its sheet.
 */
@Composable
fun StickerSetsScreen(onBack: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val repository = LocalAccountSession.current.stickers
    val navigator = LocalScreenNavigator.current
    val showNotification = LocalShowNotification.current
    val scope = rememberCoroutineScope()
    val shelf by repository.shelf.collectAsStateWithLifecycle()
    val sets by repository.sets.collectAsStateWithLifecycle()
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { failed = !repository.ensureLoaded() }
    var searching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val busy = remember { mutableStateListOf<Long>() }
    var sheetFor by remember { mutableStateOf<Long?>(null) }
    val added = stringResource(R.string.sticker_pack_sheet_added)
    val removed = stringResource(R.string.sticker_pack_sheet_removed)
    val actionFailed = stringResource(R.string.sticker_pack_sheet_action_failed)
    val focus = remember { FocusRequester() }
    BackHandler(enabled = searching) {
        searching = false
        query = ""
    }

    val favorites = shelf?.favoriteSetIds.orEmpty().toSet()
    val visible = shelf?.setIds.orEmpty()
        .mapNotNull(sets::get)
        .filter { it.stickerIds.isNotEmpty() }
        .filter { query.isBlank() || it.name.contains(query.trim(), ignoreCase = true) }

    Column(Modifier.fillMaxSize().background(cs.surface).statusBarsPadding()) {
        if (searching) {
            Row(
                Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BarIcon(Symbols.arrow_back, onClick = onBack)
                Spacer(Modifier.width(8.dp))
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) {
                        Text(stringResource(R.string.sticker_sets_search_hint), color = cs.onSurfaceVariant, fontSize = 17.sp)
                    }
                    BasicTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        textStyle = TextStyle(color = cs.onSurface, fontSize = 17.sp),
                        cursorBrush = SolidColor(cs.primary),
                        modifier = Modifier.fillMaxWidth().focusRequester(focus),
                    )
                }
                LaunchedEffect(Unit) { focus.requestFocus() }
                BarIcon(Symbols.close) {
                    searching = false
                    query = ""
                }
            }
        } else {
            KometTopBar(
                title = stringResource(R.string.sticker_sets_title),
                onBack = onBack,
                actions = {
                    BarIcon(Symbols.search) { searching = true }
                    BarIcon(Symbols.settings) {
                        navigator?.push("StickerSettings") { StickerSettingsScreen(onBack = { navigator.pop() }) }
                    }
                },
            )
        }
        when {
            shelf == null && !failed -> LoadingState(Modifier.fillMaxSize())
            visible.isEmpty() -> EmptyState(
                stringResource(
                    when {
                        failed -> R.string.sticker_panel_load_failed
                        query.isBlank() -> R.string.sticker_panel_empty
                        else -> R.string.contacts_search_empty
                    },
                ),
                Modifier.fillMaxSize(),
            )
            else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
                items(visible.distinctBy(StickerSet::id), key = StickerSet::id) { set ->
                    StickerSetTile(
                        set = set,
                        added = set.id in favorites,
                        busy = set.id in busy,
                        onOpen = { sheetFor = set.id },
                        onToggle = {
                            if (set.id in busy) return@StickerSetTile
                            busy += set.id
                            val adding = set.id !in favorites
                            scope.launch {
                                val done = runCatching { repository.setFavoriteSet(set.id, adding) }.getOrDefault(false)
                                busy -= set.id
                                showNotification(if (!done) actionFailed else if (adding) added else removed)
                            }
                        },
                    )
                }
            }
        }
    }
    sheetFor?.let { id -> StickerPackSheet(stickerId = null, setId = id, onDismiss = { sheetFor = null }) }
}

@Composable
private fun BarIcon(icon: Int, onClick: () -> Unit) {
    Box(
        Modifier
            .size(44.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        SymbolIcon(icon, color = MaterialTheme.colorScheme.onSurface, size = 24.dp)
    }
}

@Composable
private fun StickerSetTile(set: StickerSet, added: Boolean, busy: Boolean, onOpen: () -> Unit, onToggle: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val repository = LocalAccountSession.current.stickers
    val stickers by repository.stickers.collectAsStateWithLifecycle()
    val preview = set.stickerIds.take(PREVIEW_COUNT)
    LaunchedEffect(set.id) { repository.ensureStickers(preview) }
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    set.name,
                    color = cs.onSurface,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.W600,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    pluralStringResource(R.plurals.sticker_pack_sheet_sticker_count, set.stickerIds.size, set.stickerIds.size),
                    color = cs.onSurfaceVariant,
                    fontSize = 14.sp,
                )
            }
            Spacer(Modifier.width(12.dp))
            val label: @Composable () -> Unit = {
                if (busy) {
                    CircularProgressIndicator(
                        Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = if (added) cs.onSecondaryContainer else cs.onPrimary,
                    )
                } else {
                    Text(stringResource(if (added) R.string.sticker_pack_sheet_remove else R.string.sticker_sets_add))
                }
            }
            if (added) {
                FilledTonalButton(onClick = onToggle, enabled = !busy) { label() }
            } else {
                Button(onClick = onToggle, enabled = !busy) { label() }
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth()) {
            preview.forEach { id ->
                Box(Modifier.weight(1f).aspectRatio(1f).padding(4.dp)) {
                    stickers[id]?.let { StickerImage(it.url, null, Modifier.fillMaxSize()) }
                }
            }
            repeat(PREVIEW_COUNT - preview.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

/**
 * The original's `StickerCollectionScreen`: the recent or the pinned stickers in 84 dp columns.
 * ⋮ → Edit, or a long press, starts choosing; the chosen shrink to 82 % under a tick, and the
 * bin asks first, then takes them out — recents with ASSETS_REMOVE, pins by sending the list
 * without them, as the original does.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun StickerCollectionScreen(collection: StickerCollection, onBack: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val view = LocalView.current
    val repository = LocalAccountSession.current.stickers
    val showNotification = LocalShowNotification.current
    val scope = rememberCoroutineScope()
    val shelf by repository.shelf.collectAsStateWithLifecycle()
    val stickers by repository.stickers.collectAsStateWithLifecycle()
    val recent = collection == StickerCollection.Recent
    val ids = (if (recent) shelf?.recentIds else shelf?.pinnedIds).orEmpty()
    LaunchedEffect(ids) {
        repository.ensureLoaded()
        repository.ensureStickers(ids)
    }
    var editing by remember { mutableStateOf(false) }
    val selected = remember { mutableStateListOf<Long>() }
    var deleting by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val deleteFailed = stringResource(R.string.sticker_list_delete_failed)
    LaunchedEffect(ids) {
        selected.retainAll(ids.toSet())
        if (ids.isEmpty()) editing = false
    }
    fun stopEditing() {
        editing = false
        selected.clear()
    }
    BackHandler(enabled = editing) { stopEditing() }

    Column(Modifier.fillMaxSize().background(cs.surface).statusBarsPadding()) {
        if (editing) {
            KometTopBar(
                title = stringResource(R.string.sticker_list_selected, selected.size),
                onBack = ::stopEditing,
                actions = {
                    if (deleting) {
                        CircularProgressIndicator(Modifier.padding(12.dp).size(24.dp), color = cs.error, strokeWidth = 2.dp)
                    } else {
                        Box(
                            Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .clickable(enabled = selected.isNotEmpty()) { confirm = true },
                            contentAlignment = Alignment.Center,
                        ) {
                            SymbolIcon(
                                Symbols.delete,
                                color = if (selected.isEmpty()) cs.onSurface.copy(alpha = 0.38f) else cs.error,
                                size = 24.dp,
                            )
                        }
                    }
                },
            )
        } else {
            KometTopBar(
                title = stringResource(if (recent) R.string.sticker_recent_title else R.string.sticker_favorites_title),
                onBack = onBack,
                actions = {
                    if (ids.isNotEmpty()) {
                        Box {
                            BarIcon(Symbols.more_vert) { menu = true }
                            DropdownMenu(
                                expanded = menu,
                                onDismissRequest = { menu = false },
                                shape = RoundedCornerShape(14.dp),
                                containerColor = cs.surfaceContainerHighest,
                            ) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.sticker_list_edit)) },
                                    leadingIcon = { SymbolIcon(Symbols.edit, color = cs.onSurface, size = 20.dp) },
                                    onClick = {
                                        menu = false
                                        Haptics.tap(view)
                                        editing = true
                                    },
                                )
                            }
                        }
                    }
                },
            )
        }
        when {
            shelf == null -> LoadingState(Modifier.fillMaxSize())
            ids.isEmpty() -> EmptyState(stringResource(R.string.sticker_panel_empty), Modifier.fillMaxSize())
            else -> BoxWithConstraints(Modifier.fillMaxSize()) {
                val columns = ((maxWidth.value - 16f) / 84f).toInt().coerceIn(4, 8)
                LazyVerticalGrid(
                    columns = GridCells.Fixed(columns),
                    contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 32.dp),
                    verticalArrangement = Arrangement.Top,
                ) {
                    items(ids.distinct(), key = { it }) { id ->
                        val chosen = id in selected
                        val scale by animateFloatAsState(
                            if (editing && chosen) 0.82f else 1f,
                            tween(SELECT_MILLIS, easing = EaseOut),
                            label = "stickerChosen",
                        )
                        Box(
                            Modifier
                                .aspectRatio(1f)
                                .combinedClickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClick = {
                                        if (!editing) return@combinedClickable
                                        Haptics.tap(view)
                                        if (!selected.remove(id)) selected += id
                                    },
                                    onLongClick = if (editing) {
                                        null
                                    } else {
                                        {
                                            Haptics.tap(view)
                                            editing = true
                                            selected += id
                                        }
                                    },
                                ),
                        ) {
                            Box(
                                Modifier
                                    .fillMaxSize()
                                    .graphicsLayer {
                                        scaleX = scale
                                        scaleY = scale
                                    }
                                    .padding(6.dp),
                            ) {
                                stickers[id]?.let { StickerImage(it.url, it.lottieUrl, Modifier.fillMaxSize()) }
                            }
                            if (editing) SelectionMark(chosen, Modifier.align(Alignment.TopEnd).padding(4.dp))
                        }
                    }
                }
            }
        }
    }
    if (confirm) {
        ConfirmCard(
            title = pluralStringResource(R.plurals.sticker_list_delete_title, selected.size, selected.size),
            message = stringResource(R.string.sticker_list_delete_body),
            confirmLabel = stringResource(R.string.sticker_list_delete),
            cancelLabel = stringResource(android.R.string.cancel),
            destructive = true,
            onConfirm = {
                confirm = false
                val chosen = selected.toSet()
                deleting = true
                scope.launch {
                    val done = runCatching {
                        if (recent) repository.removeRecents(chosen) else repository.setPinnedList(ids.filterNot { it in chosen })
                    }.getOrDefault(false)
                    deleting = false
                    if (done) stopEditing() else showNotification(deleteFailed)
                }
            },
            onDismiss = { confirm = false },
        )
    }
}

@Composable
private fun SelectionMark(chosen: Boolean, modifier: Modifier) {
    val cs = MaterialTheme.colorScheme
    val fill by animateColorAsState(if (chosen) cs.primary else cs.surface.copy(alpha = 0.6f), tween(SELECT_MILLIS), label = "markFill")
    val edge by animateColorAsState(if (chosen) cs.primary else cs.outline, tween(SELECT_MILLIS), label = "markEdge")
    Box(
        modifier
            .size(22.dp)
            .clip(CircleShape)
            .background(fill)
            .border(1.5.dp, edge, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (chosen) SymbolIcon(Symbols.check, color = cs.onPrimary, size = 16.dp)
    }
}

private const val PREVIEW_COUNT = 5
private const val SELECT_MILLIS = 160
