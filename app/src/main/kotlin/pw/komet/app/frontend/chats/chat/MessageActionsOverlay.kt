package pw.komet.app.frontend.chats.chat

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.HorizontalDivider
import pw.komet.app.data.complaints.ComplaintReason
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import pw.komet.app.R
import pw.komet.app.frontend.widgets.AnimojiMotion
import pw.komet.app.frontend.widgets.AnimojiGlyph
import pw.komet.app.frontend.contacts.ContactAvatar
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols
import kotlin.math.roundToInt

class MessageAction(
    val icon: Int,
    val label: String,
    val destructive: Boolean = false,
    /** Opens the report reasons in the menu's place instead of closing it. */
    val opensReport: Boolean = false,
    val onSelect: () -> Unit,
)

private val EaseOutCubic = CubicBezierEasing(0.215f, 0.61f, 0.355f, 1f)

/** The message moving to make room starts gently, or a short move reads as a jump. */
private const val SlideMillis = 320

/**
 * The bubble grows from under the finger. Growing it around its own centre pushes the
 * visible part of a tall message down by half the added height, which reads as the
 * message sliding away when its top is off-screen.
 */
private fun BubbleBounds.pivotX(tapPoint: Offset): Float =
    if (row.width <= 0f) 0.5f else ((tapPoint.x - row.left) / row.width).coerceIn(0f, 1f)

private fun BubbleBounds.pivotY(tapPoint: Offset): Float =
    if (row.height <= 0f) 0.5f else ((tapPoint.y - row.top) / row.height).coerceIn(0f, 1f)

private val MenuWidth = 220.dp
private val ItemHeight = 42.dp
private val MenuPadding = 6.dp
private val EdgeInset = 8.dp
private val ReactionRowHeight = 46.dp
private val ReactionGap = 8.dp
private val ReadersPanelHeight = 280.dp
private val PickerHeight = 300.dp
private val PickerWidth = 320.dp
private val ReactionCell = 44.dp
private val ReactionPadding = 4.dp

/**
 * The message stays where it is above a dimmed chat while a menu opens next to it,
 * anchored to the bubble's own side. The bubble is re-composed rather than snapshotted,
 * so it keeps rendering live.
 */
