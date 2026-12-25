package pw.komet.app.frontend.chats.chat

import pw.komet.app.frontend.widgets.GRID_FPS
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pw.komet.app.R
import pw.komet.app.frontend.widgets.AnimojiMotion
import pw.komet.app.frontend.widgets.AnimojiGlyph
import pw.komet.app.core.config.EmojiKeywordIndex
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols

/**
 * The reactions the server offers, in its order. The keyword index only filters that list:
 * offering an emoji outside it would offer a reaction the chat does not have.
 */
@Composable
fun ReactionPicker(available: List<String>, onPick: (String) -> Unit, selected: String? = null) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    var loaded by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        EmojiKeywordIndex.ensureLoaded(context)
        loaded = true
    }

    val results = remember(query, loaded, available) {
        when {
            !loaded -> emptyList()
            query.isBlank() -> available.distinct()
            else -> {
                val matches = EmojiKeywordIndex.search(query)
                    .mapTo(HashSet(), EmojiKeywordIndex::normalize)
                available.filter { EmojiKeywordIndex.normalize(it) in matches }.distinct()
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .padding(horizontal = 8.dp, vertical = 8.dp)
                .fillMaxWidth()
                .height(38.dp)
                .clip(RoundedCornerShape(50))
                .background(cs.surfaceContainerHighest)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SymbolIcon(Symbols.search, color = cs.outline, size = 18.dp)
            Spacer(Modifier.width(8.dp))
            BasicTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.weight(1f),
                textStyle = TextStyle(color = cs.onSurface, fontSize = 14.sp),
                cursorBrush = SolidColor(cs.primary),
                singleLine = true,
                decorationBox = { field ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (query.isEmpty()) {
                            Text(
                                text = stringResource(R.string.reaction_picker_search_hint),
                                color = cs.outline,
                                fontSize = 14.sp,
                                lineHeight = 17.sp,
                            )
                        }
                        field()
                    }
                },
            )
            if (query.isNotEmpty()) {
                SymbolIcon(
                    codepoint = Symbols.close,
                    color = cs.outline,
                    size = 18.dp,
                    modifier = Modifier.clickable { query = "" },
                )
            }
        }
        when {
            !loaded -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.height(26.dp), strokeWidth = 2.dp)
            }
            results.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = stringResource(R.string.search_nothing_found),
                    color = cs.onSurfaceVariant,
                    fontSize = 13.sp,
                    lineHeight = 17.sp,
                )
            }
            else -> LazyVerticalGrid(
                columns = GridCells.Adaptive(44.dp),
                modifier = Modifier.fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                    start = 8.dp,
                    end = 8.dp,
                    bottom = 10.dp,
                ),
            ) {
                items(results, key = { it }) { emoji ->
                    Box(
                        modifier = Modifier
                            .height(44.dp)
                            .clip(RoundedCornerShape(50))
                            .background(if (selected != null && EmojiKeywordIndex.normalize(emoji) == EmojiKeywordIndex.normalize(selected)) cs.primaryContainer else Color.Transparent)
                            .clickable { onPick(emoji) },
                        contentAlignment = Alignment.Center,
                    ) {
                        AnimojiGlyph(emoji, size = 32.dp, motion = AnimojiMotion.Loop, maxFps = GRID_FPS)
                    }
                }
            }
        }
    }
}
