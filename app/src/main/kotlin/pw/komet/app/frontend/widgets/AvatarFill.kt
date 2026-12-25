package pw.komet.app.frontend.widgets

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.Dp
import pw.komet.app.ui.theme.AvatarFill

/** The letter avatar's gradient behind whatever is drawn in it (a picture covers it once loaded). */
fun Modifier.avatarFill(key: String): Modifier = background(AvatarFill.brush(key))

/**
 * Saved messages' avatar: Telegram's filled bookmark, half the circle high, in the theme's own
 * colours (the owner's choice: `primary` under `onPrimary`, following the accent) rather than
 * Telegram's fixed blue.
 */
@Composable
fun SavedMessagesAvatar(size: Dp, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Box(modifier.size(size).clip(CircleShape).background(cs.primary), contentAlignment = Alignment.Center) {
        SymbolIcon(Symbols.bookmark, color = cs.onPrimary, size = size * 0.5f, fill = true)
    }
}
