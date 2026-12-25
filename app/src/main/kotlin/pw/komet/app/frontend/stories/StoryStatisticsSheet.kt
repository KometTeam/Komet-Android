package pw.komet.app.frontend.stories

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException
import pw.komet.app.R
import pw.komet.app.data.stories.Story
import pw.komet.app.data.stories.StoryCounts
import pw.komet.app.data.stories.StoryViewer
import pw.komet.app.data.stories.StoryViewerFilter
import pw.komet.app.data.stories.storyViewers
import pw.komet.app.frontend.LocalAccountSession
import pw.komet.app.frontend.chats.chat.stickers.StickerImage
import pw.komet.app.frontend.contacts.ContactAvatar

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StoryStatisticsSheet(
    story: Story,
    counts: StoryCounts?,
    initialFilter: StoryViewerFilter,
    onProfile: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    var filter by remember(story.id, initialFilter) { mutableStateOf(initialFilter) }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Text(
            text = stringResource(R.string.story_statistics_title),
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp).semantics { heading() },
            style = MaterialTheme.typography.titleLarge,
        )
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
            for ((index, option) in StoryViewerFilter.entries.withIndex()) {
                val views = option == StoryViewerFilter.Views
                val title = stringResource(if (views) R.string.story_stats_views else R.string.story_stats_reactions)
                val total = if (views) counts?.views ?: story.viewsCount else counts?.reactions ?: story.reactionsCount
                SegmentedButton(
                    selected = filter == option,
                    onClick = { filter = option },
                    shape = SegmentedButtonDefaults.itemShape(index, StoryViewerFilter.entries.size),
                ) {
                    Text(if (total == null) title else "$title · $total")
                }
            }
        }
        key(story.id, filter) { ViewerList(story, filter, onProfile) }
    }
}

@Composable
private fun ViewerList(story: Story, filter: StoryViewerFilter, onProfile: (Long) -> Unit) {
    val account = LocalAccountSession.current
    var viewers by remember { mutableStateOf(emptyList<StoryViewer>()) }
    var nextMarker by remember { mutableStateOf<Long?>(null) }
    var requested by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    val seenMarkers = remember { mutableSetOf<Long>() }
    LaunchedEffect(requested) {
        loading = true
        failed = false
        try {
            val page = account.stories.storyViewers(story, filter, nextMarker)
            viewers = (viewers + page.viewers).distinctBy { it.userId }
            nextMarker = page.nextMarker?.takeIf(seenMarkers::add)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        } finally {
            loading = false
        }
    }
    LaunchedEffect(viewers) {
        if (viewers.isEmpty()) return@LaunchedEffect
        account.contacts.resolve(viewers.mapTo(mutableSetOf()) { it.userId })
        val stickerIds = viewers.mapNotNull { it.reaction?.takeIf { r -> r.reactionType == 1 }?.id?.toLongOrNull() }.distinct()
        if (stickerIds.isNotEmpty()) account.stickers.ensureStickers(stickerIds)
    }
    val stickers by account.stickers.stickers.collectAsStateWithLifecycle()
    LazyColumn(Modifier.fillMaxWidth().heightIn(min = 150.dp, max = 448.dp)) {
        items(viewers, key = { it.userId }) { viewer ->
            val peer = rememberStoryOwnerLook(viewer.userId)
            val name = peer.name ?: stringResource(R.string.call_unknown_name)
            ListItem(
                modifier = Modifier.clickable(role = Role.Button, onClickLabel = stringResource(R.string.story_menu_profile)) {
                    onProfile(viewer.userId)
                },
                headlineContent = { Text(name, style = MaterialTheme.typography.bodyLarge) },
                leadingContent = { ContactAvatar(name, 40.dp, peer.avatarUrl, Modifier.clearAndSetSemantics {}) },
                trailingContent = viewer.reaction?.let { reaction ->
                    {
                        if (reaction.reactionType == 0) Text(reaction.id)
                        else if (reaction.reactionType == 1) reaction.id.toLongOrNull()?.let(stickers::get)?.let {
                            StickerImage(it.url, it.lottieUrl, Modifier.size(24.dp))
                        }
                    }
                },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            )
        }
        item {
            Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                when {
                    loading -> CircularProgressIndicator(Modifier.size(24.dp))
                    failed || nextMarker != null -> TextButton(onClick = {
                        if (!loading) {
                            loading = true
                            requested++
                        }
                    }) {
                        Text(stringResource(if (failed) R.string.attach_sheet_retry else R.string.shared_load_more))
                    }
                    viewers.isEmpty() -> Text(
                        stringResource(if (filter == StoryViewerFilter.Views) R.string.story_stats_no_views else R.string.story_stats_no_reactions),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
