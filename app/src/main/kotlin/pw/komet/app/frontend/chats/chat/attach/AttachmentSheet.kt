package pw.komet.app.frontend.chats.chat.attach

import pw.komet.app.frontend.widgets.TraceOverlay
import pw.komet.app.frontend.widgets.startIfPossible
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import pw.komet.app.R
import pw.komet.app.data.media.GalleryAccess
import pw.komet.app.data.media.GalleryItem
import pw.komet.app.data.media.GalleryPermissions
import pw.komet.app.data.media.PickedMediaStore
import pw.komet.app.frontend.chats.chat.attach.video.ExportProgressDialog
import pw.komet.app.frontend.chats.chat.attach.video.VideoPreviewDialog
import pw.komet.app.frontend.widgets.KometPill
import pw.komet.app.frontend.widgets.LocalShowNotification
import pw.komet.app.data.contacts.ContactEntry
import pw.komet.app.frontend.widgets.NotificationHost
import pw.komet.app.frontend.widgets.NavEaseOutCubic
import pw.komet.app.frontend.widgets.NavEaseOutQuint
import pw.komet.app.frontend.widgets.NavSwitchMillis
import pw.komet.app.frontend.widgets.PillNavItem
import pw.komet.app.frontend.widgets.SlidingPillNav
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols
import kotlin.math.roundToInt

private val PillMargin = 10.dp
private val NavHeight = 68.dp
private val BarHeight = NavHeight + PillMargin

/**
 * Deliberate deviations from the original, all for want of a Compose counterpart or of a
 * feature that is not ported:
 * - the sheet opens fully expanded instead of resting at 0.62 of the screen with three snap
 *   stops; Compose's sheet has no anchor API to express them;
 *
 * A photo tile opens `PhotoPreviewDialog` and a video tile `VideoPreviewDialog`, as in the
 * original, and so does a fresh camera shot. An edited video is written when it is sent,
 * before the sheet lets go of anything, under the original's progress dialog.
 *
 * The sheet is a window of its own, above the app-wide notification host, so it carries a
 * host of its own for what it has to say.
 */
/** What the sheet's other tabs do; each runs once the sheet has slid away. */
class AttachmentActions(
    val onPickFile: () -> Unit,
    val onShareLocation: (() -> Unit)? = null,
    val onCreatePoll: (() -> Unit)? = null,
    val onSendContact: ((ContactEntry) -> Unit)? = null,
) {
    internal val tabs = buildList {
        add(AttachmentTab.Gallery)
        add(AttachmentTab.File)
        if (onShareLocation != null) add(AttachmentTab.Location)
        if (onCreatePoll != null) add(AttachmentTab.Poll)
        if (onSendContact != null) add(AttachmentTab.Contact)
    }
}

internal enum class AttachmentTab(val icon: Int, val label: Int) {
    Gallery(Symbols.image, R.string.attach_sheet_gallery),
    File(Symbols.description, R.string.scheduled_attach_file),
    Location(Symbols.location_on, R.string.scheduled_attach_location),
    Poll(Symbols.bar_chart, R.string.attach_sheet_poll),
    Contact(Symbols.person, R.string.attach_sheet_contact),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AttachmentSheet(
    title: String,
    onDismiss: () -> Unit,
    onSend: (AttachmentSend) -> Unit,
    actions: AttachmentActions,
    initialCaption: String = "",
    selectionLimit: Int = Int.MAX_VALUE,
) {
    val cs = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = cs.surfaceContainerLow,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        scrimColor = Color.Black.copy(alpha = 0.4f),
        sheetMaxWidth = Dp.Unspecified,
        dragHandle = null,
        contentWindowInsets = { WindowInsets(0) },
    ) {
        TraceOverlay("Attachments")
        var closing by remember { mutableStateOf(false) }
        fun closeThen(action: () -> Unit) {
            if (closing) return
            closing = true
            action()
            scope.launch { sheetState.hide() }.invokeOnCompletion { onDismiss() }
        }
        AttachmentSheetContent(
            title = title,
            initialCaption = initialCaption,
            selectionLimit = selectionLimit,
            onSend = { send -> closeThen { onSend(send) } },
            actions = AttachmentActions(
                onPickFile = { closeThen(actions.onPickFile) },
                onShareLocation = actions.onShareLocation?.let { share -> { closeThen(share) } },
                onCreatePoll = actions.onCreatePoll?.let { create -> { closeThen(create) } },
                onSendContact = actions.onSendContact?.let { send -> { contact -> closeThen { send(contact) } } },
            ),
        )
    }
}

