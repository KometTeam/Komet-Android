package pw.komet.app.frontend.calls.call

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.materialkolor.ktx.harmonizeWithPrimary
import pw.komet.app.R
import pw.komet.app.core.calls.GroupParticipant
import pw.komet.app.core.config.AppearanceConfig
import pw.komet.app.frontend.contacts.ContactAvatar
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols
import kotlin.math.sin

internal data class GroupIdentity(val name: String, val avatarName: String, val avatarUrl: String?)

internal enum class TileKind { Gallery, Alone, Speaker, Strip }

internal object GroupTileStyle {
    val label = Color(0xCC393A40)
    val speaking = Color(0xFF2BC644)
    val shape = RoundedCornerShape(20.dp)
    val statusSize = 12.dp
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun GroupCallTile(
    member: GroupParticipant,
    identity: GroupIdentity,
    kind: TileKind,
    video: GroupVideo,
    preview: GroupPreview,
    visible: Boolean,
    cameraOn: Boolean,
    muted: Boolean,
    speaking: Boolean,
    poorConnection: Boolean,
    pinned: Boolean,
    onClick: () -> Unit,
    onPin: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val highlight = remember(cs) { cs.harmonizeWithPrimary(GroupTileStyle.speaking) }
    val shape = GroupTileStyle.shape
    val outline = if (speaking) Modifier.border(4.dp, highlight, shape) else Modifier
    val pin = stringResource(if (pinned) R.string.group_call_unpin else R.string.group_call_pin)
    val action = stringResource(if (kind == TileKind.Strip) R.string.group_call_select else R.string.call_video_controls)
    Box(
        modifier
            .clip(shape)
            .background(cs.surfaceContainerHigh)
            .then(outline)
            .semantics {
                if (onPin != null) customActions = listOf(CustomAccessibilityAction(pin) { onPin(); true })
            }
            .combinedClickable(
                interactionSource = null,
                indication = null,
                onClickLabel = action,
                onDoubleClick = onPin,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        val screen = member.screenSharing && !member.self
        val author = if (screen) member.screenKey else member.cameraKey
        val live = when {
            !visible -> false
            member.self -> if (cameraOn) GroupPreviewTile(preview) else false
            author != null -> GroupVideoTile(video, author, screen)
            else -> false
        }
        if (!live) {
            Box(Modifier.fillMaxSize().background(cs.surfaceContainerHigh), contentAlignment = Alignment.Center) {
                ContactAvatar(
                    name = identity.avatarName,
                    avatarUrl = identity.avatarUrl,
                    size = when (kind) {
                        TileKind.Alone -> 216.dp
                        TileKind.Strip -> 40.dp
                        else -> 72.dp
                    },
                    modifier = Modifier.offset(y = (-2.5).dp),
                )
            }
        }
        Row(
            modifier = Modifier.align(Alignment.BottomStart)
                .padding(start = 8.dp, end = 8.dp, bottom = 6.dp)
                .then(if (live) Modifier.background(GroupTileStyle.label, shape) else Modifier)
                .padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val ink = if (live) Color.White else cs.onSurface
            Text(
                identity.name,
                modifier = Modifier.weight(1f, fill = false),
                color = ink,
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 13.sp, lineHeight = 16.sp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (pinned) TileGlyph(Symbols.push_pin, pin, ink)
            if (muted) TileGlyph(Symbols.mic_off, stringResource(R.string.call_peer_mic_off), ink)
            if (speaking) SpeakingBars(highlight)
            if (screen) TileGlyph(Symbols.devices, stringResource(R.string.group_call_sharing), ink)
            if (poorConnection) TileGlyph(Symbols.signal_cellular_alt_1_bar, stringResource(R.string.call_quality_poor), ink)
        }
    }
}

@Composable
private fun TileGlyph(symbol: Int, label: String, color: Color) {
    SymbolIcon(
        symbol,
        color = color,
        size = GroupTileStyle.statusSize,
        modifier = Modifier.semantics { contentDescription = label },
    )
}

@Composable
private fun SpeakingBars(color: Color) {
    val label = stringResource(R.string.group_call_speaking)
    val phase = if (AppearanceConfig.motion) {
        val transition = rememberInfiniteTransition(label = "speaking")
        transition.animateFloat(
            0f, 6.2831855f,
            infiniteRepeatable(tween(740, easing = LinearEasing)),
            label = "voice",
        )
    } else null
    Spacer(
        Modifier.size(GroupTileStyle.statusSize)
            .semantics { contentDescription = label }
            .drawBehind {
                val angle = phase?.value ?: 0f
                for (i in 0..2) {
                    val x = size.width * (i + 1) / 4f
                    val half = size.height * (0.25f + 0.145f * sin(angle + i * 2.1f))
                    drawLine(color, Offset(x, center.y - half), Offset(x, center.y + half), 2.dp.toPx(), StrokeCap.Round)
                }
            },
    )
}
