package pw.komet.app.frontend.chats.chat.stickers

import pw.komet.app.frontend.widgets.PauseAnimationsWhile
import pw.komet.app.frontend.widgets.GRID_FPS
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import pw.komet.app.R
import pw.komet.app.data.animoji.Animoji
import pw.komet.app.frontend.LocalAccountSession
import pw.komet.app.frontend.widgets.AnimojiGlyph
import pw.komet.app.frontend.widgets.AnimojiMotion
import pw.komet.app.frontend.widgets.EmptyState
import pw.komet.app.frontend.widgets.LoadingState
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols

private data class EmojiSection(val title: String, val icon: Int, val items: List<Animoji>)

/**
 * The panel's emoji mode, the original's `EmojiPanel`: the server's animated emoji — the ones
 * used lately first, then all of them — under a strip of two tabs, in 44 dp columns (6…10),
 * each playing its looping animation. Only an animoji with an animation is offered, since it
 * is the animation that is sent.
 */
@Composable
fun EmojiPanel(onEmoji: (Animoji) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val repository = LocalAccountSession.current.animoji
    var loading by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        repository.ensureLoaded()
        loading = false
    }
    val all by repository.animojis.collectAsStateWithLifecycle()
    val recentIds by repository.recentIds.collectAsStateWithLifecycle()
    val recentTitle = stringResource(R.string.emoji_panel_recent)
    val animatedTitle = stringResource(R.string.emoji_panel_animated)
    val sections = remember(all, recentIds) {
        val animated = all.filter { it.lottieUrl != null || it.playUrl != null }
        val byId = animated.associateBy(Animoji::id)
        buildList {
            val recent = recentIds.mapNotNull(byId::get)
            if (recent.isNotEmpty()) add(EmojiSection(recentTitle, Symbols.schedule, recent))
            if (animated.isNotEmpty()) add(EmojiSection(animatedTitle, Symbols.animation, animated))
        }
    }
    if (sections.isEmpty()) {
        if (loading) {
            LoadingState(Modifier.fillMaxSize())
        } else {
            EmptyState(stringResource(R.string.emoji_panel_empty), Modifier.fillMaxSize())
        }
        return
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val columns = (maxWidth.value / CELL_TARGET_DP).toInt().coerceIn(6, 10)
        val cell = maxWidth / columns
        val grid = rememberLazyGridState()
        PauseAnimationsWhile { grid.isScrollInProgress }
        val scope = rememberCoroutineScope()
        val headerIndex = remember(sections) {
            var index = 0
            sections.map { section -> index.also { index += 1 + section.items.size } }
        }
        val selected by remember(headerIndex) {
            derivedStateOf { headerIndex.indexOfLast { it <= grid.firstVisibleItemIndex }.coerceAtLeast(0) }
        }
        Column(Modifier.fillMaxSize()) {
            LazyRow(
                modifier = Modifier.fillMaxWidth().height(TAB_BAR_HEIGHT),
                contentPadding = PaddingValues(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                itemsIndexed(sections) { index, section ->
                    val active = index == selected
                    Box(
                        Modifier
                            .padding(horizontal = 2.dp, vertical = 3.dp)
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (active) cs.surfaceContainerHighest else cs.surface.copy(alpha = 0f))
                            .clickable { scope.launch { grid.animateScrollToItem(headerIndex[index]) } },
                        contentAlignment = Alignment.Center,
                    ) {
                        SymbolIcon(section.icon, color = if (active) cs.primary else cs.onSurfaceVariant, size = 22.dp)
                    }
                }
            }
            HorizontalDivider(thickness = 1.dp, color = cs.outlineVariant.copy(alpha = 0.3f))
            LazyVerticalGrid(columns = GridCells.Fixed(columns), state = grid, modifier = Modifier.fillMaxSize()) {
                sections.forEachIndexed { sectionIndex, section ->
                    item(key = "header:$sectionIndex", span = { GridItemSpan(maxLineSpan) }) {
                        Text(
                            section.title,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(HEADER_HEIGHT)
                                .padding(horizontal = 14.dp)
                                .wrapContentHeight(Alignment.CenterVertically),
                            color = cs.onSurfaceVariant,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.W600,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    section.items.forEachIndexed { index, animoji ->
                        item(key = "$sectionIndex:$index") {
                            Box(
                                Modifier
                                    .aspectRatio(1f)
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                    ) { onEmoji(animoji) }
                                    .padding(5.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                AnimojiGlyph(animoji.emoji, size = cell - 10.dp, motion = AnimojiMotion.Loop, maxFps = GRID_FPS, artwork = animoji)
                            }
                        }
                    }
                }
            }
        }
    }
}

private val TAB_BAR_HEIGHT = 46.dp
private val HEADER_HEIGHT = 30.dp
private const val CELL_TARGET_DP = 44f