@Composable
private fun AttachmentSheetContent(
    title: String,
    initialCaption: String,
    selectionLimit: Int,
    onSend: (AttachmentSend) -> Unit,
    actions: AttachmentActions,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state = rememberAttachmentSheetState(scope)
    var caption by remember { mutableStateOf(initialCaption) }
    DisposableEffect(state) { onDispose(state::close) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { state.refresh(context) }

    LaunchedEffect(Unit) {
        if (GalleryPermissions.current(context) == GalleryAccess.Denied) {
            permissionLauncher.launch(GalleryPermissions.required)
        } else {
            state.refresh(context)
        }
    }

    val gridState = rememberLazyGridState()
    /**
     * The original rests at 0.62 of the screen and is pulled up to 0.94 by dragging or by
     * scrolling the gallery, which its sheet consumes. Compose's sheet has no anchor API for
     * three stops, and a partially expanded one would carry the bottom bar off screen with
     * it, so the height follows the grid instead: the sheet grows the moment the gallery is
     * scrolled and settles back when it returns to the top.
     */
    val expanded by remember {
        derivedStateOf {
            gridState.firstVisibleItemIndex > 0 || gridState.firstVisibleItemScrollOffset > 0
        }
    }
    val heightFraction by animateFloatAsState(
        targetValue = if (expanded) 0.94f else 0.62f,
        animationSpec = tween(300, easing = NavEaseOutCubic),
        label = "sheet",
    )

    val pagerState = rememberPagerState(pageCount = { actions.tabs.size })
    val sectionSwitch = remember { SectionSwitch() }
    val bottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val barReserve = BarHeight + bottomInset

    Column(Modifier.fillMaxWidth().fillMaxHeight(heightFraction)) {
        SheetGrabber()
        Box(Modifier.weight(1f)) {
            NotificationHost(bottomPadding = barReserve + 8.dp) {
                SheetBody(
                    state = state,
                    pagerState = pagerState,
                    sectionSwitch = sectionSwitch,
                    position = {
                        if (sectionSwitch.running) sectionSwitch.position.value
                        else pagerState.currentPage + pagerState.currentPageOffsetFraction
                    },
                    barReserve = barReserve,
                    gridState = gridState,
                    title = title,
                    caption = caption,
                    selectionLimit = selectionLimit,
                    actions = actions,
                    onSend = onSend,
                    onCaptionChange = { caption = it },
                )
            }
        }
    }
}

@Composable
private fun SheetBody(
    state: AttachmentSheetState,
    pagerState: PagerState,
    sectionSwitch: SectionSwitch,
    position: () -> Float,
    barReserve: Dp,
    gridState: LazyGridState,
    title: String,
    caption: String,
    selectionLimit: Int,
    actions: AttachmentActions,
    onSend: (AttachmentSend) -> Unit,
    onCaptionChange: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val showNotification = LocalShowNotification.current
    val cameraError = stringResource(R.string.attach_sheet_camera_error)
    var preview by remember { mutableStateOf<PreviewTarget?>(null) }
    val exportFailed = stringResource(R.string.video_editor_export_failed)
    var exporting by remember { mutableStateOf<Job?>(null) }
    var exportProgress by remember { mutableFloatStateOf(0f) }

    fun toggle(item: GalleryItem) {
        if (item.id !in state.selected && state.selected.size >= selectionLimit) {
            showNotification(context.getString(R.string.attach_sheet_selection_limit, selectionLimit))
        } else {
            state.toggle(item)
        }
    }

    /**
     * The original's `_sendSelection`: edited videos are written first, one by one, and only
     * a complete set leaves the sheet. A cancelled export says nothing; a failed one says so.
     */
    fun send(fallback: GalleryItem?, asFiles: Boolean) {
        if (exporting != null) return
        val picks = state.picks(fallback)
        if (picks.isEmpty()) return
        exporting = scope.launch {
            try {
                exportProgress = 0f
                if (state.videos.exportAll(picks) { exportProgress = it }) {
                    onSend(AttachmentSend(state.handOver(fallback), caption.trim(), asFiles))
                } else {
                    showNotification(exportFailed)
                }
            } finally {
                exporting = null
            }
        }
    }
    val shotLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken ->
        state.finishShot(taken)?.let { shot -> preview = PreviewTarget(shot, null) }
    }
    val takeShot = {
        val started = runCatching {
            shotLauncher.launch(PickedMediaStore.writableUri(context, state.beginShot(context)))
        }
        if (started.isFailure) {
            state.finishShot(taken = false)
            showNotification(cameraError)
        }
    }

    exporting?.let { job ->
        ExportProgressDialog(progress = { exportProgress }, onCancel = { job.cancel() })
    }

    Box(Modifier.fillMaxSize()) {
        HorizontalPager(
            state = pagerState,
            beyondViewportPageCount = if (sectionSwitch.running) pagerState.pageCount - 1 else 0,
            userScrollEnabled = !sectionSwitch.running,
            modifier = Modifier.fillMaxSize(),
        ) { page ->
            Box(Modifier.fillMaxSize().sectionPage(page, sectionSwitch, pagerState)) {
                AttachmentPage(
                    tab = actions.tabs[page],
                    state = state,
                    barReserve = barReserve,
                    context = context,
                    gridState = gridState,
                    actions = actions,
                    onCamera = takeShot,
                    onToggle = ::toggle,
                    onOpen = { item, bounds -> preview = PreviewTarget(item, bounds) },
                )
            }
        }
        Box(Modifier.align(Alignment.BottomCenter)) {
            BottomBar(
                tabs = actions.tabs,
                selectedCount = state.selected.size,
                position = position,
                caption = caption,
                onCaptionChange = onCaptionChange,
                onSectionTap = { index -> sectionSwitch.select(index, pagerState, scope) },
            )
        }
        SendButton(
            visible = state.selected.isNotEmpty(),
            position = position,
            bottom = BarHeight + 8.dp,
            onTap = { send(null, false) },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars)),
        )
    }

    preview?.let { target ->
        val ordinal = state.selected.indexOf(target.item.id).takeIf { it >= 0 }?.plus(1)
        if (target.item.isVideo) {
            VideoPreviewDialog(
                item = target.item,
                edit = state.videos.edit(target.item),
                onEditChange = { state.videos.update(target.item, it) },
                origin = target.origin,
                title = title,
                ordinal = ordinal,
                selectedCount = state.selected.size.coerceAtLeast(1),
                caption = caption,
                onCaptionChange = onCaptionChange,
                onToggleSelection = { toggle(target.item) },
                onSend = {
                    preview = null
                    send(target.item, false)
                },
                onClose = { preview = null },
            )
            return@let
        }
        PhotoPreviewDialog(
            item = state.edited(target.item),
            cropSource = state.cropSource(target.item),
            cropState = state.cropOf(target.item),
            onCropApplied = { file, crop -> state.applyCrop(target.item, file, crop) },
            onBaked = { file -> state.applyBaked(target.item, file) },
            origin = target.origin,
            title = title,
            ordinal = ordinal,
            selectedCount = state.selected.size.coerceAtLeast(1),
            caption = caption,
            onCaptionChange = onCaptionChange,
            onToggleSelection = { toggle(target.item) },
            onSend = { asFiles ->
                preview = null
                send(target.item, asFiles)
            },
            onClose = { preview = null },
        )
    }
}

