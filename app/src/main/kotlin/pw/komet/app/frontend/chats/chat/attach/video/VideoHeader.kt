package pw.komet.app.frontend.chats.chat.attach.video

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import pw.komet.app.data.media.video.VideoSize
import pw.komet.app.frontend.chats.chat.attach.formatDurationMmSs
import pw.komet.app.ui.format.formatBytes

/** The original's `VideoHeaderTitle`: the chat, then "size, length, ~weight" of what is sent. */
@Composable
internal fun VideoHeaderTitle(
    title: String,
    output: VideoSize?,
    durationMs: Long,
    bytes: Long,
    modifier: Modifier = Modifier,
) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        if (title.isNotEmpty()) {
            Text(
                text = title,
                color = Color.White,
                fontSize = 18.sp,
                lineHeight = 21.6.sp,
                fontWeight = FontWeight.W500,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (output != null) {
            Text(
                text = "${output.width}x${output.height}, ${formatDurationMmSs(durationMs)}, ~${formatBytes(bytes)}",
                color = Color.White.copy(alpha = 0.7f),
                fontSize = 13.sp,
                lineHeight = 16.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
