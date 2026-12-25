package pw.komet.app.frontend.stories

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.geometry.Rect
import pw.komet.app.R
import pw.komet.app.data.stories.StoriesState
import pw.komet.app.data.stories.Story
import pw.komet.app.data.stories.StoryOwner
import pw.komet.app.data.stories.StoryParser
import pw.komet.app.data.stories.StoryPreview
import pw.komet.app.frontend.LocalAccountSession
import pw.komet.app.frontend.chats.chat.ChatScreen
import pw.komet.app.frontend.chats.info.ChatInfoScreen
import pw.komet.app.frontend.widgets.ScreenNavigator
import pw.komet.app.frontend.widgets.LocalScreenNavigator
import pw.komet.app.frontend.widgets.LocalShowNotification

@Composable
internal fun rememberCreateStory(): ((() -> Rect?)?) -> Unit {
    val account = LocalAccountSession.current
    val navigator = LocalScreenNavigator.current
    val notify = LocalShowNotification.current
    val limit = stringResource(R.string.story_publish_limit)
    return remember(account, navigator, notify, limit) {
        { origin -> if (account.stories.canPublish()) navigator?.openStoryComposer(origin) else notify(limit) }
    }
}

/** The row's rings: the account's own first ("Your story"), then MAX's order of the feed. */
fun StoriesState.rowRings(ownId: Long): List<StoryPreview> {
    val now = System.currentTimeMillis()
    val own = ring(ownId, now) ?: StoryPreview(StoryOwner(ownId))
    val others = StoryParser.ordered(feed.values.filter { it.owner.ownerId != ownId && ring(it.owner.ownerId, now) != null })
    return listOf(own) + others
}

/** The ring an owner wears anywhere in the app, or null. */
@Composable
fun rememberStoryRing(ownerId: Long?): StoryPreview? {
    if (ownerId == null || ownerId <= 0) return null
    val account = LocalAccountSession.current
    val state by account.stories.state.collectAsStateWithLifecycle()
    return remember(state, ownerId) { state.ring(ownerId) }
}

/**
 * Opens the viewer on [start], going on through [rings]; the dialog and profile it leads to take
 * its place, as MAX's viewer closes into them.
 */
fun ScreenNavigator.openStories(accountId: Long, rings: List<StoryPreview>, start: StoryPreview) {
    if (start.isEmpty) return
    val now = System.currentTimeMillis()
    if (start.expiredAt(now)) return
    val list = rings.filter { !it.isEmpty && !it.expiredAt(now) }
    val owners = if (list.any { it.owner == start.owner }) list else listOf(start)
    showStories(accountId, owners, start, null)
}

fun ScreenNavigator.openStory(accountId: Long, story: Story) {
    if (story.expiredAt(System.currentTimeMillis())) return
    val ring = StoryPreview(story.owner, totalCount = 1)
    showStories(accountId, listOf(ring), ring, story)
}

internal fun ScreenNavigator.openArchivedStory(accountId: Long, story: Story) {
    if (!story.owner.isUser || story.owner.ownerId != accountId) return
    val ring = StoryPreview(story.owner, totalCount = 1)
    showStories(accountId, listOf(ring), ring, story, fromArchive = true)
}

private fun ScreenNavigator.showStories(accountId: Long, owners: List<StoryPreview>, start: StoryPreview, single: Story?, fromArchive: Boolean = false) {
    push("StoryViewer") {
        StoryViewerScreen(
            rings = owners,
            startOwnerId = start.owner.ownerId,
            singleStory = single,
            fromArchive = fromArchive,
            onClose = { popWhenReady("StoryViewer") },
            routes = StoryViewerRoutes(
                openChat = { owner -> replaceTop("Chat") { ChatScreen(chatId = owner xor accountId, onBack = { pop() }) } },
                openProfile = { owner -> replaceTop("ChatInfo") { ChatInfoScreen(chatId = owner xor accountId, onBack = { pop() }) } },
            ),
        )
    }
}
