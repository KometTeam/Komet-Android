package pw.komet.app.frontend.chats.chat.attach

import pw.komet.app.frontend.widgets.TraceScroll
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import pw.komet.app.R
import pw.komet.app.data.media.GalleryAccess
import pw.komet.app.data.media.GalleryImageLoader
import pw.komet.app.data.media.GalleryItem
import pw.komet.app.data.media.GalleryThumbnail
import pw.komet.app.frontend.widgets.LayoutRef
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.unclippedBounds
import pw.komet.app.frontend.widgets.Symbols
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource

private val Spacing = 2.dp
private val HorizontalPadding = 2.dp

/**
 * The gallery tab: a camera column beside the four newest, then everything else in threes.
 *
 * The split is the original's — the first four ride in a double-height header block next to
 * the camera tile, the rest scroll below in the same 3-column rhythm, so the two read as one
 * grid.
 */
@Composable
fun GalleryGrid(
    items: List<GalleryItem>,
    selected: List<Long>,
    access: GalleryAccess,
    hasMore: Boolean,
    bottomReserve: Dp,
    gridWidth: Dp,
    state: LazyGridState,
    onOpen: (GalleryItem, Rect) -> Unit,
    onToggle: (GalleryItem) -> Unit,
    onCamera: () -> Unit,
    onPickMore: () -> Unit,
) {
    TraceScroll("Attachments", state)
    val cell = (gridWidth - HorizontalPadding * 2 - Spacing * 2) / 3
    val headerHeight = cell * 2 + Spacing

    LazyVerticalGrid(
        columns = GridCells.Fixed(3),
        state = state,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = HorizontalPadding,
            end = HorizontalPadding,
            top = HorizontalPadding,
        ),
        horizontalArrangement = Arrangement.spacedBy(Spacing),
        verticalArrangement = Arrangement.spacedBy(Spacing),
    ) {
        if (access == GalleryAccess.Limited) {
            item(span = { GridItemSpan(maxLineSpan) }) { LimitedAccessBanner(onPickMore) }
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            Row(Modifier.height(headerHeight)) {
                CameraTile(Modifier.width(cell).fillMaxSize(), onCamera)
                Spacer(Modifier.width(Spacing))
                HeaderPhotos(items, selected, cell, onOpen, onToggle)
            }
        }
        items(count = (items.size - 4).coerceAtLeast(0), key = { items[it + 4].id }) { index ->
            val item = items[index + 4]
            GalleryTile(item, selected.indexOf(item.id), Modifier.size(cell), onOpen, onToggle)
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (hasMore) {
                    CircularProgressIndicator(
                        modifier = Modifier.padding(vertical = 14.dp).size(22.dp),
                        color = MaterialTheme.colorScheme.primary,
                        strokeWidth = 2.dp,
                    )
                }
                Spacer(Modifier.height(bottomReserve + 6.dp))
            }
        }
    }
}

/** Two by two beside the camera; a slot with no photo left in it stays empty, as it does in the original. */
@Composable
private fun HeaderPhotos(
    photos: List<GalleryItem>,
    selected: List<Long>,
    cell: Dp,
    onOpen: (GalleryItem, Rect) -> Unit,
    onToggle: (GalleryItem) -> Unit,
) {
    Column {
        repeat(2) { row ->
            if (row > 0) Spacer(Modifier.height(Spacing))
            Row(Modifier.height(cell)) {
                repeat(2) { column ->
                    if (column > 0) Spacer(Modifier.width(Spacing))
                    val item = photos.getOrNull(row * 2 + column)
                    if (item == null) {
                        Spacer(Modifier.size(cell))
                    } else {
                        GalleryTile(item, selected.indexOf(item.id), Modifier.size(cell), onOpen, onToggle)
                    }
                }
            }
        }
    }
}

