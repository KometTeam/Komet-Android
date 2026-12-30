package pw.komet.app.frontend.calls.call

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateIntOffsetAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import pw.komet.app.core.calls.GroupParticipant
import pw.komet.app.core.config.AppearanceConfig
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols
import kotlin.math.abs

internal typealias GroupTileContent = @Composable (GroupParticipant, TileKind, Boolean, Modifier) -> Unit

private const val FadeMillis = 120
private const val MoveMillis = 150
private val GridGap = 4.dp
private val StripGap = 8.dp

private data class Cell(val member: GroupParticipant, val rect: GalleryRect, val kind: TileKind)

@Composable
internal fun GroupGalleryPage(
    members: List<GroupParticipant>,
    firstPage: Boolean,
    capacity: Int,
    landscape: Boolean,
    visible: Boolean,
    tile: GroupTileContent,
) {
    val motion = AppearanceConfig.motion
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val gap = with(LocalDensity.current) { GridGap.roundToPx() }
        val cells = remember(members, width, height, landscape, firstPage, capacity, gap) {
            val rects = galleryRects(width, height, members.size, landscape, firstPage, capacity, gap)
            val kind = if (firstPage && members.size == 1) TileKind.Alone else TileKind.Gallery
            members.mapIndexed { index, member -> Cell(member, rects[index], kind) }
        }
        var retained by remember { mutableStateOf(cells) }
        val leaving = remember(cells, retained, motion) {
            if (motion) retained.filter { old -> cells.none { it.member.tileKey == old.member.tileKey } } else emptyList()
        }
        LaunchedEffect(cells, motion) {
            if (leaving.isNotEmpty()) {
                retained = cells + leaving
                delay(FadeMillis.toLong())
            }
            retained = cells
        }
        for (cell in cells + leaving) key(cell.member.tileKey) {
            val rect = cell.rect
            val position by animateIntOffsetAsState(
                IntOffset(rect.x, rect.y),
                if (firstPage && motion) tween(MoveMillis) else snap(),
                label = "participant position",
            )
            val active = cell !in leaving
            val fade = remember { Animatable(if (motion) 0f else 1f) }
            LaunchedEffect(active, motion) {
                val opacity = if (active) 1f else 0f
                if (motion) fade.animateTo(opacity, tween(FadeMillis)) else fade.snapTo(opacity)
            }
            tile(
                cell.member, cell.kind, visible,
                Modifier.offset { position }
                    .layout { measurable, _ ->
                        val child = measurable.measure(Constraints.fixed(rect.width, rect.height))
                        layout(rect.width, rect.height) { child.place(0, 0) }
                    }
                    .graphicsLayer { alpha = fade.value },
            )
        }
    }
}

internal val GroupParticipant.tileKey: String
    get() = if (self) "self" else "${device.kind}:${device.signalingId}:${device.index}"

@Composable
internal fun GroupSpeakerPage(
    members: List<GroupParticipant>,
    large: GroupParticipant,
    landscape: Boolean,
    stripSize: Dp,
    visible: Boolean,
    tile: GroupTileContent,
) {
    val list = rememberLazyListState()
    val motion = AppearanceConfig.motion
    val strip: LazyListScope.() -> Unit = {
        items(members, key = { it.tileKey }, contentType = { "participant" }) { member ->
            val id = member.tileKey
            val placed by remember(list, id) {
                derivedStateOf { list.layoutInfo.visibleItemsInfo.any { it.key == id } }
            }
            val animation = if (motion) Modifier.animateItem(
                fadeInSpec = tween(FadeMillis),
                placementSpec = null,
                fadeOutSpec = tween(FadeMillis),
            ) else Modifier
            tile(member, TileKind.Strip, visible && placed, Modifier.size(stripSize).then(animation))
        }
    }
    if (landscape) {
        Row(Modifier.fillMaxSize()) {
            tile(large, TileKind.Speaker, visible, Modifier.weight(1f).fillMaxHeight().padding(GridGap))
            LazyColumn(
                state = list,
                modifier = Modifier.fillMaxHeight(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(StripGap),
                content = strip,
            )
        }
    } else {
        Column(Modifier.fillMaxSize()) {
            tile(large, TileKind.Speaker, visible, Modifier.weight(1f).fillMaxWidth().padding(GridGap))
            LazyRow(
                state = list,
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(StripGap),
                content = strip,
            )
        }
    }
}

@Composable
internal fun GroupPageIndicator(current: Int, count: Int) {
    if (count < 2) return
    val cs = MaterialTheme.colorScheme
    val positions = minOf(count, 7)
    val start = (current - 2).coerceIn(1, count - positions + 1)
    Box(Modifier.size(80.dp, 12.dp), contentAlignment = Alignment.Center) {
        repeat(positions) { index ->
            val page = if (index == 0) 0 else start + index - 1
            val offset = Modifier.offset(x = 12.dp * (index - (positions - 1) * 0.5f))
            val color = if (page == current) cs.primary else cs.onSurfaceVariant.copy(alpha = 0.6f)
            if (page == 0) {
                SymbolIcon(Symbols.volume_up, color, offset, size = 8.dp, fill = true)
            } else {
                val diameter = when (abs(page - current)) {
                    0 -> 6.dp
                    1 -> 4.dp
                    else -> 2.dp
                }
                Spacer(offset.size(diameter).background(color, CircleShape))
            }
        }
    }
}
