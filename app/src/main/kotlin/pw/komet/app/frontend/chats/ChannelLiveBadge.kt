package pw.komet.app.frontend.chats

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Badge
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pw.komet.app.R
import pw.komet.app.frontend.LocalAccountSession
import pw.komet.app.frontend.widgets.LocalScreenHidden

private val BadgeStroke = 1.5.dp
private val BadgeOverhang = 3.dp
private val BadgeTextSize = TextAutoSize.StepBased(minFontSize = 3.sp, maxFontSize = 9.66.sp, stepSize = 0.25.sp)

@Composable
internal fun ChannelLiveBadge(chatId: Long, border: Color, modifier: Modifier = Modifier) {
    if (LocalScreenHidden.current.value) return
    val streams = LocalAccountSession.current.liveStreams
    key(streams, chatId) {
        val live by remember { streams.isLive(chatId) }.collectAsStateWithLifecycle(initialValue = false)
        if (live) LiveBadge(border, modifier)
    }
}

@Composable
private fun LiveBadge(border: Color, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Box(modifier.offset(y = BadgeOverhang + BadgeStroke), contentAlignment = Alignment.BottomCenter) {
        Box(Modifier.background(border, CircleShape).padding(BadgeStroke)) {
            Badge(containerColor = colors.error, contentColor = colors.onError) {
                BasicText(
                    stringResource(R.string.channel_live_badge),
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = colors.onError,
                        fontWeight = FontWeight.Bold,
                        lineHeight = 1.em,
                        letterSpacing = 0.em,
                    ),
                    autoSize = BadgeTextSize,
                    maxLines = 1,
                )
            }
        }
    }
}
