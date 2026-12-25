package pw.komet.app.frontend.chats.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import pw.komet.app.frontend.widgets.unclippedBounds

/** The card's tap is recognised by the message row; see [ReplyQuote] for why. */
@Composable
internal fun LinkPreviewCard(
    preview: LinkPreview,
    isMe: Boolean,
    textColor: Color,
    dimColor: Color,
    onBounds: (Rect) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val cardColor = if (isMe) {
        cs.onPrimaryContainer.copy(alpha = 0.08f)
    } else {
        cs.surfaceContainerHigh
    }
    Column(
        modifier = Modifier
            .widthIn(max = CARD_WIDTH)
            .clip(RoundedCornerShape(12.dp))
            .background(cardColor)
            .onGloballyPositioned { onBounds(it.unclippedBounds()) },
    ) {
        preview.imageUrl?.let { url ->
            AsyncImage(
                model = url,
                contentDescription = null,
                modifier = Modifier.width(CARD_WIDTH).height(140.dp),
                contentScale = ContentScale.Crop,
            )
        }
        Column(Modifier.fillMaxWidth().padding(start = 10.dp, top = 8.dp, end = 10.dp, bottom = 10.dp)) {
            preview.host?.let { host ->
                Text(
                    text = host,
                    color = if (isMe) cs.onPrimaryContainer else cs.primary,
                    fontSize = 12.sp,
                    lineHeight = 14.4.sp,
                    fontWeight = FontWeight.W600,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
            }
            preview.title?.let { title ->
                Text(
                    text = title,
                    color = textColor,
                    fontSize = 14.sp,
                    lineHeight = 17.5.sp,
                    fontWeight = FontWeight.W500,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            preview.description?.let { description ->
                Spacer(Modifier.height(2.dp))
                Text(
                    text = description,
                    color = dimColor,
                    fontSize = 13.sp,
                    lineHeight = 16.25.sp,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private val CARD_WIDTH = 280.dp
