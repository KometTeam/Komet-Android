package pw.komet.app.frontend.chats.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import pw.komet.app.data.chats.ChatMember
import pw.komet.app.data.chats.ChatMembersRepository
import pw.komet.app.frontend.contacts.ContactAvatar
import pw.komet.app.ui.format.MentionQuery
import pw.komet.app.ui.format.Mentions

/**
 * The `@` suggestions over the composer. Members are paged in as they are needed: the panel
 * keeps asking for more while too few of them match what is being typed, and stops at
 * [AUTO_FETCH_LIMIT] so a huge group cannot be pulled down by one keystroke.
 */
@Stable
class MentionPanelState(
    private val scope: CoroutineScope,
    private val chatId: Long,
    private val members: ChatMembersRepository,
    private val selfId: Long,
) {
    var candidates by mutableStateOf<List<ChatMember>>(emptyList())
        private set
    var loadingMore by mutableStateOf(false)
        private set
    var visible by mutableStateOf(false)
        private set

    var query: MentionQuery? = null
        private set

    private val loaded = mutableListOf<ChatMember>()
    private val seen = mutableSetOf<Long>()
    private var marker: String? = null
    private var reachedEnd = false
    private var fetching = false

    val hasMore: Boolean get() = !reachedEnd

    fun update(enabled: Boolean, value: TextFieldValue) {
        val found = if (enabled && value.selection.collapsed) {
            Mentions.queryAt(value.text, value.selection.start)
        } else {
            null
        }
        query = found
        if (found == null) {
            visible = false
            return
        }
        if (loaded.isEmpty() && !reachedEnd) fetchPage()
        val matches = matching(found.text)
        if (matches != candidates) candidates = matches
        if (matches.size < DESIRED_MATCHES && loaded.size < AUTO_FETCH_LIMIT) fetchPage()
        visible = matches.isNotEmpty() || (loaded.isEmpty() && !reachedEnd)
    }

    fun hide() {
        visible = false
        query = null
    }

    fun loadMore() = fetchPage()

    /** Saved contacts first, as the original orders them. */
    private fun matching(raw: String): List<ChatMember> {
        val typed = raw.lowercase().trim()
        val found = loaded.filter { it.id != selfId && Mentions.matches(it.name, typed) }
        return found.filter { it.isContact } + found.filterNot { it.isContact }
    }

    private fun fetchPage() {
        if (fetching || reachedEnd) return
        fetching = true
        loadingMore = true
        scope.launch {
            try {
                val page = members.page(chatId, marker)
                if (page == null) {
                    reachedEnd = true
                    return@launch
                }
                val added = page.members.count { member ->
                    seen.add(member.id).also { fresh -> if (fresh) loaded += member }
                }
                if (added == 0 || page.members.isEmpty() || page.marker == marker) reachedEnd = true
                marker = page.marker
                if (added > 0) {
                    query?.let { active ->
                        val matches = matching(active.text)
                        if (matches != candidates) candidates = matches
                        if (matches.isNotEmpty()) visible = true
                    }
                }
            } finally {
                fetching = false
                loadingMore = false
            }
        }
    }

    private companion object {
        const val DESIRED_MATCHES = 30
        const val AUTO_FETCH_LIMIT = 300
    }
}

@Composable
internal fun MentionPanel(state: MentionPanelState, onSelect: (ChatMember) -> Unit) {
    val cs = MaterialTheme.colorScheme
    AnimatedVisibility(
        visible = state.visible,
        enter = fadeIn(),
        exit = fadeOut(),
    ) {
        val listState = rememberLazyListState()
        LaunchedEffect(listState, state) {
            snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
                .collect { last ->
                    val total = listState.layoutInfo.totalItemsCount
                    if (total > 0 && last >= total - PREFETCH_ROWS) state.loadMore()
                }
        }
        Box(
            Modifier
                .padding(start = 12.dp, end = 12.dp, bottom = 8.dp)
                .fillMaxWidth()
                .heightIn(max = 220.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(cs.surfaceContainerHighest)
                .border(
                    1.dp,
                    cs.outlineVariant.copy(alpha = 0.3f),
                    RoundedCornerShape(20.dp),
                ),
        ) {
            val candidates = state.candidates
            if (candidates.isEmpty()) {
                Box(
                    Modifier.fillMaxWidth().padding(vertical = 18.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(
                        color = cs.onSurfaceVariant,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(20.dp),
                    )
                }
                return@Box
            }
            LazyColumn(state = listState, contentPadding = PaddingValues(vertical = 6.dp)) {
                itemsIndexed(candidates, key = { _, member -> member.id }) { index, member ->
                    if (index > 0) {
                        HorizontalDivider(
                            Modifier.padding(horizontal = 14.dp),
                            thickness = 1.dp,
                            color = cs.outlineVariant.copy(alpha = 0.18f),
                        )
                    }

                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(member) }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ContactAvatar(name = member.name, size = 32.dp, avatarUrl = member.avatarUrl)
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = member.name,
                            color = cs.onSurface,
                            fontSize = 15.sp,
                            lineHeight = 18.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (state.loadingMore && state.hasMore) {
                    item {
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 10.dp),
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            CircularProgressIndicator(
                                color = cs.onSurfaceVariant,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

private const val PREFETCH_ROWS = 4
