package pw.komet.app.frontend.stories

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.os.ConfigurationCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import pw.komet.app.R
import pw.komet.app.backend.ApiException
import pw.komet.app.backend.Api
import pw.komet.app.backend.ApiError
import pw.komet.app.backend.text
import pw.komet.app.data.stories.Story
import pw.komet.app.data.stories.StoryHistoryPage
import pw.komet.app.data.stories.isStoryHistoryUnsupported
import pw.komet.app.data.stories.StoryMedia
import pw.komet.app.data.stories.StoryOwner
import pw.komet.app.data.stories.storyHistory
import pw.komet.app.frontend.LocalAccountSession
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols
import pw.komet.app.frontend.widgets.LocalScreenHidden
import pw.komet.app.frontend.widgets.LocalScreenNavigator
import java.text.DateFormat
import java.util.Date
import java.util.Locale

@Composable
fun StoryArchiveScreen(onBack: () -> Unit) {
    val account = LocalAccountSession.current
    val repository = account.stories
    val revision by repository.archiveRevision.collectAsStateWithLifecycle()
    val authorized by Api.authorized.collectAsStateWithLifecycle()
    val navigator = LocalScreenNavigator.current
    val hidden = LocalScreenHidden.current
    val grid = rememberLazyGridState()
    var entries by remember(account) { mutableStateOf(emptyList<Story>()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<ApiError?>(null) }
    var activeOnly by remember(account) { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    LaunchedEffect(repository, revision, authorized) {
        if (!authorized) return@LaunchedEffect
        var marker: Long? = null
        val visited = mutableSetOf<Long>()
        do {
            snapshotFlow { !hidden.value }.first { it }
            loading = true
            error = null
            val page = try {
                try {
                    repository.storyHistory(marker).also { activeOnly = false }
                } catch (e: ApiException) {
                    if (marker != null || !e.isStoryHistoryUnsupported()) throw e
                    val active = repository.ownActiveStories()
                    activeOnly = true
                    StoryHistoryPage(active, null)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = (e as? ApiException)?.error ?: ApiError.MalformedResponse
                loading = false
                val attempt = retry
                snapshotFlow { retry }.first { it != attempt }
                continue
            }
            entries = if (marker == null) page.stories else (entries + page.stories).distinctBy { it.id }
            loading = false
            marker = page.nextMarker ?: break
            if (!visited.add(marker)) break
            snapshotFlow {
                !hidden.value && (entries.isEmpty() || grid.layoutInfo.visibleItemsInfo.any { it.index >= entries.size - 6 })
            }.first { it }
        } while (true)
    }

    val failure = error
    val detail = if (failure is ApiError.Server && failure.serverMessage.equals("not valid in this session state", ignoreCase = true)) {
        stringResource(R.string.story_archive_session_unavailable)
    } else failure?.text()
    val createStory = rememberCreateStory()
    StoryArchiveContent(
        entries = entries, loading = loading, failure = detail, activeOnly = activeOnly, grid = grid, onBack = onBack,
        waitingForConnection = !authorized,
        onOpen = { story ->
            if (activeOnly) navigator?.openStory(account.accountId, story)
            else navigator?.openArchivedStory(account.accountId, story)
        },
        onCreate = { createStory(null) }, onRetry = { retry++ },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StoryArchiveContent(
    entries: List<Story>, loading: Boolean, failure: String?, activeOnly: Boolean, grid: LazyGridState,
    onBack: () -> Unit, onOpen: (Story) -> Unit, onCreate: () -> Unit, onRetry: () -> Unit,
    waitingForConnection: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val isEmpty = entries.isEmpty()
    val locale = ConfigurationCompat.getLocales(LocalConfiguration.current)[0] ?: Locale.getDefault()
    val dateFormat = remember(locale) { DateFormat.getDateInstance(DateFormat.MEDIUM, locale) }
    val timeFormat = remember(locale) { DateFormat.getTimeInstance(DateFormat.SHORT, locale) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.story_archive), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    val back = stringResource(R.string.tab_bar_back)
                    IconButton(onClick = onBack) {
                        val arrow = if (LocalLayoutDirection.current == LayoutDirection.Rtl) Symbols.arrow_forward else Symbols.arrow_back
                        SymbolIcon(arrow, LocalContentColor.current, Modifier.clearAndSetSemantics { contentDescription = back })
                    }
                },
            )
        },
    ) { insets ->
        LazyVerticalGrid(
            columns = GridCells.Adaptive(116.dp),
            state = grid,
            modifier = Modifier.fillMaxSize().padding(insets).consumeWindowInsets(insets),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = if (isEmpty) Arrangement.spacedBy(16.dp, Alignment.CenterVertically) else Arrangement.spacedBy(8.dp),
        ) {
            if (activeOnly) {
                item(key = "active-only", span = { GridItemSpan(maxLineSpan) }) {
                    Surface(shape = MaterialTheme.shapes.medium, color = colors.secondaryContainer, contentColor = colors.onSecondaryContainer) {
                        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            SymbolIcon(Symbols.info, LocalContentColor.current, Modifier.clearAndSetSemantics {}, size = 20.dp)
                            Text(stringResource(R.string.story_archive_active_only), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
            items(entries, key = { it.id }) { story ->
                ArchiveTile(story, dateFormat, timeFormat) { onOpen(story) }
            }
            if (failure != null || loading || isEmpty || waitingForConnection) {
                item(key = "status", span = { GridItemSpan(maxLineSpan) }) {
                    Column(
                        Modifier.fillMaxWidth().padding(vertical = if (isEmpty) 24.dp else 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (waitingForConnection || failure == null && loading) {
                            CircularProgressIndicator(Modifier.size(32.dp), strokeWidth = 3.dp)
                            if (waitingForConnection) {
                                Text(stringResource(R.string.connection_connecting), style = MaterialTheme.typography.bodyMedium,
                                    color = colors.onSurfaceVariant)
                            }
                        } else {
                            if (isEmpty) {
                                Surface(
                                    shape = MaterialTheme.shapes.extraLarge,
                                    color = if (failure != null) colors.errorContainer else colors.primaryContainer,
                                ) {
                                    Box(Modifier.size(72.dp), contentAlignment = Alignment.Center) {
                                        SymbolIcon(if (failure != null) Symbols.error else Symbols.history, LocalContentColor.current,
                                            Modifier.clearAndSetSemantics {}, size = 32.dp)
                                    }
                                }
                            }
                            Text(
                                text = failure ?: stringResource(if (activeOnly) R.string.story_archive_no_active else R.string.story_archive_empty),
                                modifier = Modifier.widthIn(max = 400.dp).padding(horizontal = 12.dp).semantics { liveRegion = LiveRegionMode.Polite },
                                style = if (isEmpty) MaterialTheme.typography.titleLarge else MaterialTheme.typography.bodyMedium,
                                textAlign = TextAlign.Center,
                            )
                            if (failure != null) {
                                FilledTonalButton(onClick = onRetry) {
                                    SymbolIcon(Symbols.refresh, LocalContentColor.current, Modifier.clearAndSetSemantics {}, size = ButtonDefaults.IconSize)
                                    Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                                    Text(stringResource(R.string.attach_sheet_retry))
                                }
                            } else {
                                Button(onClick = onCreate) {
                                    SymbolIcon(Symbols.add, LocalContentColor.current, Modifier.clearAndSetSemantics {}, size = ButtonDefaults.IconSize)
                                    Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                                    Text(stringResource(R.string.story_create_action))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Preview(name = "Empty archive", locale = "ru", widthDp = 360, heightDp = 640, fontScale = 1.3f)
@Composable
private fun EmptyArchivePreview() {
    MaterialTheme {
        StoryArchiveContent(emptyList(), false, null, false, rememberLazyGridState(), {}, {}, {}, {})
    }
}

@Preview(name = "Connection error · dark", locale = "ru", widthDp = 320, heightDp = 480, fontScale = 2f)
@Composable
private fun ArchiveErrorPreview() {
    MaterialTheme(colorScheme = darkColorScheme()) {
        StoryArchiveContent(emptyList(), false, stringResource(R.string.story_archive_session_unavailable), false,
            rememberLazyGridState(), {}, {}, {}, {})
    }
}

@Preview(name = "Photo and video", locale = "ru", widthDp = 360, heightDp = 640)
@Composable
private fun ArchiveGridPreview() {
    val owner = StoryOwner(1)
    val time = 1796000400000L
    val photo = Story(1, owner, time = time, media = StoryMedia.Photo(null, 1080, 1920, null))
    val video = Story(2, owner, time = time - 60_000, media = StoryMedia.Video(null, null, 8000, 1080, 1920, null))
    MaterialTheme {
        StoryArchiveContent(listOf(photo, video), false, null, false, rememberLazyGridState(), {}, {}, {}, {})
    }
}

@Composable
private fun ArchiveTile(story: Story, dateFormat: DateFormat, timeFormat: DateFormat, onOpen: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val preview = when (val media = story.media) {
        is StoryMedia.Photo -> media.url ?: media.preview
        is StoryMedia.Video -> media.thumbnailUrl ?: media.preview
        is StoryMedia.Unsupported -> media.preview
    }
    val mediaType = when (story.media) {
        is StoryMedia.Photo -> R.string.downloads_photo
        is StoryMedia.Video -> R.string.downloads_video
        is StoryMedia.Unsupported -> R.string.story_quote_label
    }
    val date = remember(story.time, dateFormat) { dateFormat.format(Date(story.time)) }
    val time = remember(story.time, timeFormat) { timeFormat.format(Date(story.time)) }
    Card(
        onClick = onOpen,
        modifier = Modifier.fillMaxWidth().semantics { role = Role.Button },
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = colors.surfaceContainerHigh),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(0.8f), contentAlignment = Alignment.Center) {
            SymbolIcon(if (story.media is StoryMedia.Video) Symbols.movie else Symbols.image, colors.onSurfaceVariant,
                Modifier.clearAndSetSemantics {}, size = 32.dp)
            AsyncImage(model = preview, contentDescription = stringResource(mediaType), modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            if (story.media is StoryMedia.Video) {
                Surface(
                    modifier = Modifier.align(Alignment.TopEnd).padding(6.dp),
                    shape = MaterialTheme.shapes.small,
                    color = colors.secondaryContainer,
                ) {
                    SymbolIcon(Symbols.play_arrow, LocalContentColor.current, Modifier.padding(4.dp).clearAndSetSemantics {}, size = 18.dp)
                }
            }
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
            if (story.time > 0) {
                Text(date, style = MaterialTheme.typography.labelLarge)
                Text(time, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
            } else {
                Text(stringResource(mediaType), style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}
