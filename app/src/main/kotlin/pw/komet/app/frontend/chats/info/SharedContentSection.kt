package pw.komet.app.frontend.chats.info

import pw.komet.app.frontend.chats.chat.rememberMediaImage
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import java.util.Calendar
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import pw.komet.app.R
import pw.komet.app.data.downloads.FileDownloadRequest
import pw.komet.app.frontend.downloads.rememberFileOpener
import pw.komet.app.ui.format.formatBytes
import pw.komet.app.frontend.LocalAccountSession
import pw.komet.app.frontend.widgets.LocalShowNotification
import pw.komet.app.frontend.widgets.ScreenTransitionProgress
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.LayoutRef
import pw.komet.app.frontend.widgets.unclippedBounds
import pw.komet.app.frontend.widgets.openExternalUrl
import pw.komet.app.frontend.widgets.Symbols

internal data class SharedTabState(
    val loaded: Boolean = false,
    val loading: Boolean = false,
    val items: List<SharedContentItem> = emptyList(),
    val total: Int = 0,
    val hasMore: Boolean = false,
    /** Where the next page starts when the source keeps its own place. */
    val next: String? = null,
)

/**
 * The shared-media pages of a profile: what each tab has loaded, walked back from the chat's
 * newest message with CHAT_MEDIA (51), 60 at a time, as each tab is first shown and then as its
 * end scrolls into view.
 */
@Stable
internal class SharedContentState(
    private val chatId: Long,
    knownAnchor: String?,
    private val service: SharedContentService,
) {
    private val states = mutableStateMapOf<SharedContentKind, SharedTabState>()
    private val loadLock = Mutex()
    private var resolvedAnchor by mutableStateOf(knownAnchor)
    var anchorResolved by mutableStateOf(false)
        private set

    fun tab(kind: SharedContentKind): SharedTabState = states[kind] ?: SharedTabState()

    suspend fun resolve(knownAnchor: String?) {
        resolvedAnchor = service.resolveAnchor(chatId, knownAnchor)
        anchorResolved = true
    }

    /**
     * One load at a time: a page left and composed again restarts its load while the cancelled
     * one is still winding down, and a check of `loading` would let the new one bail out just
     * before the old one gives the tab back as never loaded — a spinner for good.
     */
    suspend fun load(kind: SharedContentKind, initial: Boolean) = loadLock.withLock {
        if (initial && states[kind]?.loaded == true) return@withLock
        val anchor = if (initial) resolvedAnchor else states[kind]?.let { it.next ?: it.items.lastOrNull()?.messageId }
        if (anchor.isNullOrEmpty()) {
            states[kind] = SharedTabState(loaded = true)
            return@withLock
        }
        val before = states[kind] ?: SharedTabState()
        states[kind] = before.copy(loading = true)
        val page = try {
            service.fetch(chatId, anchor, kind, initial)
        } catch (cancelled: CancellationException) {
            if (states[kind]?.loading == true) states[kind] = before
            throw cancelled
        }
        val merged = (before.items + page.items)
            .distinctBy(SharedContentItem::key)
            .sortedByDescending(SharedContentItem::time)
        val total = maxOf(before.total, page.total, merged.size)
        states[kind] = SharedTabState(
            loaded = true,
            loading = false,
            items = merged,
            total = total,
            hasMore = !page.end && (page.next != null || page.items.isNotEmpty()) && merged.size < total,
            next = page.next,
        )
    }
}

@Composable
internal fun rememberSharedContentState(
    chatId: Long,
    knownAnchor: String?,
    transition: ScreenTransitionProgress,
    selected: SharedContentKind?,
): SharedContentState {
    val account = LocalAccountSession.current
    val service = remember(account) { SharedContentService(account) }
    val state = remember(chatId, knownAnchor) { SharedContentState(chatId, knownAnchor, service) }
    LaunchedEffect(state, transition) {
        snapshotFlow { transition.value }.first { it >= 0.999f }
        state.resolve(knownAnchor)
    }
    LaunchedEffect(state, selected, state.anchorResolved) {
        if (selected != null && state.anchorResolved && !state.tab(selected).loaded) {
            state.load(selected, initial = true)
        }
    }
    return state
}

/** What a tap on each kind of row does; built where a context and a scope exist. */
@Stable
internal class SharedContentActions(
    val openMedia: (SharedContentItem, Rect?) -> Unit,
    val openFile: (SharedContentItem) -> Unit,
    val openVoice: (SharedContentItem) -> Unit,
    val openLink: (SharedContentItem) -> Unit,
)

