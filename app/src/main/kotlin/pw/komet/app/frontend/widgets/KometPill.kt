package pw.komet.app.frontend.widgets

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp

@Composable
fun KometPill(
    color: Color,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(100),
    padding: PaddingValues = PaddingValues(0.dp),
    elevated: Boolean = false,
    onTap: (() -> Unit)? = null,
    onLongPress: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    var base = modifier
    if (elevated) {
        base = base.shadow(
            elevation = 3.dp,
            shape = shape,
            spotColor = Color.Black.copy(alpha = 0.4f),
            ambientColor = Color.Black.copy(alpha = 0.4f),
        )
    }
    Box(
        modifier = base
            .clip(shape)
            .background(color)
            .let {
                when {
                    onLongPress != null -> it.combinedClickable(onClick = { onTap?.invoke() }, onLongClick = onLongPress)
                    onTap != null -> it.clickable(onClick = onTap)
                    else -> it
                }
            },
    ) {
        Box(Modifier.padding(padding)) {
            content()
        }
    }
}