/**
 * What leaves the sheet: the picks in gallery order, the caption, and whether they go as
 * documents rather than as photos and videos.
 */
data class AttachmentSend(val items: List<GalleryItem>, val caption: String, val asFiles: Boolean)

/** What the preview opens on, and the tile it has to fly out of. */
private class PreviewTarget(val item: GalleryItem, val origin: Rect?)

@Composable
private fun AttachmentPage(
    tab: AttachmentTab,
    state: AttachmentSheetState,
    barReserve: Dp,
    context: android.content.Context,
    gridState: LazyGridState,
    actions: AttachmentActions,
    onCamera: () -> Unit,
    onToggle: (GalleryItem) -> Unit,
    onOpen: (GalleryItem, Rect) -> Unit,
) {
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { state.refresh(context) }

    when (tab) {
        AttachmentTab.Gallery -> GalleryPage(state, barReserve, gridState, onCamera, onToggle, onOpen) {
            permissionLauncher.launch(GalleryPermissions.required)
        }
        AttachmentTab.File -> AttachActionPage(
            icon = Symbols.description,
            title = stringResource(R.string.attach_sheet_send_file_title),
            subtitle = stringResource(R.string.attach_sheet_send_file_subtitle),
            buttonLabel = stringResource(R.string.attach_sheet_choose_file_button),
            bottomReserve = barReserve,
            onTap = actions.onPickFile,
        )
        AttachmentTab.Location -> AttachActionPage(
            icon = Symbols.location_on,
            title = stringResource(R.string.attach_sheet_share_location_title),
            subtitle = stringResource(R.string.attach_sheet_share_location_subtitle),
            buttonLabel = stringResource(R.string.attach_sheet_send_location_button),
            bottomReserve = barReserve,
            onTap = actions.onShareLocation,
        )
        AttachmentTab.Poll -> AttachActionPage(
            icon = Symbols.bar_chart,
            title = stringResource(R.string.attach_sheet_create_poll),
            subtitle = stringResource(R.string.attach_sheet_create_poll_subtitle),
            buttonLabel = stringResource(R.string.attach_sheet_create_poll),
            bottomReserve = barReserve,
            onTap = actions.onCreatePoll,
        )
        AttachmentTab.Contact -> ContactPickerPage(barReserve, requireNotNull(actions.onSendContact))
    }
}