@Composable
private fun GalleryTile(
    item: GalleryItem,
    selectedIndex: Int,
    modifier: Modifier,
    onOpen: (GalleryItem, Rect) -> Unit,
    onToggle: (GalleryItem) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val scale by animateFloatAsState(
        targetValue = if (selectedIndex >= 0) 0.86f else 1f,
        animationSpec = tween(150),
        label = "tile",
    )
    val scaled by remember { derivedStateOf { scale != 1f } }
    val imageScale = if (scaled) {
        Modifier.graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
    } else Modifier
    val coordinates = remember { LayoutRef<LayoutCoordinates?>(null) }
    Box(
        modifier
            .onGloballyPositioned { coordinates.value = it }
            .clickableNoRipple {
                val origin = coordinates.value?.takeIf { it.isAttached }?.unclippedBounds()
                onOpen(item, origin ?: Rect.Zero)
            },
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .then(imageScale)
                .background(cs.surfaceContainerHighest),
            contentAlignment = Alignment.Center,
        ) {
            if (item.isVideo) {
                SymbolIcon(Symbols.movie, color = cs.onSurfaceVariant, size = 28.dp)
            }
            AsyncImage(
                /** MediaProvider has no thumbnail for a camera shot in the app's own cache. */
                model = if (item.uri.scheme == "file") item.uri else GalleryThumbnail(item.id, item.uri, item.isVideo),
                imageLoader = GalleryImageLoader.get(LocalContext.current),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (item.isVideo) {
            /** Outside the scaled box: the photo shrinks on selection, its badge does not. */
            Row(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SymbolIcon(Symbols.play_arrow, color = Color.White, size = 16.dp, fill = true)
                if (item.durationMs > 0) {
                    Text(
                        text = formatDurationMmSs(item.durationMs),
                        color = Color.White,
                        fontSize = 11.sp,
                        lineHeight = 13.2.sp,
                        fontWeight = FontWeight.W600,
                        /** White on a bright corner is unreadable without it. */
                        style = TextStyle(
                            shadow = Shadow(Color.Black.copy(alpha = 0.54f), blurRadius = 3f),
                        ),
                    )
                }
            }
        }
        /** The check has a tap of its own, as in the original: the tile opens, the ring picks. */
        Box(
            Modifier.align(Alignment.TopEnd).clickableNoRipple { onToggle(item) }.padding(6.dp),
        ) {
            SelectionCheck(ordinal = if (selectedIndex >= 0) selectedIndex + 1 else null)
        }
    }
}

@Composable
private fun SelectionCheck(ordinal: Int?) {
    val cs = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .size(24.dp)
            .background(
                color = if (ordinal != null) cs.primary else Color.Black.copy(alpha = 0.25f),
                shape = CircleShape,
            )
            .border(2.dp, Color.White, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (ordinal != null) {
            Text(
                text = "$ordinal",
                color = cs.onPrimary,
                fontSize = 12.sp,
                lineHeight = 12.sp,
                fontWeight = FontWeight.W700,
            )
        }
    }
}

@Composable
private fun LimitedAccessBanner(onPickMore: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(cs.surfaceContainerHighest)
            .clickableNoRipple(onPickMore)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SymbolIcon(Symbols.info, color = cs.onSurfaceVariant, size = 18.dp)
        Spacer(Modifier.width(10.dp))
        Text(
            text = stringResource(R.string.attach_sheet_limited_access_info),
            color = cs.onSurfaceVariant,
            fontSize = 13.sp,
            lineHeight = 15.6.sp,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = stringResource(R.string.login_edit),
            color = cs.primary,
            fontSize = 13.sp,
            lineHeight = 15.6.sp,
            fontWeight = FontWeight.W600,
        )
    }
}

internal fun formatDurationMmSs(ms: Long): String {
    val totalSeconds = (ms / 1000).toInt()
    return "%d:%02d".format(totalSeconds / 60, totalSeconds % 60)
}

/** The tiles own their gesture; a ripple under a photo is not what the original draws. */
internal fun Modifier.clickableNoRipple(onClick: () -> Unit): Modifier =
    composed {
        clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
            onClick = onClick,
        )
    }
