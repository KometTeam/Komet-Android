package pw.komet.app.frontend.chats.chat

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import pw.komet.app.R
import pw.komet.app.backend.Api
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols

internal class CommentCounts(
    private val scope: CoroutineScope,
    private val fetch: suspend (List<Long>) -> Map<Long, Int>,
) {
    private val counts = mutableStateMapOf<Long, Int>()
    private val requested = HashSet<Long>()
    private val pending = LinkedHashSet<Long>()
    private var flush: Job? = null

    fun labelCount(postId: Long): Int? = counts[postId]?.takeIf { it > 0 }

    fun want(postId: Long, refresh: Boolean = false) {
        if (postId <= 0L || (!requested.add(postId) && !refresh)) return
        pending += postId
        if (flush?.isActive != true) flush = scope.launch {
            while (pending.isNotEmpty()) {
                delay(BATCH_DELAY)
                val batch = pending.take(BATCH_SIZE)
                pending.removeAll(batch.toSet())
                val result = try {
                    fetch(batch)
                } catch (e: CancellationException) {
                    currentCoroutineContext().ensureActive()
                    null
                } catch (_: Exception) {
                    null
                }
                if (result == null) {
                    requested.removeAll(batch.filterNot { it in pending }.toSet())
                } else {
                    for (id in batch) counts[id] = result[id] ?: 0
                }
            }
        }
    }

    private companion object {
        const val BATCH_SIZE = 50
        const val BATCH_DELAY = 300L
    }
}

@Composable
internal fun BubbleBody(
    modifier: Modifier,
    counts: CommentCounts?,
    message: ChatMessage,
    outgoing: Boolean,
    onCommentsTap: (ChatMessage) -> Unit,
    onLongPress: (Offset) -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val postId = if (counts == null) null else message.id.toLongOrNull()?.takeIf { it > 0 }
    if (counts == null || postId == null) {
        Column(modifier, content = content)
        return
    }
    Layout(
        modifier = modifier,
        contents = listOf(
            { Column(content = content) },
            { CommentsFooter(counts, postId, outgoing, { onCommentsTap(message) }, onLongPress) },
        ),
    ) { (top, bottom), constraints ->
        val footer = bottom.single()
        val minWidth = footer.maxIntrinsicWidth(constraints.maxHeight).coerceIn(constraints.minWidth, constraints.maxWidth)
        val body = top.single().measure(constraints.copy(minWidth = minWidth))
        val bar = footer.measure(constraints.copy(minWidth = body.width, maxWidth = body.width))
        layout(body.width, body.height + bar.height) {
            body.place(0, 0)
            bar.place(0, body.height)
        }
    }
}

@Composable
private fun CommentsFooter(
    counts: CommentCounts,
    postId: Long,
    outgoing: Boolean,
    onOpen: () -> Unit,
    onLongPress: (Offset) -> Unit,
) {
    val authorized by Api.authorized.collectAsStateWithLifecycle()
    LaunchedEffect(counts, postId, authorized) { if (authorized) counts.want(postId) }
    val cs = MaterialTheme.colorScheme
    val accent = if (outgoing) cs.onPrimaryContainer else cs.primary
    val count = counts.labelCount(postId)
    val label = if (count == null) stringResource(R.string.comments_write)
    else pluralStringResource(R.plurals.comments_count, count, count)
    Row(
        Modifier
            .drawBehind { drawRect(cs.onSurfaceVariant.copy(alpha = 0.18f), size = Size(size.width, 0.5.dp.toPx())) }
            .semantics(mergeDescendants = true) {
                role = Role.Button
                onClick { onOpen(); true }
            }
            .tapWithBounds(onLongPress) { onOpen() }
            .heightIn(min = 48.dp)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SymbolIcon(Symbols.mode_comment, color = accent, size = 19.dp)
        Spacer(Modifier.width(10.dp))
        Text(label, Modifier.weight(1f), color = accent, fontSize = 14.sp, fontWeight = FontWeight.W500)
        SymbolIcon(Symbols.chevron_right, color = cs.onSurfaceVariant.copy(alpha = 0.7f), size = 20.dp)
    }
}