@Composable
private fun GalleryPage(
    state: AttachmentSheetState,
    barReserve: Dp,
    gridState: LazyGridState,
    onCamera: () -> Unit,
    onToggle: (GalleryItem) -> Unit,
    onOpen: (GalleryItem, Rect) -> Unit,
    onRequestAccess: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current

    val nearEnd by remember(gridState) {
        derivedStateOf {
            val last = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= gridState.layoutInfo.totalItemsCount - LOAD_AHEAD
        }
    }
    LaunchedEffect(nearEnd) { if (nearEnd) state.loadMore() }

    when {
        state.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(Modifier.size(36.dp), color = cs.primary)
        }
        state.access == GalleryAccess.Denied -> GalleryDeniedPage(
            bottomReserve = barReserve,
            onAllow = onRequestAccess,
            onSettings = { context.startIfPossible(GalleryPermissions.appSettings(context)) },
        )
        state.visible.isEmpty() -> GalleryEmptyPage(barReserve)
        else -> BoxWithConstraints(Modifier.fillMaxSize()) {
            GalleryGrid(
                items = state.visible,
                selected = state.selected,
                access = state.access,
                hasMore = state.hasMore,
                bottomReserve = barReserve,
                gridWidth = maxWidth,
                state = gridState,
                onOpen = onOpen,
                onToggle = onToggle,
                onCamera = onCamera,
                onPickMore = onRequestAccess,
            )
        }
    }
}

@Composable
private fun SheetGrabber() {
    val cs = MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth().padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .size(width = 40.dp, height = 4.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(cs.onSurfaceVariant.copy(alpha = 0.35f)),
        )
    }
}

/** The nav strip gives way to a caption field the moment anything is picked. */
@Composable
private fun BottomBar(
    tabs: List<AttachmentTab>,
    selectedCount: Int,
    position: () -> Float,
    caption: String,
    onCaptionChange: (String) -> Unit,
    onSectionTap: (Int) -> Unit,
) {
    Box(
        Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))
            /**
             * The bar overlays the grid; a tap it does not use must not select a tile under
             * it. The children are hit first, so this only swallows what they left.
             */
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) {}
            .padding(start = 8.dp, end = 8.dp, bottom = PillMargin),
    ) {
        Crossfade(targetState = selectedCount > 0, animationSpec = tween(200), label = "bar") { picking ->
            if (picking) {
                CaptionBar(caption, onCaptionChange)
            } else {
                PillNav(tabs, position, onSectionTap)
            }
        }
    }
}

@Composable
private fun PillNav(
    tabs: List<AttachmentTab>,
    position: () -> Float,
    onSectionTap: (Int) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val items = tabs.map { PillNavItem(it.icon, stringResource(it.label)) }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        SlidingPillNav(
            items = items,
            position = position,
            navInnerWidth = maxWidth - 4.dp,
            onTap = onSectionTap,
            iconSize = 22.dp,
            labelGap = 6.dp,
            backgroundColor = cs.surfaceContainerHighest.copy(alpha = 0.92f).compositeOver(cs.surface),
            borderColor = cs.outlineVariant.copy(alpha = 0.5f),
            animateLabel = false,
        )
    }
}

