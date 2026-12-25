package pw.komet.app.frontend.stories

import androidx.compose.runtime.*
import androidx.compose.material3.*
import androidx.compose.foundation.layout.*
import android.net.Uri
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.ui.geometry.Rect
import pw.komet.app.core.config.AppearanceConfig
import pw.komet.app.frontend.widgets.NavEaseOutQuint
import pw.komet.app.frontend.widgets.LocalScreenHidden
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import pw.komet.app.R
import pw.komet.app.backend.ApiError
import pw.komet.app.backend.ApiException
import pw.komet.app.backend.protocol.ProtocolJson
import pw.komet.app.backend.text
import pw.komet.app.data.media.MediaException
import pw.komet.app.data.media.GalleryItem
import pw.komet.app.data.media.PickedMediaStore
import pw.komet.app.data.media.edit.PhotoMarkupBaker
import pw.komet.app.data.stories.StoryUpload
import pw.komet.app.data.stories.StoryAudience
import pw.komet.app.data.stories.StoryLimitReached
import pw.komet.app.frontend.LocalAccountSession
import pw.komet.app.frontend.chats.chat.attach.ContactPickerPage
import pw.komet.app.frontend.chats.chat.attach.crop.PhotoCropDialog
import pw.komet.app.frontend.chats.chat.attach.edit.ColorPickerPanel
import pw.komet.app.frontend.chats.chat.attach.edit.EditTab
import pw.komet.app.frontend.chats.chat.attach.edit.MarkupWorkspace
import pw.komet.app.frontend.chats.chat.attach.edit.PhotoAdjustDialog
import pw.komet.app.frontend.chats.chat.attach.edit.PhotoMarkupDialog
import pw.komet.app.frontend.chats.chat.attach.video.DeviceVideoTranscoding
import pw.komet.app.frontend.chats.chat.attach.video.SheetVideoEdits
import pw.komet.app.frontend.chats.chat.attach.video.VideoPreviewDialog
import pw.komet.app.frontend.widgets.LocalShowNotification
import pw.komet.app.frontend.widgets.ScreenNavigator
import pw.komet.app.frontend.widgets.ScreenNavigatorHost
import pw.komet.app.frontend.widgets.launchIfPossible
import java.io.File
import java.util.UUID

private const val STORY_COMPOSER = "StoryComposer"
private data class StoryEditorMedia(val source: String, val video: Boolean)

@Serializable
internal data class StoryDraftForm(
    val accountId: Long,
    val source: String? = null,
    val video: Boolean = false,
    val audience: StoryAudience = StoryAudience.Contacts,
    val hours: Int = 24,
    val exclusions: List<Long>? = null,
    val stickers: List<StorySticker> = emptyList(),
    val cid: Long? = null,
    val awaitingConfirmation: Boolean = false,
    val publishSheetOpen: Boolean = false,
)

private class StoryDraftSession(initial: StoryDraftForm, val restored: Boolean = false) {
    val state = mutableStateOf(initial)
}

internal fun restoreStoryDraft(saved: String, accountId: Long): StoryDraftForm? =
    ProtocolJson.decodeFromString(StoryDraftForm.serializer(), saved).takeIf { it.accountId == accountId }

private val LocalStoryDraft = staticCompositionLocalOf<MutableState<StoryDraftForm>> { error("Missing story draft owner") }

/** The form and the open route are saved together, outside the per-navigation-entry composition. */
@Composable
internal fun StoryDraftNavigatorHost(navigator: ScreenNavigator, base: @Composable () -> Unit) {
    val account = LocalAccountSession.current
    val accountId = account.accountId
    key(accountId) {
        val session = rememberSaveable(saver = Saver<StoryDraftSession, String>(
            save = {
                if (navigator.stack.lastOrNull()?.screenName == STORY_COMPOSER && !navigator.closing) {
                    ProtocolJson.encodeToString(StoryDraftForm.serializer(), it.state.value)
                } else null
            },
            restore = { saved -> restoreStoryDraft(saved, accountId)?.let { StoryDraftSession(it, restored = true) } },
        )) { StoryDraftSession(StoryDraftForm(accountId)) }
        LaunchedEffect(navigator) { if (session.restored) navigator.openStoryComposer() }
        CompositionLocalProvider(LocalStoryDraft provides session.state) { ScreenNavigatorHost(navigator, base) }
    }
}

