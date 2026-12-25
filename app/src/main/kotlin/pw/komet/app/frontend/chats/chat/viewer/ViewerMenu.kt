package pw.komet.app.frontend.chats.chat.viewer

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.materialkolor.rememberDynamicColorScheme
import pw.komet.app.R
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols

/**
 * What the screen that opened the viewer lets it do with a media's message — the original's
 * `PhotoViewerActions`. Each one runs after the viewer has started closing, as the original
 * pops the viewer first.
 */
class MediaViewerActions(
    val goToMessage: ((ViewerMedia) -> Unit)? = null,
    val forward: ((ViewerMedia) -> Unit)? = null,
    val delete: ((ViewerMedia) -> Unit)? = null,
    val viewAllMedia: (() -> Unit)? = null,
)

/** The original's `_openMenu`: the message actions, then "Save as…" and "View all media". */
@Composable
internal fun ViewerMenuButton(
    item: ViewerMedia,
    actions: MediaViewerActions,
    onSaveAs: (ViewerMedia) -> Unit,
    onAction: (() -> Unit) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val scheme = rememberDynamicColorScheme(
        seedColor = MaterialTheme.colorScheme.primary,
        isDark = true,
        isAmoled = false,
    )
    fun pick(action: () -> Unit) {
        open = false
        action()
    }
    Box {
        ViewerIconButton(icon = Symbols.more_vert, onClick = { open = true })
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            containerColor = scheme.surfaceContainerHigh,
            modifier = Modifier.widthIn(min = 200.dp),
        ) {
            actions.goToMessage?.let { go ->
                MenuRow(Symbols.visibility, stringResource(R.string.shared_go_to_message), Color.White) {
                    pick { onAction { go(item) } }
                }
            }
            actions.forward?.let { forward ->
                MenuRow(Symbols.forward, stringResource(R.string.msg_actions_forward), Color.White) {
                    pick { onAction { forward(item) } }
                }
            }
            actions.delete?.let { delete ->
                MenuRow(Symbols.delete, stringResource(R.string.msg_actions_delete), scheme.error) {
                    pick { onAction { delete(item) } }
                }
                HorizontalDivider(color = Color.White.copy(alpha = 0.12f))
            }
            MenuRow(Symbols.download, stringResource(R.string.photo_viewer_save_as), Color.White) {
                pick { onSaveAs(item) }
            }
            actions.viewAllMedia?.let { viewAll ->
                MenuRow(Symbols.grid_view, stringResource(R.string.media_viewer_view_all), Color.White) {
                    pick { onAction(viewAll) }
                }
            }
        }
    }
}

@Composable
private fun MenuRow(icon: Int, label: String, color: Color, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(48.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SymbolIcon(icon, color = color, size = 20.dp)
        Spacer(Modifier.width(14.dp))
        Text(label, color = color, fontSize = 15.sp)
    }
}
