package pw.komet.app.frontend.stories

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import pw.komet.app.backend.Api
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import pw.komet.app.R
import pw.komet.app.data.stories.StoryOwner
import pw.komet.app.data.stories.StoryPreview
import pw.komet.app.frontend.LocalAccountSession
import pw.komet.app.frontend.contacts.ContactAvatar
import pw.komet.app.frontend.widgets.Symbols
import pw.komet.app.frontend.widgets.SymbolIcon
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import pw.komet.app.frontend.widgets.LayoutRef
import kotlin.math.PI
import kotlin.math.min

/**
 * MAX's story ring: one arc per story with 5 dp between them, round caps, the seen ones in
 * the theme's quiet colour and the rest in [unseenColor] — the app's accent (deviation, the owner's:
 * MAX draws them on its own violet-to-cyan sweep); a single story is a whole circle. The ring is
 * drawn [outset] beyond the bounds — 0 draws it on the edge, as MAX's row does around an avatar
 * inset 5 dp; a positive value rings an avatar of the size it already has.
 */
fun Modifier.storyRing(
    preview: StoryPreview?,
    seenColor: Color,
    unseenColor: Color,
    stroke: Dp = 2.5.dp,
    outset: Dp = 0.dp,
): Modifier = if (preview == null || preview.isEmpty) this else drawWithCache {
    val strokePx = stroke.toPx()
    val radius = min(size.width, size.height) / 2f + outset.toPx() - strokePx / 2f
    val center = Offset(size.width / 2f, size.height / 2f)
    val total = preview.totalCount
    val read = preview.readCount.coerceIn(0, total)
    val step = 360f / total
    val gap = (5.dp.toPx() / (2f * PI.toFloat() * radius)) * 360f
    val style = Stroke(strokePx, cap = StrokeCap.Round)
    val topLeft = Offset(center.x - radius, center.y - radius)
    val arcSize = Size(radius * 2f, radius * 2f)
    onDrawWithContent {
        drawContent()
        if (total <= 1 || step - gap <= 0f) {
            drawCircle(if (read > 0) seenColor else unseenColor, radius, center, style = style)
            return@onDrawWithContent
        }
        for (index in 0 until total) {
            val start = 270f + index * step + gap / 2f
            drawArc(if (index < read) seenColor else unseenColor, start, step - gap, false, topLeft, arcSize, style = style)
        }
    }
}

/** Who a ring belongs to, as the row and the viewer draw them. */
data class StoryOwnerLook(val name: String?, val avatarUrl: String?)

@Composable
fun rememberStoryOwnerLook(ownerId: Long): StoryOwnerLook {
    val account = LocalAccountSession.current
    if (ownerId == account.accountId) {
        val profile by account.profile.profile.collectAsStateWithLifecycle()
        return StoryOwnerLook(profile?.fullName, profile?.avatarUrl)
    }
    account.contacts.revision.collectAsStateWithLifecycle().value
    val ref = account.contacts.get(ownerId)
    return StoryOwnerLook(ref?.name, ref?.avatarUrl)
}