private fun discardDraftSource(source: String?) {
    source?.let(Uri::parse)?.takeIf { it.scheme == "file" }?.let(PickedMediaStore::discard)
}

fun ScreenNavigator.openStoryComposer(origin: (() -> Rect?)? = null) = pushRecorder(STORY_COMPOSER, origin ?: { null }) {
    val navigator = this
    val activity = LocalActivity.current
    val account = LocalAccountSession.current
    val draft = LocalStoryDraft.current
    DisposableEffect(navigator, draft) {
        onDispose {
            if (navigator.stack.none { it.screenName == STORY_COMPOSER } || activity?.isFinishing == true || !account.scope.isActive) {
                discardDraftSource(draft.value.source)
                draft.value = StoryDraftForm(account.accountId)
            }
        }
    }
    StoryComposer(this)
}

@Composable
private fun StoryComposer(navigator: ScreenNavigator) {
    val context = LocalContext.current
    val account = LocalAccountSession.current
    val scope = rememberCoroutineScope()
    val notify = LocalShowNotification.current
    val draft = LocalStoryDraft.current
    val form = draft.value
    val source = form.source
    val video = form.video
    val stickers = form.stickers
    val hours = form.hours
    val exclusions = form.exclusions
    val awaitingConfirmation = form.awaitingConfirmation
    var composingText by rememberSaveable { mutableStateOf(false) }
    var discardDialog by rememberSaveable { mutableStateOf(false) }
    fun replaceSource(next: String, isVideo: Boolean = video, keepStickers: Boolean = true) {
        val old = draft.value
        if (next != old.source) discardDraftSource(old.source)
        draft.value = old.copy(source = next, video = isVideo, stickers = if (keepStickers) old.stickers else emptyList(),
            cid = null, awaitingConfirmation = false, publishSheetOpen = false)
    }
    fun updateStickers(next: List<StorySticker>) {
        draft.value = draft.value.copy(stickers = next, cid = null, awaitingConfirmation = false)
    }
    val config by account.stories.config.collectAsStateWithLifecycle()
    val stickerPainter = remember(context) { StoryStickerPainter(context) }
    var stickerForm by remember(source) { mutableStateOf<Int?>(null) }
    var choosingContacts by remember { mutableStateOf(false) }
    var privacyFailed by remember { mutableStateOf(false) }
    var needsExplicitExclusions by remember { mutableStateOf(false) }
    var privacyAttempt by remember { mutableIntStateOf(0) }
    val configReady by account.stories.publicationConfigReady.collectAsStateWithLifecycle()
    LaunchedEffect(account, configReady, config.blacklistEnabled, privacyAttempt) {
        if (!configReady) return@LaunchedEffect
        privacyFailed = false
        needsExplicitExclusions = false
        if (!config.blacklistEnabled) {
            draft.value = draft.value.copy(exclusions = null)
        } else if (exclusions == null) {
            try {
                val previous = account.stories.publishingExclusions()
                needsExplicitExclusions = previous == null
                draft.value = draft.value.copy(exclusions = previous)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                privacyFailed = true
            }
        }
    }
    val privacyReady = configReady && (!config.blacklistEnabled || exclusions != null)
    var movieDuration by remember(source) { mutableLongStateOf(0L) }
    val canPickMovie = !video || movieDuration <= config.pickLimitSeconds * 1000L
    val needsTrim = video && movieDuration > config.trimLimitSeconds * 1000L
    var publishing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var previewReady by remember(source) { mutableStateOf(false) }
    var editor by remember(source) { mutableStateOf<StoryEdit?>(null) }
    var exporting by remember { mutableStateOf(false) }
    var importing by remember { mutableStateOf(false) }
    val busy = publishing || exporting || importing
    val canEditDraft = !busy && !awaitingConfirmation
    val onPicked by rememberUpdatedState<(Uri?) -> Unit> { uri ->
        if (uri != null) {
            importing = true
            scope.launch {
                try {
                    val copy = PickedMediaStore.copyStorySource(context, uri) ?: throw MediaException.Unreadable
                    replaceSource(copy.first.toString(), copy.second, keepStickers = false)
                    error = null
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    error = context.getString(R.string.story_publish_preview_failed)
                } finally {
                    importing = false
                }
            }
        }
    }
    // The platform may deliver the result after recreating the Activity and its screen entry.
    val registry = LocalActivityResultRegistryOwner.current?.activityResultRegistry
    var picker by remember(registry, account.accountId) { mutableStateOf<ActivityResultLauncher<PickVisualMediaRequest>?>(null) }
    DisposableEffect(registry, account.accountId) {
        val registration = registry?.register("komet.story.media.${account.accountId}", ActivityResultContracts.PickVisualMedia()) { onPicked(it) }
        picker = registration
        onDispose { registration?.unregister() }
    }
    fun pick() {
        if (picker?.launchIfPossible(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) != true) {
            error = context.getString(R.string.no_app_for_action)
        }
    }
    val sheetOpen = source != null && form.publishSheetOpen
    val hasDraft = source != null
    if (busy || hasDraft) {
        BackHandler {
            if (!busy) {
                if (sheetOpen) draft.value = draft.value.copy(publishSheetOpen = false)
                else discardDialog = true
            }
        }
        DisposableEffect(navigator) {
            val release = navigator.holdSwipe()
            onDispose(release)
        }
    }
    fun publish(uri: Uri) {
        if (publishing || exporting || importing || !previewReady || !privacyReady || needsTrim || !canPickMovie || stickers.size > config.linkLimit) return
        publishing = true
        error = null
        val requestId = form.cid ?: (UUID.randomUUID().leastSignificantBits and Long.MAX_VALUE).also {
            draft.value = draft.value.copy(cid = it)
        }
        scope.launch {
            try {
                account.scope.ensureActive()
                if (awaitingConfirmation && account.stories.containsPublishedCid(requestId)) {
                    notify(context.getString(R.string.story_composer_published))
                    navigator.pop()
                    return@launch
                }
                if (!account.stories.canPublish()) throw StoryLimitReached()
                val links = stickers.map(stickerPainter::layer)
                val baked = if (stickers.isEmpty()) null else bakeStoryStickers(context, uri, video, stickers) ?: throw MediaException.Unreadable
                try {
                    val staged = PickedMediaStore.stage(context, baked?.let(Uri::fromFile) ?: uri, video) ?: throw MediaException.Unreadable
                    try {
                        val path = Uri.parse(staged.uri).path ?: throw MediaException.Unreadable
                        ensureActive()
                        draft.value = draft.value.copy(awaitingConfirmation = true)
                        account.stories.publish(requestId, StoryUpload(path, video), form.audience, hours, exclusions, links)
                    } finally {
                        if (staged.uri != uri.toString()) PickedMediaStore.release(listOf(staged))
                        else staged.thumbnailUri?.let { PickedMediaStore.discard(Uri.parse(it)) }
                    }
                } finally {
                    baked?.delete()
                }
                notify(context.getString(R.string.story_composer_published))
                navigator.pop()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (e is ApiException && e.error is ApiError.Server) draft.value = draft.value.copy(awaitingConfirmation = false)
                error = when (e) {
                    is StoryLimitReached -> context.getString(R.string.story_publish_limit)
                    is ApiException -> e.error.text(context)
                    is MediaException -> context.getString(if (video) R.string.story_composer_video_upload_failed else R.string.story_composer_photo_upload_failed)
                    else -> context.getString(R.string.story_publish_failed)
                }
                publishing = false
            }
        }
    }

    val hidden by LocalScreenHidden.current
    StorySystemBars(lightNavigation = false)
    val motionMillis = if (AppearanceConfig.motion) 460 else 0
    val warning = when {
        !canPickMovie -> stringResource(R.string.story_publish_pick_limit, config.pickLimitSeconds)
        needsTrim -> stringResource(R.string.story_publish_trim, config.trimLimitSeconds)
        else -> null
    }
    val mediaAllowed = canPickMovie && !needsTrim && stickers.size <= config.linkLimit
    val canContinue = !busy && previewReady && mediaAllowed
    val media = remember(source, video) { source?.let { StoryEditorMedia(it, video) } }
    AnimatedContent(
        targetState = media, contentKey = { it != null }, label = "Story camera and preview",
        modifier = Modifier.fillMaxSize().background(Color.Black),
        transitionSpec = {
            (fadeIn(tween(motionMillis, easing = NavEaseOutQuint)) togetherWith
                fadeOut(tween(motionMillis, easing = NavEaseOutQuint))).using(SizeTransform(clip = false))
        },
    ) { pageMedia ->
        if (pageMedia == null) {
            val travel = with(LocalDensity.current) { 24.dp.roundToPx() }
            val controlsMotion = Modifier.animateEnterExit(
                enter = slideInVertically(tween(motionMillis, easing = NavEaseOutQuint)) { travel },
                exit = slideOutVertically(tween(motionMillis, easing = NavEaseOutQuint)) { travel },
            )
            Box(Modifier.fillMaxSize()) {
                StoryCaptureScreen(
                    enabled = source == null && !busy && !hidden && !composingText && !navigator.closing,
                    maxVideoSeconds = config.trimLimitSeconds,
                    controlsMotion = controlsMotion,
                    onBack = navigator::pop, onGalleryItem = onPicked,
                    onCaptured = { captured, isVideo ->
                        replaceSource(captured.toString(), isVideo, keepStickers = false)
                        error = null
                    },
                    onSystemPicker = ::pick, onText = { composingText = true },
                )
                if (importing) CircularProgressIndicator(Modifier.align(Alignment.Center), color = Color.White)
                error?.let { message ->
                    LaunchedEffect(message) { notify(message); error = null }
                }
            }
        } else {
            val pageSource = pageMedia.source
            val uri = remember(pageSource) { Uri.parse(pageSource) }
            val toolsEnabled = pageSource == source && previewReady && canEditDraft
            StoryEditorPage(
                canGoBack = !busy, canContinue = canContinue, notice = error ?: warning,
                onBack = { discardDialog = true },
                onReplace = if (canEditDraft) ::pick else null,
                onNext = { draft.value = draft.value.copy(publishSheetOpen = true) },
                onDraw = if (toolsEnabled && !pageMedia.video) ({ editor = StoryEdit.Draw }) else null,
                onText = if (toolsEnabled && !pageMedia.video) ({ editor = StoryEdit.Text }) else null,
                onLink = if (toolsEnabled && (config.linkLimit > 0 || stickers.isNotEmpty())) ({
                    stickerForm = if (stickers.size < config.linkLimit) stickers.size else 0
                }) else null,
                onCrop = if (toolsEnabled && !pageMedia.video) ({ editor = StoryEdit.Crop }) else null,
                onAdjust = if (toolsEnabled && !pageMedia.video) ({ editor = StoryEdit.Adjust }) else null,
                onVideoEdit = if (toolsEnabled && pageMedia.video && canPickMovie) ({ editor = StoryEdit.Video }) else null,
            ) {
                Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
                    if (pageMedia.video) {
                        if (editor == null) key(uri) {
                            StoryDraftVideo(
                                uri = uri,
                                playing = pageSource == source && !hidden && !sheetOpen && !discardDialog &&
                                    stickerForm == null && !choosingContacts && !navigator.closing,
                                onReady = { duration ->
                                    if (draft.value.source == pageSource) {
                                        movieDuration = duration
                                        previewReady = true
                                    }
                                },
                                onError = {
                                    if (draft.value.source == pageSource) {
                                        previewReady = false
                                        error = context.getString(R.string.story_publish_preview_failed)
                                    }
                                },
                            )
                        }
                    } else {
                        AsyncImage(model = uri, contentDescription = null, contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize(),
                            onSuccess = { if (draft.value.source == pageSource) previewReady = true },
                            onError = {
                                if (draft.value.source == pageSource) {
                                    previewReady = false
                                    error = context.getString(R.string.story_publish_preview_failed)
                                }
                            },
                        )
                    }
                    if (stickers.isNotEmpty()) StoryStickerOverlay(stickers, stickerPainter, toolsEnabled,
                        onChange = { index, sticker -> updateStickers(stickers.toMutableList().also { it[index] = sticker }) },
                        onEdit = { stickerForm = it })
                    if (busy) CircularProgressIndicator(color = Color.White)
                }
            }
        }
    }

    if (sheetOpen) {
        StoryPublishSheet(
            audience = form.audience, hours = hours,
            exclusionLabel = when {
                !config.blacklistEnabled -> null
                privacyFailed -> stringResource(R.string.story_publish_retry_exclusions)
                needsExplicitExclusions && exclusions == null -> stringResource(R.string.story_publish_choose_exclusions)
                exclusions == null -> stringResource(R.string.story_publish_loading_exclusions)
                else -> stringResource(R.string.story_publish_excluded_count, exclusions.size)
            },
            exclusionsEnabled = privacyFailed || needsExplicitExclusions || privacyReady,
            busy = busy, loadingConfig = !configReady, awaitingConfirmation = awaitingConfirmation, publishEnabled = canContinue && privacyReady,
            error = error ?: warning,
            onAudience = { draft.value = draft.value.copy(audience = it) },
            onLifetime = { draft.value = draft.value.copy(hours = it) },
            onExclusions = { if (privacyFailed) privacyAttempt++ else choosingContacts = true },
            onPublish = { publish(Uri.parse(source)) },
            onDismiss = { if (!busy) draft.value = draft.value.copy(publishSheetOpen = false) },
        )
    }

    if (discardDialog) {
        AlertDialog(
            onDismissRequest = { discardDialog = false },
            title = { Text(stringResource(R.string.story_discard_title)) },
            confirmButton = {
                TextButton(onClick = {
                    discardDialog = false
                    discardDraftSource(draft.value.source)
                    draft.value = StoryDraftForm(account.accountId, audience = form.audience, hours = hours, exclusions = exclusions)
                    error = null
                }) { Text(stringResource(R.string.story_discard)) }
            },
            dismissButton = { TextButton(onClick = { discardDialog = false }) { Text(stringResource(android.R.string.cancel)) } },
        )
    }

    stickerForm?.let { index ->
        val initial = stickers.getOrNull(index)
        StoryStickerForm(initial, onSave = { sticker ->
            updateStickers(if (initial == null) stickers + sticker else stickers.toMutableList().also { it[index] = sticker })
            stickerForm = null
        }, onDelete = {
            updateStickers(stickers.filterIndexed { i, _ -> i != index })
            stickerForm = null
        }, onDismiss = { stickerForm = null })
    }

    if (composingText) {
        StoryTextEditor(onClose = { composingText = false }, onDone = { file ->
            replaceSource(Uri.fromFile(file).toString(), false, keepStickers = false)
            error = null
            composingText = false
        })
    }
    if (choosingContacts && config.blacklistEnabled) {
        StoryExclusionPicker(exclusions.orEmpty().toLongArray(), config.maxBlacklistSize, onCancel = { choosingContacts = false }) {
            draft.value = draft.value.copy(exclusions = it.toList())
            choosingContacts = false
        }
    }
    val uri = source?.let(Uri::parse) ?: return
    val accent = MaterialTheme.colorScheme.primary
    fun apply(file: File) {
        replaceSource(Uri.fromFile(file).toString())
        editor = null
    }
    when (editor) {
        StoryEdit.Crop -> PhotoCropDialog(uri, null, accent, onDone = { file, _ -> apply(file) }, onClose = { editor = null })
        StoryEdit.Draw -> PhotoMarkupDialog(uri, accent, onDone = ::apply, onClose = { editor = null })
        StoryEdit.Text -> PhotoMarkupDialog(uri, accent, onDone = ::apply, onClose = { editor = null }, initialTab = EditTab.Text)
        StoryEdit.Adjust -> PhotoAdjustDialog(uri, accent, onDone = ::apply, onClose = { editor = null })
        StoryEdit.Video -> {
            val item = remember(uri) { GalleryItem(0, uri, true, 0, 0, 0) }
            val edits = remember(item, context) { SheetVideoEdits(DeviceVideoTranscoding(context)) }
            var handedOver by remember { mutableStateOf(false) }
            DisposableEffect(edits) { onDispose { edits.close(if (handedOver) setOf(item.id) else emptySet()) } }
            if (!exporting) VideoPreviewDialog(item, edits.edit(item), { edits.update(item, it) }, null,
                stringResource(R.string.msg_actions_edit), null, 1, "", {}, null,
                onSend = {
                    if (!exporting) {
                        exporting = true
                        scope.launch {
                            try {
                                if (edits.exportAll(listOf(item)) {}) {
                                    replaceSource(edits.sent(item).uri.toString())
                                    handedOver = true
                                    editor = null
                                } else {
                                    error = context.getString(R.string.video_editor_export_failed)
                                    editor = null
                                }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                error = context.getString(R.string.video_editor_export_failed)
                                editor = null
                            } finally {
                                exporting = false
                            }
                        }
                    }
                }, onClose = { editor = null })
        }
        null -> Unit
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StoryEditorBar(
    title: String, onBack: () -> Unit, backEnabled: Boolean = true,
    actions: @Composable RowScope.() -> Unit = {},
) {
    TopAppBar(
        title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        navigationIcon = {
            IconButton(onClick = onBack, enabled = backEnabled) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.tab_bar_back))
            }
        },
        actions = actions,
        windowInsets = WindowInsets(0, 0, 0, 0),
    )
}