@Composable
private fun CaptionBar(caption: String, onChange: (String) -> Unit) {
    val cs = MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth().height(NavHeight), contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .clip(RoundedCornerShape(26.dp))
                .background(cs.surfaceContainerHighest.copy(alpha = 0.92f).compositeOver(cs.surface))
                .border(0.5.dp, cs.outlineVariant.copy(alpha = 0.5f), RoundedCornerShape(26.dp))
                .padding(horizontal = 20.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            BasicTextField(
                value = caption,
                onValueChange = onChange,
                textStyle = TextStyle(color = cs.onSurface, fontSize = 15.sp),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(cs.primary),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                    capitalization = KeyboardCapitalization.Sentences,
                ),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                decorationBox = { inner ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (caption.isEmpty()) {
                            Text(
                                text = stringResource(R.string.attach_sheet_add_caption_hint),
                                color = cs.onSurfaceVariant,
                                fontSize = 15.sp,
                                lineHeight = 18.sp,
                            )
                        }
                        inner()
                    }
                },
            )
        }
    }
}

/**
 * A tap on a section is the main screen's tab switch (Telegram's `ViewPagerFixed.scrollToPosition`,
 * a deviation from the original's pager scroll): the pill travels over 320 ms on EASE_OUT_QUINT
 * while only the page being left and the one being opened slide, side by side, however many
 * sections lie between. The pager is moved to the target at once and the pages are drawn where
 * the switch wants them; a swipe on the pager follows the finger as before. The pill does not
 * follow a drag, as on the main screen.
 */
private class SectionSwitch {
    val position = Animatable(0f)
    var running by mutableStateOf(false)
        private set
    var from by mutableIntStateOf(0)
        private set
    var to by mutableIntStateOf(0)
        private set
    private var job: Job? = null

    /** How far the pages have gone from [from] to [to], read off the pill's position. */
    val slide: Float
        get() = if (from == to) 1f else ((position.value - from) / (to - from)).coerceIn(0f, 1f)

    fun select(index: Int, pager: PagerState, scope: kotlinx.coroutines.CoroutineScope) {
        val start = if (running) position.value else pager.currentPage + pager.currentPageOffsetFraction
        val leaving = if (running) (if (slide >= 0.5f) to else from) else start.roundToInt()
        if (index == leaving && !running && pager.currentPageOffsetFraction == 0f) return
        job?.cancel()
        from = leaving
        to = index
        job = scope.launch {
            try {
                position.snapTo(start)
                running = true
                withFrameNanos { }
                pager.scrollToPage(index)
                position.animateTo(index.toFloat(), tween(NavSwitchMillis, easing = NavEaseOutQuint))
            } finally {
                if (job === coroutineContext[Job]) running = false
            }
        }
    }

}

/**
 * Places a pager page where a running [SectionSwitch] wants it, wherever the pager itself stands:
 * the switch holds every page composed for a frame before the pager jumps to the target, or the
 * page being left would be disposed and drawn afresh, empty.
 */
private fun Modifier.sectionPage(page: Int, switch: SectionSwitch, pager: PagerState): Modifier = graphicsLayer {
    if (!switch.running) return@graphicsLayer
    val from = switch.from
    val to = switch.to
    val slide = switch.slide
    val direction = if (to >= from) 1f else -1f
    val resting = (page - pager.currentPage - pager.currentPageOffsetFraction) * size.width
    when (page) {
        to -> translationX = direction * (1f - slide) * size.width - resting
        from -> translationX = -direction * slide * size.width - resting
        else -> alpha = 0f
    }
}

/** Belongs to the gallery: it fades out as the pager leaves page 0, exactly as the original. */
@Composable
private fun SendButton(
    visible: Boolean,
    position: () -> Float,
    bottom: Dp,
    onTap: () -> Unit,
    modifier: Modifier,
) {
    val cs = MaterialTheme.colorScheme
    if (!visible) return
    val onGallery by remember(position) { derivedStateOf { position() < 1f } }
    if (!onGallery) return
    Box(modifier.padding(end = 16.dp, bottom = bottom).graphicsLayer {
        alpha = (1f - position()).coerceIn(0f, 1f)
    }) {
        KometPill(
            color = cs.primary,
            shape = RoundedCornerShape(percent = 50),
            elevated = true,
            onTap = { if (position() <= 0.5f) onTap() },
        ) {
            Box(Modifier.size(52.dp), contentAlignment = Alignment.Center) {
                SymbolIcon(Symbols.send, color = cs.onPrimary, size = 24.dp, weight = 500)
            }
        }
    }
}

private const val LOAD_AHEAD = 24