@Composable
fun rememberStoryOwnerLook(owner: StoryOwner): StoryOwnerLook {
    if (owner.isUser) return rememberStoryOwnerLook(owner.ownerId)
    val chats = LocalAccountSession.current.chats
    val id = owner.ownerId
    val look by produceState(chats.meta(id)?.let { StoryOwnerLook(it.title, it.avatarUrl) }, id) {
        chats.metaFlow(id).collect { meta ->
            if (meta != null) {
                value = StoryOwnerLook(meta.title, meta.avatarUrl)
            } else if (value == null) {
                Api.authorized.first { it }
                val info = try {
                    chats.chatInfo(id)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                if (info != null) value = StoryOwnerLook(info.title, info.baseIconUrl)
            }
        }
    }
    return look ?: StoryOwnerLook(null, null)
}

/** What a ring's long press offers in the chat list (as MAX's story menu). */
class StoryRowActions(
    val onCreate: (() -> Rect?) -> Unit,
    val onOpen: (StoryPreview) -> Unit,
    val onWrite: (Long) -> Unit,
    val onProfile: (Long) -> Unit,
    val onHide: (Long) -> Unit,
)

/**
 * MAX's stories row above the chats: 62 dp cells 12 dp apart, 88 dp high, each the
 * owner's picture inset 5 dp in its ring and the name under it, 6 dp off the bottom; the account's
 * own ring comes first as "Your story".
 */
@Composable
fun StoriesRow(
    rings: List<StoryPreview>,
    actions: StoryRowActions,
    expanded: Boolean,
    modifier: Modifier = Modifier,
    state: androidx.compose.foundation.lazy.LazyListState = androidx.compose.foundation.lazy.rememberLazyListState(),
    fold: () -> Float = { 0f },
) {
    val ownId = LocalAccountSession.current.accountId
    val height = storyRowHeight()
    LazyRow(
        state = state,
        userScrollEnabled = expanded,
        modifier = modifier.height(height).then(if (expanded) Modifier else Modifier.clearAndSetSemantics {}),
        contentPadding = PaddingValues(horizontal = StoriesRowPadding),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        items(rings, key = { it.owner.ownerId }) { ring ->
            val own = ring.owner.ownerId == ownId
            if (expanded) {
                StoryCell(ring, own, rememberStoryOwnerLook(ring.owner), actions)
            } else if (ring.isEmpty) {
                FadingStoryCell(ring, own, actions, fold)
            } else {
                // Preserve row offsets for the fold without leaving an invisible cell that can be tapped.
                Spacer(Modifier.size(storyCellWidth(own, ring), height))
            }
        }
    }
}

/**
 * A cell with nothing published does not fly to the bar, so it stays in the folding row and
 * shrinks and fades as the stack's other cells do (`StoriesFoldLayer`): hidden at once, it left
 * an empty band that the list closed a moment later, and popped back in only once the row was
 * whole again. It takes no touches while folding.
 */
@Composable
private fun FadingStoryCell(ring: StoryPreview, own: Boolean, actions: StoryRowActions, fold: () -> Float) {
    val half = with(LocalDensity.current) { StoryAvatarSize.toPx() / 2f }
    Box(
        Modifier
            .clearAndSetSemantics {}
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                }
            }
            .graphicsLayer {
                val p = fold().coerceIn(0f, 1f)
                val s = 1f - 0.3f * p
                transformOrigin = TransformOrigin(0.5f, half / size.height)
                scaleX = s
                scaleY = s
                alpha = (1f - p / FADE_SHARE).coerceIn(0f, 1f)
            },
    ) {
        StoryCell(ring, own, rememberStoryOwnerLook(ring.owner), actions)
    }
}

private const val FADE_SHARE = 0.3f

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun StoryCell(ring: StoryPreview, own: Boolean, look: StoryOwnerLook, actions: StoryRowActions) {
    val cs = MaterialTheme.colorScheme
    val createLabel = stringResource(R.string.story_create_action)
    val name = if (own && ring.isEmpty) stringResource(R.string.story_add_short) else if (own) stringResource(R.string.story_ring_your_story) else look.name ?: stringResource(R.string.call_unknown_name)
    val status = when {
        own || ring.isEmpty -> null
        ring.hasUnread -> stringResource(R.string.story_unseen)
        else -> stringResource(R.string.story_seen)
    }
    var menu by remember { mutableStateOf(false) }
    val avatar = remember { LayoutRef<LayoutCoordinates?>(null) }
    fun create() = actions.onCreate { avatar.value?.takeIf { it.isAttached }?.boundsInRoot() }
    val addAlongsideViewer = own && !ring.isEmpty
    // The plus needs its own 48 dp target. Leave the avatar centre and the caption to the viewer.
    Box(Modifier.width(storyCellWidth(own, ring))) {
        Column(
            modifier = Modifier
                .width(StoryAvatarSize)
                .height(storyRowHeight())
                .clip(MaterialTheme.shapes.medium)
                .semantics {
                    if (own && ring.isEmpty) contentDescription = createLabel
                    if (status != null) stateDescription = status
                }
                .combinedClickable(
                    role = Role.Button,
                    onClick = { if (own && ring.isEmpty) create() else actions.onOpen(ring) },
                    onLongClickLabel = if (own && !ring.isEmpty) createLabel else null,
                    onLongClick = when {
                        !ring.owner.isUser || (own && ring.isEmpty) -> null
                        own -> ::create
                        else -> ({ menu = true })
                    },
                ),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            StoryCellAvatar(ring, look, name, showAddBadge = own,
                modifier = if (own) Modifier.onGloballyPositioned { avatar.value = it } else Modifier)
            Box(Modifier.weight(1f))
            StoryCaption(name, ring, if (own && ring.isEmpty) Modifier.clearAndSetSemantics {} else Modifier)
        }
        if (addAlongsideViewer) {
            Box(
                Modifier.align(Alignment.TopEnd)
                    .padding(top = StoryAvatarSize - StoryActionSize)
                    .size(StoryActionSize)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        role = Role.Button,
                        onClick = ::create,
                    )
                    .semantics { contentDescription = createLabel },
            )
        }
        DropdownMenu(
            expanded = menu,
            onDismissRequest = { menu = false },
            containerColor = cs.surfaceContainerHigh,
            shape = MaterialTheme.shapes.medium,
        ) {
            StoryMenuItem(Symbols.chat, stringResource(R.string.story_write_message)) {
                menu = false
                actions.onWrite(ring.owner.ownerId)
            }
            StoryMenuItem(Symbols.person, stringResource(R.string.story_menu_profile)) {
                menu = false
                actions.onProfile(ring.owner.ownerId)
            }
            StoryMenuItem(Symbols.visibility_off, stringResource(R.string.story_menu_hide)) {
                menu = false
                actions.onHide(ring.owner.ownerId)
            }
        }
    }
}

