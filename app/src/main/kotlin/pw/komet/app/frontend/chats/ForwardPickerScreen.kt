package pw.komet.app.frontend.chats

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pw.komet.app.R
import pw.komet.app.data.chats.ChatPreview
import pw.komet.app.frontend.LocalAccountSession
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols
import pw.komet.app.ui.theme.UnboundedFontFamily

/** Where to send the messages picked for forwarding, or what another app shared. */
@Composable
fun ForwardPickerScreen(
    onBack: () -> Unit,
    onPick: (ChatPreview) -> Unit,
    title: String = stringResource(R.string.forward_picker_title),
) {
    val cs = MaterialTheme.colorScheme
    val chats by LocalAccountSession.current.chats.chats.collectAsStateWithLifecycle()
    var query by remember { mutableStateOf("") }
    val names = chats.associate { it.id to it.displayName() }
    val visible = remember(chats, query, names) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            chats
        } else {
            chats.filter { names[it.id].orEmpty().contains(trimmed, ignoreCase = true) }
        }
    }

    Column(Modifier.fillMaxSize().background(cs.surface).statusBarsPadding()) {
        Row(
            modifier = Modifier.fillMaxWidth().height(56.dp).padding(end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                SymbolIcon(Symbols.arrow_back, color = cs.onSurface)
            }
            Text(
                text = title,
                color = cs.onSurface,
                fontSize = 20.sp,
                lineHeight = 24.sp,
                fontWeight = FontWeight.W600,
                fontFamily = UnboundedFontFamily,
            )
        }
        Row(
            modifier = Modifier
                .padding(horizontal = 16.dp, vertical = 6.dp)
                .fillMaxWidth()
                .height(44.dp)
                .clip(RoundedCornerShape(50))
                .background(cs.surfaceContainerHighest)
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SymbolIcon(Symbols.search, color = cs.outline, size = 20.dp)
            Spacer(Modifier.width(10.dp))
            BasicTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.weight(1f),
                textStyle = TextStyle(color = cs.onSurface, fontSize = 15.sp),
                cursorBrush = SolidColor(cs.primary),
                singleLine = true,
                decorationBox = { field ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (query.isEmpty()) {
                            Text(
                                text = stringResource(R.string.forward_picker_search_hint),
                                color = cs.outline,
                                fontSize = 15.sp,
                                lineHeight = 18.sp,
                            )
                        }
                        field()
                    }
                },
            )
        }
        if (visible.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = stringResource(R.string.search_nothing_found),
                    color = cs.onSurfaceVariant,
                    fontSize = 14.sp,
                    lineHeight = 18.sp,
                )
            }
            return@Column
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize().navigationBarsPadding(),
            contentPadding = PaddingValues(bottom = 12.dp),
        ) {
            items(visible, key = { it.id }) { chat ->
                ChatTile(chat = chat, onTap = { onPick(chat) })
            }
        }
    }
}