@Composable
fun MessageActionsOverlay(
    bounds: BubbleBounds,
    viewport: Rect,
    tapPoint: Offset,
    actions: List<MessageAction>,
    quickReactions: List<String>,
    allReactions: List<String>,
    yourReaction: String?,
    onReact: (String) -> Unit,
    loadReaders: (suspend () -> List<MessageReader>)?,
    onReaderTap: (Long) -> Unit,
    onDismiss: () -> Unit,
    loadReportReasons: suspend () -> List<ComplaintReason> = { emptyList() },
    onReport: suspend (Int) -> Boolean = { false },
    bubble: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val progress = remember { Animatable(0f) }
    var closing by remember { mutableStateOf(false) }
    var showingReaders by remember { mutableStateOf(false) }
    var pickingEmoji by remember { mutableStateOf(false) }
    val expand = remember { Animatable(0f) }

    LaunchedEffect(pickingEmoji) {
        expand.animateTo(if (pickingEmoji) 1f else 0f, tween(260, easing = EaseOutCubic))
    }
    var readers by remember { mutableStateOf<List<MessageReader>?>(null) }

    LaunchedEffect(showingReaders) {
        if (showingReaders && readers == null) readers = loadReaders?.invoke().orEmpty()
    }
    var showingReport by remember { mutableStateOf(false) }
    var reasons by remember { mutableStateOf<List<ComplaintReason>?>(null) }
    var reporting by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(showingReport) {
        if (showingReport && reasons == null) reasons = loadReportReasons()
    }
    LaunchedEffect(reporting) {
        val reason = reporting ?: return@LaunchedEffect
        if (onReport(reason)) closing = true else reporting = null
    }

    val slide = remember { Animatable(0f) }
    LaunchedEffect(Unit) { progress.animateTo(1f, tween(220, easing = EaseOutCubic)) }
    LaunchedEffect(Unit) { slide.animateTo(1f, tween(SlideMillis, easing = FastOutSlowInEasing)) }
    LaunchedEffect(closing) {
        if (closing) {
            val back = launch { slide.animateTo(0f, tween(140, easing = EaseOutCubic)) }
            progress.animateTo(0f, tween(140, easing = EaseOutCubic))
            back.join()
            onDismiss()
        }
    }

    fun dismiss() {
        closing = true
    }

    BackHandler {
        when {
            pickingEmoji -> pickingEmoji = false
            showingReaders -> showingReaders = false
            showingReport -> showingReport = false
            else -> dismiss()
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val t = progress.value
        val eased = EaseOutCubic.transform(t)
        val expansion = expand.value
        val reactions = if (showingReaders || showingReport) emptyList() else quickReactions
        val edgePx = with(density) { EdgeInset.toPx() }
        val safeBottom = WindowInsets.safeDrawing.getBottom(density).toFloat()
        val screenWidth = constraints.maxWidth.toFloat()
        val roomWidth = (screenWidth - 2 * edgePx).coerceAtLeast(0f)
        val pillWidth = with(density) {
            val quick = minOf(roomWidth, (ReactionCell * (reactions.size + 1) + ReactionPadding * 2).toPx())
            val picker = maxOf(quick, minOf(roomWidth, PickerWidth.toPx()))
            quick + (picker - quick) * expansion
        }
        val pillHeight = if (reactions.isEmpty()) 0f else with(density) {
            (ReactionRowHeight + (PickerHeight - ReactionRowHeight) * expansion).toPx()
        }
        val rows = actions.size + if (loadReaders != null) 1 else 0
        val menuTarget = with(density) {
            if (showingReaders || showingReport) ReadersPanelHeight.toPx() else (ItemHeight * rows + MenuPadding * 2).toPx()
        }
        val menuHeight by animateFloatAsState(menuTarget, tween(220, easing = EaseOutCubic), label = "menuHeight")
        val area = Rect(
            left = edgePx,
            top = viewport.top + edgePx,
            right = screenWidth - edgePx,
            bottom = minOf(viewport.bottom, constraints.maxHeight.toFloat() - safeBottom) - edgePx,
        )
        val placement = MessageMenuPlacement.of(
            bubble = bounds.bubble.takeIf { it.width > 0f && it.height > 0f } ?: bounds.row,
            area = area,
            tapPoint = tapPoint,
            pillWidth = pillWidth,
            pillHeight = pillHeight,
            menuWidth = with(density) { MenuWidth.toPx() },
            menuHeight = menuHeight * (1f - expansion),
            gap = with(density) { ReactionGap.toPx() },
        )
        val moved = slide.value
        val lag = placement.shift * (moved - 1f)
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.22f * t)),
        )

        // Clipped to the chat area exactly as the list clips it, so the message keeps its
        // place without painting over the header or the composer.
        Box(
            Modifier
                .offset {
                    IntOffset(viewport.left.roundToInt(), viewport.top.roundToInt())
                }
                .size(
                    width = with(density) { viewport.width.toDp() },
                    height = with(density) { viewport.height.toDp() },
                )
                .clipToBounds(),
        ) {
            Box(
                Modifier
                    .offset { IntOffset(0, (bounds.row.top - viewport.top + placement.shift * moved).roundToInt()) }
                    .wrapContentSize(align = Alignment.TopStart, unbounded = true)
                    .width(with(density) { bounds.row.width.toDp() })
                    .graphicsLayer {
                        val scale = 1f + 0.02f * t
                        scaleX = scale
                        scaleY = scale
                        transformOrigin = TransformOrigin(
                            pivotFractionX = bounds.pivotX(tapPoint),
                            pivotFractionY = bounds.pivotY(tapPoint),
                        )
                    },
            ) {
                bubble()
            }
        }

        // Above the bubble: it re-renders with its own gesture handler, which would
        // otherwise swallow the tap that should close the overlay.
        Box(
            Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = ::dismiss,
                ),
        )

        ActionsMenu(
            placement = placement,
            lag = lag,
            pillWidth = pillWidth,
            pillHeight = pillHeight,
            actions = actions,
            quickReactions = reactions,
            allReactions = allReactions,
            expansion = expansion,
            onExpandReactions = { pickingEmoji = true },
            yourReaction = yourReaction,
            progress = eased,
            showReaders = loadReaders != null,
            readers = if (showingReaders) readers ?: emptyList() else null,
            readersLoading = showingReaders && readers == null,
            onShowReaders = { showingReaders = true },
            report = if (showingReport) ReportPanelState(reasons, reporting != null) else null,
            onReason = { if (reporting == null) reporting = it },
            onReaderTap = { id ->
                onReaderTap(id)
                dismiss()
            },
            onSelect = { action ->
                if (action.opensReport) {
                    showingReport = true
                } else {
                    action.onSelect()
                    dismiss()
                }
            },
            onReact = { emoji ->
                onReact(emoji)
                dismiss()
            },
        )
    }
}