internal val StoryAvatarSize = 62.dp
internal val StoryActionSize = 48.dp

private fun storyCellWidth(own: Boolean, ring: StoryPreview) = if (own && !ring.isEmpty) 82.dp else StoryAvatarSize

@Composable
private fun StoryMenuItem(icon: Int, label: String, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(label, style = MaterialTheme.typography.labelLarge) },
        leadingIcon = { SymbolIcon(icon, MaterialTheme.colorScheme.onSurfaceVariant, Modifier.clearAndSetSemantics {}) },
        onClick = onClick,
    )
}

@Composable
internal fun StoryCaption(name: String, ring: StoryPreview, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Text(
        text = name,
        style = MaterialTheme.typography.labelMedium,
        color = when {
            ring.isEmpty -> colors.primary
            ring.hasUnread -> colors.onSurface
            else -> colors.onSurfaceVariant
        },
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        textAlign = TextAlign.Center,
        modifier = modifier.padding(bottom = 6.dp),
    )
}

@Composable
internal fun StoryCellAvatar(ring: StoryPreview, look: StoryOwnerLook, name: String, showAddBadge: Boolean, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Box(modifier.size(StoryAvatarSize).clearAndSetSemantics {}) {
        Box(Modifier.matchParentSize().storyRing(ring, colors.outlineVariant, colors.primary), contentAlignment = Alignment.Center) {
            ContactAvatar(name = look.name ?: name, size = 52.dp, avatarUrl = look.avatarUrl)
        }
        if (showAddBadge) {
            Surface(
                modifier = Modifier.align(Alignment.BottomEnd).size(24.dp),
                shape = MaterialTheme.shapes.small,
                color = colors.primary,
                contentColor = colors.onPrimary,
                border = BorderStroke(2.dp, colors.surface),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    SymbolIcon(Symbols.add, colors.onPrimary, size = 16.dp, weight = 600)
                }
            }
        }
    }
}

@Composable
internal fun storyRowHeight(): Dp {
    val lineHeight = MaterialTheme.typography.labelMedium.lineHeight
    return StoryAvatarSize + 10.dp + with(LocalDensity.current) { lineHeight.toDp() }
}
val StoriesRowPadding: Dp = 14.dp

@Preview(name = "Own avatar with published stories", locale = "ru", showBackground = true)
@Composable
private fun OwnStoriesCellPreview() {
    MaterialTheme {
        StoryCell(
            ring = StoryPreview(StoryOwner(1), totalCount = 2),
            own = true,
            look = StoryOwnerLook("Алекс", null),
            actions = StoryRowActions({}, {}, {}, {}, {}),
        )
    }
}