@Composable
internal fun rememberSharedContentActions(
    chatId: Long,
    onOpenMedia: (SharedContentItem, Rect?) -> Unit,
): SharedContentActions {
    val context = LocalContext.current
    val account = LocalAccountSession.current
    val showNotification = LocalShowNotification.current
    val scope = rememberCoroutineScope()
    val service = remember(account) { SharedContentService(account) }
    val fileOpenFailed = stringResource(R.string.downloads_open_failed)
    val voiceOpenFailed = stringResource(R.string.shared_voice_open_failed)
    val linkOpenFailed = stringResource(R.string.shared_link_open_failed)
    val currentOpenMedia by rememberUpdatedState(onOpenMedia)
    val openDownloaded = rememberFileOpener()
    val sourceName = { account.chats.chats.value.firstOrNull { it.id == chatId }?.title.orEmpty() }
    return remember(chatId, service) {
        SharedContentActions(
            openMedia = { item, rect -> currentOpenMedia(item, rect) },
            openFile = { item ->
                if (item.fileId == 0L) {
                    scope.launch { if (!openExternalUrl(context, service.fileUrl(chatId, item))) showNotification(fileOpenFailed) }
                } else {
                    openDownloaded(
                        FileDownloadRequest(
                            accountId = account.accountId,
                            fileId = item.fileId,
                            name = item.title.orEmpty(),
                            size = item.size,
                            chatId = chatId,
                            messageId = item.messageId,
                            messageTime = item.time,
                            sourceName = sourceName(),
                            resolveUrl = { service.fileUrl(chatId, item) },
                        ),
                    )
                }
            },
            openVoice = { item -> if (!openExternalUrl(context, item.url)) showNotification(voiceOpenFailed) },
            openLink = { item -> if (!openExternalUrl(context, item.url)) showNotification(linkOpenFailed) },
        )
    }
}

/**
 * One tab's rows as items of the profile's own list, so a thousand pictures are laid out only
 * as they scroll in: month captions, rows of three pictures edge to edge, file, voice and link
 * rows, and a footer that asks for the next page once it is reached.
 */
internal fun LazyListScope.sharedContentItems(
    state: SharedContentState,
    kind: SharedContentKind,
    months: Array<String>,
    actions: SharedContentActions,
    side: Dp,
) {
    val tab = state.tab(kind)
    when {
        !state.anchorResolved || !tab.loaded -> {
            item(key = "shared:$kind:loading") {
                LoadingSharedContent()
            }
            return
        }
        tab.items.isEmpty() -> {
            item(key = "shared:$kind:empty") {
                EmptySharedContent(kind)
            }
            return
        }
    }
    monthGroups(tab.items, months).forEach { (month, items) ->
        val headerKey = "shared:$kind:month:$month"
        item(key = headerKey) {
            Text(
                text = month,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp,
                fontWeight = FontWeight.W600,
                letterSpacing = 0.6.sp,
                modifier = Modifier.padding(start = 4.dp, top = 12.dp, bottom = 8.dp),
            )
        }
        if (kind == SharedContentKind.MEDIA) {
            items.chunked(3).forEach { row ->
                val rowKey = "shared:$kind:row:${row.first().key}"
                item(key = rowKey) {
                    Row(
                        modifier = Modifier.bleed(side).padding(bottom = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        row.forEach { item -> SharedMediaCell(item, actions.openMedia, Modifier.weight(1f)) }
                        repeat(3 - row.size) { Spacer(Modifier.weight(1f).aspectRatio(1f)) }
                    }
                }
            }
        } else {
            items.forEach { entry ->
                val rowKey = "shared:$kind:item:${entry.key}"
                item(key = rowKey) {
                    Box {
                        when (kind) {
                            SharedContentKind.FILES -> SharedFileRow(entry) { actions.openFile(entry) }
                            SharedContentKind.VOICE -> SharedVoiceRow(entry) { actions.openVoice(entry) }
                            else -> SharedLinkRow(entry) { actions.openLink(entry) }
                        }
                    }
                }
            }
        }
    }
    if (tab.hasMore) {
        val footerKey = "shared:$kind:more"
        item(key = footerKey) {
            LaunchedEffect(tab.items.size) { state.load(kind, initial = false) }
            Box(Modifier.fillMaxWidth().height(56.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    color = MaterialTheme.colorScheme.primary,
                    strokeWidth = 2.dp,
                )
            }
        }
    }
}

@Composable
private fun LoadingSharedContent() {
    val cs = MaterialTheme.colorScheme
    Box(
        Modifier.fillMaxWidth().height(112.dp),
        contentAlignment = Alignment.Center,
    ) {
        CircularProgressIndicator(modifier = Modifier.size(26.dp), color = cs.primary, strokeWidth = 2.5.dp)
    }
}

@Composable
private fun EmptySharedContent(kind: SharedContentKind) {
    val cs = MaterialTheme.colorScheme
    val icon = when (kind) {
        SharedContentKind.MEDIA -> Symbols.image
        SharedContentKind.FILES -> Symbols.attachment
        SharedContentKind.VOICE -> Symbols.mic
        SharedContentKind.LINKS -> Symbols.link
    }
    val label = stringResource(
        when (kind) {
            SharedContentKind.MEDIA -> R.string.shared_empty_media
            SharedContentKind.FILES -> R.string.shared_empty_files
            SharedContentKind.VOICE -> R.string.shared_empty_voice
            SharedContentKind.LINKS -> R.string.shared_empty_links
        },
    )
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 34.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        SymbolIcon(icon, color = cs.onSurfaceVariant.copy(alpha = 0.38f), size = 44.dp)
        Spacer(Modifier.height(10.dp))
        Text(label, color = cs.onSurfaceVariant, fontSize = 14.sp)
    }
}

