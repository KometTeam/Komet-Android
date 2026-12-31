package pw.komet.app.frontend.stories

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.BitmapFactory
import android.view.TextureView
import com.materialkolor.rememberDynamicColorScheme
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.key
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.Player
import androidx.media3.common.PlaybackException
import androidx.media3.exoplayer.ExoPlayer
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import pw.komet.app.data.complaints.ComplaintTarget
import pw.komet.app.data.complaints.ComplaintReason
import pw.komet.app.R
import pw.komet.app.data.media.PendingAttachment
import pw.komet.app.data.media.PendingAttachmentKind
import pw.komet.app.data.media.VideoStreamCache
import pw.komet.app.data.stories.StoriesRepository
import pw.komet.app.data.stories.STORY_VIDEO_QUALITY
import pw.komet.app.data.stories.Story
import pw.komet.app.data.stories.StoryOwner
import pw.komet.app.data.stories.StoryCounts
import pw.komet.app.data.stories.StoryLinkLayer
import pw.komet.app.data.stories.StoryReaction
import pw.komet.app.data.stories.StoryViewerFilter
import pw.komet.app.data.stories.storyCounts
import pw.komet.app.data.stories.StoryMedia
import pw.komet.app.data.stories.StoryPreview
import pw.komet.app.data.stories.canSave
import pw.komet.app.data.stories.photoKey
import pw.komet.app.data.stories.videoId
import pw.komet.app.frontend.LocalAccountSession
import pw.komet.app.frontend.chats.OverflowMenuItem
import pw.komet.app.frontend.contacts.ContactAvatar
import pw.komet.app.frontend.links.rememberMaxLinkOpener
import pw.komet.app.frontend.widgets.ConfirmCard
import pw.komet.app.frontend.widgets.ComplaintCard
import pw.komet.app.frontend.widgets.LocalScreenNavigator
import pw.komet.app.frontend.widgets.LocalScreenHidden
import pw.komet.app.frontend.widgets.LocalShowNotification
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols
import pw.komet.app.frontend.widgets.openExternalUrl

/** Where the viewer goes from inside: the owner's dialog and profile, which close it first. */
class StoryViewerRoutes(val openChat: (Long) -> Unit, val openProfile: (Long) -> Unit)

/** Owners page horizontally. Holding pauses playback and dragging down dismisses the viewer. */
@Composable
fun StoryViewerScreen(
    rings: List<StoryPreview>,
    startOwnerId: Long,
    onClose: () -> Unit,
    routes: StoryViewerRoutes,
    initialStories: Map<Long, List<Story>> = emptyMap(),
    singleStory: Story? = null,
    fromArchive: Boolean = false,
) {
    val dark = rememberDynamicColorScheme(seedColor = MaterialTheme.colorScheme.primary, isDark = true, isAmoled = false)
    MaterialTheme(colorScheme = dark, shapes = MaterialTheme.shapes, typography = MaterialTheme.typography) {
        StoryViewerContent(rings, startOwnerId, onClose, routes, initialStories, singleStory, fromArchive)
    }
}