@Composable
private fun ActionsMenu(
    placement: MessageMenuPlacement,
    lag: Float,
    pillWidth: Float,
    pillHeight: Float,
    actions: List<MessageAction>,
    quickReactions: List<String>,
    allReactions: List<String>,
    yourReaction: String?,
    expansion: Float,
    onExpandReactions: () -> Unit,
    progress: Float,
    showReaders: Boolean,
    readers: List<MessageReader>?,
    readersLoading: Boolean,
    onShowReaders: () -> Unit,
    report: ReportPanelState?,
    onReason: (Int) -> Unit,
    onReaderTap: (Long) -> Unit,
    onSelect: (MessageAction) -> Unit,
    onReact: (String) -> Unit,
) {
    val density = LocalDensity.current
    val cs = MaterialTheme.colorScheme
    val follow = if (placement.stacked) 0f else lag
    val scale = 0.88f + 0.12f * progress

    if (quickReactions.isNotEmpty()) {
        Box(
            Modifier
                .offset { IntOffset(placement.pillLeft.roundToInt(), (placement.pillTop + follow).roundToInt()) }
                .size(with(density) { pillWidth.toDp() }, with(density) { pillHeight.toDp() })
                .graphicsLayer {
                    alpha = progress
                    scaleX = scale
                    scaleY = scale
                    transformOrigin = TransformOrigin(
                        pivotFractionX = if (placement.stacked) 0f else 0.5f,
                        pivotFractionY = if (placement.stacked) 0f else 1f,
                    )
                },
        ) {
            ReactionSurface(
                emojis = quickReactions,
                allReactions = allReactions,
                yourReaction = yourReaction,
                expansion = expansion,
                onReact = onReact,
                onExpand = onExpandReactions,
            )
        }
    }
    if (expansion > 0.99f) return
    Surface(
        modifier = Modifier
            .offset { IntOffset(placement.menuLeft.roundToInt(), (placement.menuTop + follow).roundToInt()) }
            .width(MenuWidth)
            .graphicsLayer {
                alpha = progress * (1f - expansion)
                scaleX = scale
                scaleY = scale
                transformOrigin = TransformOrigin(pivotFractionX = 0.5f, pivotFractionY = 0f)
            },
        shape = RoundedCornerShape(16.dp),
        color = cs.surfaceContainerHigh,
        shadowElevation = 8.dp,
    ) {
        if (report != null) {
            ReportPanel(report, onReason)
        } else if (readers != null || readersLoading) {
            ReadersPanel(readers.orEmpty(), readersLoading, onReaderTap)
        } else {
            Column(Modifier.padding(vertical = MenuPadding)) {
                actions.forEach { action ->
                    ActionRow(action) { onSelect(action) }
                }
                if (showReaders) {
                    ActionRow(
                        MessageAction(
                            Symbols.visibility,
                            stringResource(R.string.msg_actions_read_by),
                        ) {},
                        onShowReaders,
                    )
                }
            }
        }
    }
}

/** The quick pill morphs into the full picker: height and corner radius interpolate. */
@Composable
private fun ReactionSurface(
    emojis: List<String>,
    allReactions: List<String>,
    yourReaction: String?,
    expansion: Float,
    onReact: (String) -> Unit,
    onExpand: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val radius = ReactionRowHeight.value / 2f + (20f - ReactionRowHeight.value / 2f) * expansion
    Surface(
        modifier = Modifier.fillMaxSize(),
        shape = RoundedCornerShape(radius.dp),
        color = cs.surfaceContainerHigh,
        shadowElevation = 8.dp,
    ) {
        Box(Modifier.fillMaxSize()) {
            if (expansion < 0.999f) {
                Box(Modifier.fillMaxSize().graphicsLayer { alpha = 1f - expansion }) {
                    QuickReactionRow(emojis, yourReaction, onReact, onExpand)
                }
            }
            if (expansion > 0.001f) {
                Box(Modifier.fillMaxSize().graphicsLayer { alpha = expansion }) {
                    ReactionPicker(available = allReactions, onPick = onReact)
                }
            }
        }
    }
}