@Composable
private fun SharedMediaCell(
    item: SharedContentItem,
    onOpenMedia: (SharedContentItem, Rect?) -> Unit,
    modifier: Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val media = item.media ?: return
    val coordinates = remember(item.key) { LayoutRef<LayoutCoordinates?>(null) }
    val address = media.thumbnailUrl ?: media.url
    val model: Any? = if (address != null) rememberMediaImage(address, media) else media.previewBytes
    Box(
        modifier = modifier
            .aspectRatio(1f)
            .background(cs.surfaceContainerHighest)
            .onGloballyPositioned { coordinates.value = it }
            .clickable { onOpenMedia(item, coordinates.value?.takeIf { it.isAttached }?.unclippedBounds()) },
        contentAlignment = Alignment.Center,
    ) {
        if (model != null) {
            AsyncImage(
                model = model,
                contentDescription = null,
                modifier = Modifier.matchParentSize(),
                contentScale = ContentScale.Crop,
            )
        }
        if (media.kind.name == "VIDEO") {
            Box(
                Modifier.size(38.dp).background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.48f), RoundedCornerShape(50)),
                contentAlignment = Alignment.Center,
            ) {
                SymbolIcon(Symbols.play_arrow, color = androidx.compose.ui.graphics.Color.White, size = 25.dp, fill = true)
            }
        }
    }
}

@Composable
private fun SharedFileRow(item: SharedContentItem, onClick: () -> Unit) {
    SharedRow(
        icon = Symbols.attachment,
        title = item.title ?: stringResource(R.string.scheduled_attach_file),
        subtitle = sharedFileSize(item.size),
        previewUrl = item.previewUrl,
        onClick = onClick,
    )
}

@Composable
private fun SharedVoiceRow(item: SharedContentItem, onClick: () -> Unit) {
    SharedRow(
        icon = Symbols.play_arrow,
        title = stringResource(R.string.upload_notification_voice),
        subtitle = formatDuration(item.durationMs),
        previewUrl = null,
        onClick = onClick,
    )
}

@Composable
private fun SharedLinkRow(item: SharedContentItem, onClick: () -> Unit) {
    SharedRow(
        icon = Symbols.link,
        title = item.title ?: item.host ?: item.url ?: stringResource(R.string.contact_profile_info_link),
        subtitle = item.host ?: item.description ?: item.url.orEmpty(),
        previewUrl = item.previewUrl,
        onClick = onClick,
    )
}

@Composable
private fun SharedRow(
    icon: Int,
    title: String,
    subtitle: String,
    previewUrl: String?,
    onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 6.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(cs.surfaceContainerHigh)
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(46.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(cs.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            if (!previewUrl.isNullOrEmpty()) {
                AsyncImage(
                    model = previewUrl,
                    contentDescription = null,
                    modifier = Modifier.matchParentSize(),
                    contentScale = ContentScale.Crop,
                )
            } else {
                SymbolIcon(icon, color = cs.onPrimaryContainer, size = 24.dp)
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                color = cs.onSurface,
                fontSize = 14.sp,
                fontWeight = FontWeight.W600,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle.isNotEmpty()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    color = cs.onSurfaceVariant,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** The original's `_monthHeader`: the month alone this year, with its year before that, in capitals. */
private fun monthGroups(
    items: List<SharedContentItem>,
    months: Array<String>,
): List<Pair<String, List<SharedContentItem>>> {
    val date = Calendar.getInstance()
    val currentYear = date.get(Calendar.YEAR)
    return items.groupBy { item ->
        val millis = if (item.time in 1..999_999_999_999L) item.time * 1000L else item.time
        date.timeInMillis = millis
        val name = months[date.get(Calendar.MONTH)]
        val year = date.get(Calendar.YEAR)
        (if (year == currentYear) name else "$name $year").uppercase()
    }.toList()
}

private fun formatDuration(value: Long): String {
    val seconds = (value / 1000L).coerceAtLeast(0L)
    return "%d:%02d".format(seconds / 60L, seconds % 60L)
}

/** A row whose size the server left out reads as a plain file, not as "0 B". */
@Composable
private fun sharedFileSize(value: Long): String =
    if (value <= 0L) stringResource(R.string.scheduled_attach_file) else formatBytes(value)