@Composable
private fun StoryViewerContent(
    rings: List<StoryPreview>,
    startOwnerId: Long,
    onClose: () -> Unit,
    routes: StoryViewerRoutes,
    initialStories: Map<Long, List<Story>>,
    singleStory: Story?,
    fromArchive: Boolean,
) {
    val backdrop = MaterialTheme.colorScheme.scrim
    StorySystemBars()
    val navigator = LocalScreenNavigator.current
    val internalLinks = rememberMaxLinkOpener(navigator)
    val context = LocalContext.current
    val notify = LocalShowNotification.current
    val windowInfo = LocalWindowInfo.current
    val hiddenScreen = LocalScreenHidden.current
    var pendingLink by remember { mutableStateOf<StoryLinkLayer?>(null) }
    fun openExternal(url: String) {
        if (!openExternalUrl(context, url)) notify(context.getString(R.string.shared_link_open_failed))
    }
    fun selectLink(link: StoryLinkLayer) {
        when {
            link.blocked -> pendingLink = link
            internalLinks.open(link.url) -> Unit
            link.trusted -> openExternal(link.url)
            else -> pendingLink = link
        }
    }
    DisposableEffect(navigator, hiddenScreen.value) {
        val release = if (!hiddenScreen.value) navigator?.holdSwipe() else null
        onDispose { release?.invoke() }
    }
    val owners = remember { rings }
    if (owners.isEmpty()) {
        LaunchedEffect(Unit) { onClose() }
        return
    }
    val start = owners.indexOfFirst { it.owner.ownerId == startOwnerId }.coerceAtLeast(0)
    val pager = rememberPagerState(initialPage = start) { owners.size }
    val scope = rememberCoroutineScope()
    val dismiss = remember { Animatable(0f) }
    var height by remember { mutableFloatStateOf(1f) }
    var closing by remember { mutableStateOf(false) }
    fun close() {
        if (closing) return
        closing = true
        onClose()
    }

    Box(
        Modifier
            .fillMaxSize()
            .drawBehind { drawRect(backdrop.copy(alpha = (1f - dismiss.value / height * 1.5f).coerceIn(0f, 1f))) }
            .pointerInput(Unit) {
                height = size.height.toFloat()
                detectVerticalDragGestures(
                    onDragEnd = {
                        scope.launch {
                            if (dismiss.value > size.height / 6f) close() else dismiss.animateTo(0f, tween(250))
                        }
                    },
                    onDragCancel = { scope.launch { dismiss.animateTo(0f, tween(250)) } },
                ) { change, amount ->
                    change.consume()
                    scope.launch { dismiss.snapTo((dismiss.value + amount).coerceAtLeast(0f)) }
                }
            },
    ) {
        HorizontalPager(
            state = pager,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    translationY = dismiss.value
                    val scale = 1f - (dismiss.value / height).coerceIn(0f, 1f) * 0.2f
                    scaleX = scale
                    scaleY = scale
                },
            beyondViewportPageCount = 1,
            key = { owners[it].owner.ownerId },
        ) { page ->
            val ring = owners[page]
            val active by remember(pager, page, dismiss, windowInfo, hiddenScreen) {
                derivedStateOf {
                    pager.currentPage == page && !pager.isScrollInProgress && dismiss.value == 0f &&
                        pendingLink == null && windowInfo.isWindowFocused && !hiddenScreen.value
                }
            }
            Box(
                Modifier.fillMaxSize().graphicsLayer {
                    val offset = (pager.currentPage - page) + pager.currentPageOffsetFraction
                    cameraDistance = 12f * density
                    transformOrigin = TransformOrigin(if (offset > 0) 1f else 0f, 0.5f)
                    rotationY = (-offset * 45f).coerceIn(-90f, 90f)
                },
            ) {
                OwnerStories(
                    ring = ring,
                    initial = initialStories[ring.owner.ownerId],
                    singleStory = singleStory,
                    fromArchive = fromArchive,
                    active = active,
                    onLink = ::selectLink,
                    routes = routes,
                    onClose = ::close,
                    onNextOwner = {
                        if (page + 1 < owners.size) scope.launch { pager.animateScrollToPage(page + 1) } else close()
                    },
                    onPreviousOwner = {
                        if (page > 0) scope.launch { pager.animateScrollToPage(page - 1) }
                    },
                )
            }
        }
    }
    pendingLink?.let { link ->
        if (link.blocked) {
            AlertDialog(
                onDismissRequest = { pendingLink = null },
                title = { Text(stringResource(R.string.story_link_blocked)) },
                text = { Text(link.url) },
                confirmButton = {
                    androidx.compose.material3.TextButton(onClick = { pendingLink = null }) {
                        Text(stringResource(android.R.string.ok))
                    }
                },
            )
        } else {
            ConfirmCard(
                title = stringResource(R.string.link_disguised_title),
                message = link.url,
                confirmLabel = stringResource(R.string.chat_preview_open),
                cancelLabel = stringResource(android.R.string.cancel),
                destructive = false,
                onConfirm = {
                    pendingLink = null
                    openExternal(link.url)
                },
                onDismiss = { pendingLink = null },
            )
        }
    }
}