@Composable
private fun StoryTextEditor(onClose: () -> Unit, onDone: (File) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val notify = LocalShowNotification.current
    val initial = MaterialTheme.colorScheme.primaryContainer.toArgb()
    var background by rememberSaveable { mutableIntStateOf(initial) }
    var palette by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    Dialog(onDismissRequest = { if (!busy) onClose() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).safeDrawingPadding()) {
            FilterChip(
                selected = palette, onClick = { palette = !palette }, enabled = !busy,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                label = { Text(stringResource(R.string.story_publish_background)) },
                leadingIcon = { Icon(Icons.Outlined.Palette, null, Modifier.size(FilterChipDefaults.IconSize)) },
            )
            if (palette) ColorPickerPanel(color = Color(background), onChanged = { background = it.toArgb() })
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.scrim)) {
                MarkupWorkspace(
                    aspect = 9f / 16f, initialMarks = emptyList(), accent = MaterialTheme.colorScheme.primary,
                    initialTab = EditTab.Text, busy = busy, drawBackground = { drawRect(Color(background)) },
                    onClose = onClose,
                    onApply = { result ->
                        if (result.marks.isEmpty()) {
                            notify(context.getString(R.string.photo_editor_add_text))
                        } else if (!busy) {
                            busy = true
                            scope.launch {
                                try {
                                    val file = PhotoMarkupBaker.story(context, background, result.canvas.width) { canvas ->
                                        result.painter.paint(canvas, result.canvas, result.marks)
                                    }
                                    if (file != null) onDone(file) else notify(context.getString(R.string.photo_editor_apply_changes_failed))
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (_: Exception) {
                                    notify(context.getString(R.string.photo_editor_apply_changes_failed))
                                } finally {
                                    busy = false
                                }
                            }
                        }
                    },
                )
            }
        }
    }
}

@Composable
internal fun StoryExclusionPicker(initial: LongArray, limit: Int, onCancel: () -> Unit, onDone: (LongArray) -> Unit) {
    var selection by rememberSaveable { mutableStateOf(initial) }
    val selected = remember(selection) { selection.toSet() }
    Dialog(onDismissRequest = onCancel, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).systemBarsPadding()) {
            StoryEditorBar(title = stringResource(R.string.story_publish_excluded_count, selection.size), onBack = onCancel) {
                TextButton(onClick = { onDone(selection) }) { Text(stringResource(R.string.login_done)) }
            }
            ContactPickerPage(0.dp, onPick = { contact ->
                selection = if (contact.id in selected) (selected - contact.id).toLongArray()
                else (selected + contact.id).toLongArray()
            }, selected = selected, maxSelected = limit)
        }
    }
}

private enum class StoryEdit { Crop, Draw, Text, Adjust, Video }