@Composable
private fun QuickReactionRow(
    emojis: List<String>,
    yourReaction: String?,
    onReact: (String) -> Unit,
    onExpand: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Box {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(ReactionRowHeight)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Equal shares, so any number of emoji fits the menu width instead of
            // running past its right edge.
            emojis.forEach { emoji ->
                val picked = emoji == yourReaction
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 2.dp)
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(50))
                        .background(if (picked) cs.primaryContainer else Color.Transparent)
                        .clickable { onReact(emoji) },
                    contentAlignment = Alignment.Center,
                ) {
                    AnimojiGlyph(emoji, size = 28.dp, motion = AnimojiMotion.Loop)
                }
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 2.dp)
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(50))
                    .background(cs.surfaceContainerHighest)
                    .clickable(onClick = onExpand),
                contentAlignment = Alignment.Center,
            ) {
                SymbolIcon(
                    codepoint = Symbols.expand_more,
                    color = cs.onSurfaceVariant,
                    size = 20.dp,
                )
            }
        }
    }
}

@Composable
private fun ReadersPanel(
    readers: List<MessageReader>,
    loading: Boolean,
    onReaderTap: (Long) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Column(Modifier.height(ReadersPanelHeight)) {
        Text(
            text = stringResource(R.string.msg_actions_read_by),
            modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 6.dp),
            color = cs.onSurfaceVariant,
            fontSize = 12.sp,
            lineHeight = 15.sp,
            fontWeight = FontWeight.W600,
        )
        when {
            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
            }
            readers.isEmpty() -> Text(
                text = stringResource(R.string.msg_actions_read_by_empty),
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                color = cs.onSurfaceVariant,
                fontSize = 13.sp,
                lineHeight = 17.sp,
            )
            else -> LazyColumn(Modifier.fillMaxSize()) {
                items(readers, key = { it.id }) { reader ->
                    ReaderRow(reader) { onReaderTap(reader.id) }
                }
            }
        }
    }
}

private class ReportPanelState(val reasons: List<ComplaintReason>?, val sending: Boolean)

/** The original's `_buildReportMenu`: the reasons in the menu's place, a tap on one sends it. */
@Composable
private fun ReportPanel(state: ReportPanelState, onReason: (Int) -> Unit) {
    val cs = MaterialTheme.colorScheme
    Column(Modifier.height(ReadersPanelHeight)) {
        Text(
            text = stringResource(R.string.msg_actions_report),
            modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 6.dp),
            color = cs.onSurfaceVariant,
            fontSize = 12.sp,
            lineHeight = 15.sp,
            fontWeight = FontWeight.W600,
        )
        val reasons = state.reasons
        when {
            reasons == null || state.sending -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
            }
            reasons.isEmpty() -> Text(
                text = stringResource(R.string.msg_actions_load_reasons_failed),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 18.dp),
                color = cs.onSurfaceVariant,
                fontSize = 13.sp,
                lineHeight = 17.sp,
            )
            else -> LazyColumn(Modifier.fillMaxSize()) {
                itemsIndexed(reasons, key = { _, reason -> reason.id }) { index, reason ->
                    if (index > 0) HorizontalDivider(thickness = 1.dp, color = cs.outlineVariant.copy(alpha = 0.25f))
                    Text(
                        text = reason.title,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onReason(reason.id) }
                            .padding(horizontal = 16.dp, vertical = 13.dp),
                        color = cs.onSurface,
                        fontSize = 14.sp,
                        lineHeight = 17.sp,
                    )
                }
            }
        }
    }
}

@Composable
private fun ReaderRow(reader: MessageReader, onTap: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val name = reader.name ?: stringResource(R.string.msg_actions_read_by_unknown_user)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onTap)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ContactAvatar(name = name, size = 30.dp, avatarUrl = reader.avatarUrl)
        Spacer(Modifier.width(10.dp))
        Text(
            text = name,
            modifier = Modifier.weight(1f),
            color = cs.onSurface,
            fontSize = 14.sp,
            lineHeight = 17.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        reader.reaction?.let {
            Spacer(Modifier.width(8.dp))
            Text(text = it, fontSize = 17.sp, lineHeight = 20.sp)
        }
    }
}

@Composable
private fun ActionRow(action: MessageAction, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val tint = if (action.destructive) cs.error else cs.onSurface
    Box(
        Modifier
            .fillMaxWidth()
            .height(ItemHeight)
            .padding(horizontal = MenuPadding, vertical = 3.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(18.dp))
                .clickable(onClick = onClick)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SymbolIcon(action.icon, color = tint, size = 20.dp)
            Spacer(Modifier.width(12.dp))
            Text(
                text = action.label,
                color = tint,
                fontSize = 14.sp,
                lineHeight = 17.sp,
                fontWeight = FontWeight.W500,
            )
        }
    }
}