@Composable
private fun OwnerStories(
    ring: StoryPreview,
    initial: List<Story>?,
    singleStory: Story?,
    fromArchive: Boolean,
    active: Boolean,
    onLink: (StoryLinkLayer) -> Unit,
    routes: StoryViewerRoutes,
    onClose: () -> Unit,
    onNextOwner: () -> Unit,
    onPreviousOwner: () -> Unit,
) {
    val account = LocalAccountSession.current
    val repository = account.stories
    val state by repository.state.collectAsStateWithLifecycle()
    val config by repository.config.collectAsStateWithLifecycle()
    val ownerId = ring.owner.ownerId
    val own = ring.owner.isUser && ownerId == account.accountId
    val cached = state.stories[ownerId]
    var linked by remember(singleStory) { mutableStateOf(singleStory) }
    val known = if (singleStory == null) cached ?: initial else {
        val cachedStory = cached?.firstOrNull { it.id == singleStory.id && it.owner == singleStory.owner }
        var wasCached by remember(singleStory) { mutableStateOf(false) }
        LaunchedEffect(cachedStory != null) { if (cachedStory != null) wasCached = true }
        val exact = cachedStory ?: linked?.takeUnless { wasCached && !fromArchive }
        remember(exact) { listOfNotNull(exact) }
    }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    val showExpired = fromArchive && own && singleStory != null
    LaunchedEffect(known, now, showExpired) {
        if (showExpired) return@LaunchedEffect
        val nextExpiry = known?.map { it.expiresAt }?.filter { it > now }?.minOrNull() ?: return@LaunchedEffect
        delay((nextExpiry - System.currentTimeMillis()).coerceAtLeast(0L))
        now = System.currentTimeMillis()
    }
    val stories = remember(known, now, showExpired) { if (showExpired) known.orEmpty() else known.orEmpty().filter { !it.expiredAt(now) } }
    var loading by remember { mutableStateOf(known == null) }
    LaunchedEffect(ownerId) {
        if (singleStory == null && initial == null) repository.storiesOf(ring.owner)
        loading = false
    }
    var selectedId by remember(ownerId) { mutableStateOf<Long?>(null) }
    val index = stories.indexOfFirst { it.id == selectedId }.takeIf { it >= 0 }
        ?: if (selectedId == null && ring.readCount in stories.indices) ring.readCount else 0
    val story = stories.getOrNull(index)
    LaunchedEffect(story?.id) { selectedId = story?.id }
    var photoProgress by remember(story?.id) { mutableFloatStateOf(0f) }
    var pressed by remember { mutableStateOf(false) }
    var heldLink by remember(story?.id) { mutableStateOf<Pair<StoryLinkLayer, Offset>?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    var typing by remember { mutableStateOf(false) }
    var confirmDelete by remember(story?.id) { mutableStateOf(false) }
    var deleting by remember(story?.id) { mutableStateOf(false) }
    var saving by remember { mutableStateOf<Story?>(null) }
    var reporting by remember(story?.id) { mutableStateOf(false) }
    var statistics by remember(story?.id) { mutableStateOf<StoryViewerFilter?>(null) }
    var editingAudience by remember(story?.id) { mutableStateOf(false) }
    var counts by remember(story?.id) { mutableStateOf<StoryCounts?>(null) }
    LaunchedEffect(active, story?.id) {
        if (own && active && story != null && story.media !is StoryMedia.Unsupported) {
            try {
                counts = repository.storyCounts(story)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Keep the counts supplied with the story when the refresh is unavailable.
            }
        }
    }
    var mediaReady by remember(story?.id) { mutableStateOf(false) }
    var videoProgress by remember(story?.id) { mutableFloatStateOf(0f) }
    var resumed by remember { mutableStateOf(true) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) resumed = false
            if (event == Lifecycle.Event.ON_RESUME) resumed = true
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val playbackAllowed = active && resumed && !pressed && !menuOpen && !typing && heldLink == null &&
        !confirmDelete && !reporting && statistics == null && !editingAudience && saving == null
    val playing = playbackAllowed && mediaReady

    fun next() {
        if (index + 1 < stories.size) selectedId = stories[index + 1].id else onNextOwner()
    }
    fun previous() {
        if (index > 0) selectedId = stories[index - 1].id else onPreviousOwner()
    }
    val goNext by rememberUpdatedState<() -> Unit> { next() }
    val goPrevious by rememberUpdatedState<() -> Unit> { previous() }
    val selectLink by rememberUpdatedState(onLink)
    val links = if (active && mediaReady && story?.media !is StoryMedia.Unsupported) story?.linkLayers.orEmpty() else emptyList()
    val currentLinks by rememberUpdatedState(links)

    val marked = remember(ownerId) { mutableSetOf<Long>() }
    val scope = rememberCoroutineScope()
    LaunchedEffect(story?.id, active, mediaReady) {
        if (!own && story != null && story.media !is StoryMedia.Unsupported && active && mediaReady &&
            !story.expiredAt(System.currentTimeMillis()) && marked.add(story.id)
        ) {
            scope.launch { repository.mark(story) }
        }
    }
    LaunchedEffect(loading, stories.isEmpty(), active, saving) {
        if (!loading && stories.isEmpty() && active && saving == null) onNextOwner()
    }
    val photoMillis = config.photoDurationSeconds * 1000L
    if (story != null && story.media !is StoryMedia.Video) {
        LaunchedEffect(story.id, playing) {
            if (!playing) return@LaunchedEffect
            var last = withFrameNanos { it }
            while (true) {
                val frame = withFrameNanos { it }
                val step = (frame - last) / 1_000_000f / photoMillis
                last = frame
                photoProgress = (photoProgress + step).coerceAtMost(1f)
                if (photoProgress >= 1f) {
                    goNext()
                    break
                }
            }
        }
    }

    val mediaScrim = MaterialTheme.colorScheme.scrim
    val position = story?.let { stringResource(R.string.story_position, index + 1, stories.size) }
    val previousLabel = stringResource(R.string.story_previous)
    val nextLabel = stringResource(R.string.story_next)
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            val cardWidth = if (maxWidth / maxHeight > 9f / 16f) maxHeight * 9f / 16f else maxWidth
            Box(
                Modifier
                    .width(cardWidth)
                    .aspectRatio(9f / 16f)
                    .clip(MaterialTheme.shapes.large)
                    .background(mediaScrim)
                    .then(if (position == null) Modifier else Modifier.semantics {
                        contentDescription = position
                        customActions = buildList {
                            add(CustomAccessibilityAction(previousLabel) { goPrevious(); true })
                            add(CustomAccessibilityAction(nextLabel) { goNext(); true })
                            for (link in links) add(CustomAccessibilityAction(link.url) { selectLink(link); true })
                        }
                    })
                    .pointerInput(story?.id) {
                        detectTapGestures(
                            onPress = {
                                pressed = true
                                try {
                                    tryAwaitRelease()
                                } finally {
                                    pressed = false
                                }
                            },
                            onLongPress = { at ->
                                currentLinks.lastOrNull { it.contains(at.x, at.y, size.width, size.height) }?.let {
                                    heldLink = it to at
                                }
                            },
                            onTap = { at ->
                                val link = currentLinks.lastOrNull { it.contains(at.x, at.y, size.width, size.height) }
                                when {
                                    link != null -> selectLink(link)
                                    at.x < size.width * 0.25f -> goPrevious()
                                    else -> goNext()
                                }
                            },
                        )
                    },
            ) {
                when (val media = story?.media) {
                    null -> if (loading) {
                        CircularProgressIndicator(Modifier.align(Alignment.Center).size(36.dp), color = Color.White, strokeWidth = 3.dp)
                    }
                    is StoryMedia.Photo -> StoryPhoto(story, media) { mediaReady = true }
                    is StoryMedia.Video -> StoryVideo(
                        story = story,
                        media = media,
                        playing = playbackAllowed,
                        onReady = { mediaReady = true },
                        onProgress = { fraction -> videoProgress = fraction },
                        onEnded = { next() },
                    )
                    is StoryMedia.Unsupported -> {
                        LaunchedEffect(story.id) { mediaReady = true }
                        Text(
                            text = stringResource(R.string.story_unsupported),
                            color = Color.White,
                            style = MaterialTheme.typography.bodyLarge,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.align(Alignment.Center).padding(32.dp),
                        )
                    }
                }
                heldLink?.let { (link, point) ->
                    val clipboard = LocalClipboardManager.current
                    Box(Modifier.absoluteOffset { IntOffset(point.x.toInt(), point.y.toInt()) }) {
                        DropdownMenu(expanded = true, onDismissRequest = { heldLink = null }) {
                            OverflowMenuItem(Symbols.open_in_new, stringResource(R.string.chat_preview_open)) {
                                heldLink = null
                                selectLink(link)
                            }
                            OverflowMenuItem(Symbols.content_copy, stringResource(R.string.msg_actions_copy_link)) {
                                heldLink = null
                                clipboard.setText(AnnotatedString(link.url))
                            }
                        }
                    }
                }
            }
            Column(
                Modifier.width(cardWidth.coerceAtLeast(320.dp)).clip(MaterialTheme.shapes.large)
                    .background(Brush.verticalGradient(
                        0f to mediaScrim.copy(alpha = 0.84f), 0.82f to mediaScrim.copy(alpha = 0.68f), 1f to Color.Transparent,
                    ))
                    .padding(top = 12.dp, bottom = 8.dp),
            ) {
                StoryProgressBars(count = stories.size.coerceAtLeast(1), current = index.coerceAtLeast(0), progress = { if (story?.media is StoryMedia.Video) videoProgress else photoProgress })
                StoryHeader(
                    owner = ring.owner,
                    own = own,
                    story = story,
                    hidden = ownerId in state.hidden,
                    menuOpen = menuOpen,
                    onMenu = { menuOpen = it },
                    onClose = onClose,
                    routes = routes,
                    onSave = { if (saving == null) saving = it },
                    onDelete = if (own && !fromArchive) ({ confirmDelete = true }) else null,
                    onReport = { reporting = true },
                    onEditAudience = if (own && !fromArchive) ({ editingAudience = true }) else null,
                )
            }
        }
        StoryBottomBar(
            story = story,
            own = own,
            counts = counts,
            onStatistics = { statistics = it },
            onReaction = { reaction -> if (singleStory != null && story != null) linked = story.copy(reaction = reaction) },
            onTyping = { typing = it },
        )
    }

    saving?.let { StorySaveDialog(it, onDismiss = { saving = null }) }
    statistics?.let { filter ->
        if (story != null && own) {
            StoryStatisticsSheet(story, counts, initialFilter = filter, onProfile = routes.openProfile, onDismiss = { statistics = null })
        }
    }
    if (editingAudience && story != null && own && !fromArchive) {
        StoryAudienceDialog(
            story = story,
            onSaved = { edited ->
                if (singleStory != null) linked = edited
                editingAudience = false
            },
            onDismiss = { editingAudience = false },
        )
    }
    if (reporting && story != null && !own && story.allowsComplaints) {
        val notify = LocalShowNotification.current
        val sent = stringResource(R.string.chat_info_complaint_sent)
        val failed = stringResource(R.string.chat_info_complaint_failed)
        val defaultReason = stringResource(R.string.story_report_default)
        ComplaintCard(
            loadReasons = {
                account.complaints.reasonsFor(ComplaintTarget.STORY).ifEmpty {
                    // MAX jz4 uses reason 7 when the server has no categories for this type.
                    listOf(ComplaintReason(7, defaultReason))
                }
            },
            onSend = { reason ->
                val ok = account.complaints.send(ComplaintTarget.STORY, reason, listOf(story.id), parentId = ownerId)
                notify(if (ok) sent else failed)
                ok
            },
            onDismiss = { reporting = false },
        )
    }
    if (confirmDelete && story != null && own && !fromArchive) {
        val showNotification = LocalShowNotification.current
        val failed = stringResource(R.string.story_delete_failed)
        ConfirmCard(
            title = stringResource(R.string.story_delete_title),
            message = stringResource(R.string.story_viewer_delete_message),
            confirmLabel = stringResource(R.string.story_menu_delete),
            cancelLabel = stringResource(android.R.string.cancel),
            destructive = true,
            onConfirm = {
                if (!deleting) {
                    deleting = true
                    scope.launch {
                        try {
                            if (!repository.delete(story)) showNotification(failed)
                            else if (stories.size <= 1) onClose()
                        } finally {
                            deleting = false
                            confirmDelete = false
                        }
                    }
                }
            },
            onDismiss = { if (!deleting) confirmDelete = false },
        )
    }
}

