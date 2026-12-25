package pw.komet.app.frontend.widgets

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** The mark an encrypted chat carries on its avatar. */
@Composable
fun EncryptionLockBadge(
    modifier: Modifier = Modifier,
    size: Dp = 16.dp,
    borderColor: Color? = null,
) {
    val cs = MaterialTheme.colorScheme
    Box(
        modifier = modifier
            .size(size)
            .background(cs.primary, CircleShape)
            .border(1.5.dp, borderColor ?: cs.surface, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        SymbolIcon(
            Symbols.lock,
            color = cs.onPrimary,
            size = size * 0.62f,
            fill = true,
            weight = 700,
        )
    }
}