/** MAX's story progress: one 4 dp pill per story, 4 dp apart, filled white up to where the story is. */
@Composable
private fun StoryProgressBars(count: Int, current: Int, progress: () -> Float) {
    val track = Color.White.copy(alpha = 0.35f)
    Box(
        Modifier
            .fillMaxWidth()
            .height(4.dp)
            .padding(horizontal = 12.dp)
            .drawBehind {
                val gap = 4.dp.toPx()
                val width = (size.width - gap * (count - 1)) / count
                val radius = CornerRadius(size.height / 2f)
                for (i in 0 until count) {
                    val left = i * (width + gap)
                    drawRoundRect(track, Offset(left, 0f), Size(width, size.height), radius)
                    val fill = when {
                        i < current -> 1f
                        i == current -> progress()
                        else -> 0f
                    }
                    if (fill > 0f) drawRoundRect(Color.White, Offset(left, 0f), Size(width * fill.coerceIn(0f, 1f), size.height), radius)
                }
            },
    )
}

@Composable
private fun StoryHeader(
    owner: StoryOwner,
    own: Boolean,
    story: Story?,
    hidden: Boolean,
    menuOpen: Boolean,
    onMenu: (Boolean) -> Unit,
    onClose: () -> Unit,
    routes: StoryViewerRoutes,
    onSave: (Story) -> Unit,
    onDelete: (() -> Unit)?,
    onReport: () -> Unit,
    onEditAudience: (() -> Unit)?,
) {
    val account = LocalAccountSession.current
    val ownerId = owner.ownerId
    val look = rememberStoryOwnerLook(owner)
    val name = if (own) stringResource(R.string.story_ring_your_story) else look.name ?: stringResource(R.string.call_unknown_name)
    val scope = rememberCoroutineScope()
    val showNotification = LocalShowNotification.current
    val hiddenText = stringResource(R.string.story_author_hidden)
    val shownText = stringResource(R.string.story_author_unhidden)
    val failedText = stringResource(R.string.story_action_failed)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f).clip(MaterialTheme.shapes.large)
                .then(if (!own && story?.allowsProfile == true) {
                    Modifier.clickable(role = Role.Button, onClickLabel = stringResource(R.string.story_menu_profile)) { routes.openProfile(ownerId) }
                } else Modifier)
                .heightIn(min = 48.dp).padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ContactAvatar(name, 36.dp, look.avatarUrl, modifier = Modifier.clearAndSetSemantics {})
            Column {
                Text(name, color = Color.White, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (story != null && story.time > 0) {
                    Text(storyAge(story.time), color = Color.White, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        val supported = story != null && story.media !is StoryMedia.Unsupported
        val canSave = story?.canSave(account.accountId) == true
        val authorActions = onDelete != null || onEditAudience != null
        val visitorActions = !own && story != null && (story.allowsProfile || story.allowsHidingAuthor ||
            (supported && story.allowsComplaints))
        if (story != null && (canSave || authorActions || visitorActions)) Box {
            MediaActionButton(Symbols.more_vert, stringResource(R.string.attach_sheet_more_actions)) { onMenu(true) }
            DropdownMenu(
                expanded = menuOpen,
                onDismissRequest = { onMenu(false) },
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = MaterialTheme.shapes.medium,
            ) {
                if (!own && story.allowsProfile) {
                    OverflowMenuItem(Symbols.person, stringResource(R.string.story_menu_profile)) {
                        onMenu(false)
                        routes.openProfile(ownerId)
                    }
                }
                if (!own && story.allowsHidingAuthor) {
                    OverflowMenuItem(
                        if (hidden) Symbols.visibility else Symbols.visibility_off,
                        stringResource(if (hidden) R.string.story_menu_show else R.string.story_menu_hide),
                    ) {
                        onMenu(false)
                        val hide = !hidden
                        scope.launch {
                            val ok = account.stories.setAuthorHidden(ownerId, hide)
                            showNotification(if (!ok) failedText else if (hide) hiddenText else shownText)
                        }
                    }
                }
                if (canSave) {
                    OverflowMenuItem(Symbols.download, stringResource(R.string.story_menu_save)) {
                        onMenu(false)
                        onSave(story)
                    }
                }
                if (!own && supported && story.allowsComplaints) {
                    OverflowMenuItem(Symbols.flag, stringResource(R.string.story_menu_report)) {
                        onMenu(false)
                        onReport()
                    }
                }
                if (onEditAudience != null) {
                    OverflowMenuItem(Symbols.visibility, stringResource(R.string.story_edit_audience)) {
                        onMenu(false)
                        onEditAudience()
                    }
                }
                if (onDelete != null) {
                    OverflowMenuItem(Symbols.delete, stringResource(R.string.story_menu_delete)) {
                        onMenu(false)
                        onDelete()
                    }
                }
            }
        }
        MediaActionButton(Symbols.close, stringResource(R.string.video_viewer_close), onClose)
    }
}

@Composable
private fun MediaActionButton(symbol: Int, label: String, onClick: () -> Unit) {
    FilledIconButton(
        onClick = onClick,
        colors = IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.scrim.copy(alpha = 0.66f), contentColor = Color.White),
    ) {
        StoryActionIcon(symbol, label)
    }
}

@Composable
private fun StoryActionIcon(symbol: Int, label: String, filled: Boolean = false) {
    SymbolIcon(symbol, LocalContentColor.current, fill = filled, modifier = Modifier.clearAndSetSemantics { contentDescription = label })
}

@Composable
private fun storyAge(time: Long): String {
    val minutes = ((System.currentTimeMillis() - time) / 60_000L).coerceAtLeast(0)
    return when {
        minutes < 1 -> stringResource(R.string.story_viewer_just_now)
        minutes < 60 -> stringResource(R.string.story_viewer_minutes_ago, minutes.toInt())
        minutes < 24 * 60 -> stringResource(R.string.story_viewer_hours_ago, (minutes / 60).toInt())
        else -> stringResource(R.string.story_viewer_days_ago, (minutes / (24 * 60)).toInt())
    }
}

@Composable
private fun BlurredPreview(preview: ByteArray?) {
    val bitmap = remember(preview) { preview?.let { runCatching { BitmapFactory.decodeByteArray(it, 0, it.size) }.getOrNull() } }
    if (bitmap != null) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().blur(24.dp),
        )
    }
}

@Composable
private fun StoryPhoto(story: Story, media: StoryMedia.Photo, onReady: () -> Unit) {
    val context = LocalContext.current
    var attempt by remember(story.id, media.url) { mutableIntStateOf(0) }
    var failed by remember(story.id, media.url, attempt) { mutableStateOf(false) }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        BlurredPreview(media.preview)
        if (media.url == null || failed) {
            StoryMediaFailure(onRetry = if (media.url == null) null else ({ attempt++ }))
        } else {
            key(story.id, media.url, attempt) {
                val request = remember(context, story.owner, story.id, media.url) {
                    ImageRequest.Builder(context).data(media.url)
                        .memoryCacheKey(story.photoKey).diskCacheKey(story.photoKey).build()
                }
                AsyncImage(
                    model = request,
                    contentDescription = null,
                    contentScale = if (media.height > 0 && media.width * 16f > media.height * 9f * 1.15f) ContentScale.Fit else ContentScale.Crop,
                    onSuccess = { onReady() },
                    onError = { failed = true },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

@Composable
private fun StoryMediaFailure(onRetry: (() -> Unit)?) {
    Surface(
        modifier = Modifier.padding(16.dp),
        shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(
            Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(stringResource(R.string.photo_viewer_media_load_failed), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
            if (onRetry != null) {
                FilledTonalButton(onClick = onRetry) { Text(stringResource(R.string.send_failed_retry)) }
            }
        }
    }
}

@Composable
private fun StoryVideo(
    story: Story,
    media: StoryMedia.Video,
    playing: Boolean,
    onReady: () -> Unit,
    onProgress: (Float) -> Unit,
    onEnded: () -> Unit,
) {
    val url = media.url
    val context = LocalContext.current
    var failed by remember(story.id, url) { mutableStateOf(false) }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        BlurredPreview(media.preview)
        if (media.thumbnailUrl != null) {
            AsyncImage(model = media.thumbnailUrl, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        if (url == null || failed) {
            StoryMediaFailure(onRetry = if (url == null) null else ({ failed = false }))
            return@Box
        }
        val player = remember(context, story.id, url) {
            ExoPlayer.Builder(context).setMediaSourceFactory(VideoStreamCache.mediaSourceFactory(context)).build()
        }
        val ready by rememberUpdatedState(onReady)
        val ended by rememberUpdatedState(onEnded)
        val report by rememberUpdatedState(onProgress)
        var rendered by remember(player) { mutableStateOf(false) }
        var finished by remember(player) { mutableStateOf(false) }
        DisposableEffect(player) {
            val listener = object : Player.Listener {
                override fun onRenderedFirstFrame() {
                    rendered = true
                    ready()
                }
                override fun onPlaybackStateChanged(state: Int) {
                    if (state == Player.STATE_ENDED) finished = true
                }
                override fun onPlayerError(error: PlaybackException) {
                    failed = true
                }
            }
            player.addListener(listener)
            player.setMediaItem(VideoStreamCache.item(url, story.videoId, STORY_VIDEO_QUALITY))
            player.prepare()
            onDispose {
                player.removeListener(listener)
                player.release()
            }
        }
        LaunchedEffect(player, playing, finished) {
            player.playWhenReady = playing
            if (!playing) return@LaunchedEffect
            if (finished) {
                ended()
                return@LaunchedEffect
            }
            while (true) {
                withFrameNanos { }
                val duration = player.duration
                if (duration > 0) report((player.currentPosition.toFloat() / duration).coerceIn(0f, 1f))
            }
        }
        key(player) {
            AndroidView(
                factory = { TextureView(it).also(player::setVideoTextureView) },
                modifier = Modifier.fillMaxSize().graphicsLayer { alpha = if (rendered) 1f else 0f },
            )
        }
    }
}

@Composable
private fun StoryBottomBar(
    story: Story?, own: Boolean, counts: StoryCounts?, onStatistics: (StoryViewerFilter) -> Unit,
    onReaction: (StoryReaction?) -> Unit, onTyping: (Boolean) -> Unit,
) {
    val account = LocalAccountSession.current
    val scope = rememberCoroutineScope()
    val showNotification = LocalShowNotification.current
    val focus = LocalFocusManager.current
    val sentText = stringResource(R.string.story_reply_sent)
    val failedText = stringResource(R.string.story_reply_failed)
    val encryptedText = stringResource(R.string.story_reply_encrypted)
    val likeFailed = stringResource(R.string.story_like_failed)
    var text by remember(story?.owner?.ownerId) { mutableStateOf("") }
    Box(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer).navigationBarsPadding().imePadding(),
        contentAlignment = Alignment.Center,
    ) {
        if (story == null || story.media is StoryMedia.Unsupported) return@Box
        if (own) {
            StoryStatsBar(counts?.views ?: story.viewsCount, counts?.reactions ?: story.reactionsCount, onStatistics)
            return@Box
        }
        Row(
            Modifier.widthIn(max = 600.dp).fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (story.allowsReplies) {
                fun send() {
                    val reply = text.trim()
                    if (reply.isEmpty()) return
                    val chatId = story.owner.ownerId xor account.accountId
                    if (account.crypto.isEnabled(chatId)) {
                        showNotification(encryptedText)
                        return
                    }
                    val queued = account.outbox.enqueue(
                        chatId,
                        reply,
                        attachments = listOf(
                            PendingAttachment(
                                kind = PendingAttachmentKind.STORY_REPLY,
                                uri = "",
                                name = "story",
                                contactId = story.owner.ownerId,
                                storyId = story.id,
                                storyOwnerType = story.owner.type,
                            ),
                        ),
                    )
                    showNotification(if (queued != null) sentText else failedText)
                    text = ""
                    focus.clearFocus()
                }
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    modifier = Modifier.weight(1f).onFocusChanged { onTyping(it.isFocused) },
                    singleLine = true,
                    shape = CircleShape,
                    placeholder = { Text(stringResource(R.string.story_reply_hint), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    textStyle = MaterialTheme.typography.bodyLarge,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { send() }),
                )
                if (text.isNotBlank()) {
                    FilledIconButton(onClick = ::send) { StoryActionIcon(Symbols.send, stringResource(R.string.paste_attach_send), filled = true) }
                }
            } else {
                Spacer(Modifier.weight(1f))
            }
            if (story.allowsReactions && text.isBlank()) {
                val liked = story.reaction != null
                FilledTonalIconToggleButton(checked = liked, onCheckedChange = { selected ->
                    scope.launch {
                        val reaction = if (selected) StoriesRepository.LIKE else null
                        if (account.stories.react(story, reaction)) onReaction(reaction) else showNotification(likeFailed)
                    }
                }) {
                    StoryActionIcon(Symbols.favorite, stringResource(R.string.story_like), filled = liked)
                }
            }
        }
    }
}

@Composable
private fun StoryStatsBar(views: Int?, reactions: Int?, onClick: (StoryViewerFilter) -> Unit) {
    Row(
        Modifier.widthIn(max = 600.dp).fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StoryStatisticButton(stringResource(R.string.story_stats_views), Symbols.visibility, views, Modifier.weight(1f)) {
            onClick(StoryViewerFilter.Views)
        }
        StoryStatisticButton(stringResource(R.string.story_stats_reactions), Symbols.favorite, reactions, Modifier.weight(1f)) {
            onClick(StoryViewerFilter.Reactions)
        }
    }
}

@Preview(name = "Story activity controls", locale = "ru", widthDp = 360, showBackground = true)
@Composable
private fun StoryStatsBarPreview() {
    MaterialTheme {
        Surface(color = MaterialTheme.colorScheme.surfaceContainer) { StoryStatsBar(42, 7) {} }
    }
}

@Composable
private fun StoryStatisticButton(label: String, symbol: Int, count: Int?, modifier: Modifier, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = modifier.semantics { role = Role.Button },
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    ) {
        Row(
            Modifier.heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            SymbolIcon(symbol, LocalContentColor.current, size = 20.dp, modifier = Modifier.clearAndSetSemantics {})
            Column {
                if (count != null) Text(count.toString(), style = MaterialTheme.typography.titleMedium)
                Text(label, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

/** The top is an immersive media stage and the navigation bar follows the themed controls. */
@Composable
internal fun StorySystemBars(lightNavigation: Boolean = MaterialTheme.colorScheme.surfaceContainer.luminance() > 0.179f) {
    val view = LocalView.current
    DisposableEffect(view, lightNavigation) {
        val window = view.context.findActivity()?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        val before = controller?.isAppearanceLightStatusBars
        val beforeNav = controller?.isAppearanceLightNavigationBars
        controller?.isAppearanceLightStatusBars = false
        controller?.isAppearanceLightNavigationBars = lightNavigation
        onDispose {
            before?.let { controller.isAppearanceLightStatusBars = it }
            beforeNav?.let { controller.isAppearanceLightNavigationBars = it }
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
