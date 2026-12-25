package pw.komet.app.frontend.chats.chat.stickers

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import pw.komet.app.R
import pw.komet.app.data.stickers.StickerSet
import pw.komet.app.frontend.LocalAccountSession
import pw.komet.app.frontend.widgets.EmptyState
import pw.komet.app.frontend.widgets.LoadingState
import pw.komet.app.frontend.widgets.LocalShowNotification
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols
import pw.komet.app.ui.theme.UnboundedFontFamily

/**
 * A sticker's pack, the original's `sticker_pack_sheet.dart`, opened by a tap on a sticker in a
 * message: its name and size, every sticker in fours, and one button that adds the pack to the
 * account's favourites or takes it out (ASSETS_ADD / ASSETS_REMOVE with `FAVORITE_STICKER_SET`).
 * The pack is named, or found from the sticker itself. The ⋯ menu copies
 * the pack's link; forwarding the link to a chat is not ported, nor the peek inside the sheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StickerPackSheet(stickerId: Long?, onDismiss: () -> Unit, setId: Long? = null) {
    val cs = MaterialTheme.colorScheme
    val repository = LocalAccountSession.current.stickers
    val stickers by repository.stickers.collectAsStateWithLifecycle()
    val shelf by repository.shelf.collectAsStateWithLifecycle()
    var set by remember(stickerId, setId) { mutableStateOf<StickerSet?>(null) }
    var failed by remember(stickerId, setId) { mutableStateOf(false) }
    LaunchedEffect(stickerId, setId) {
        val loaded = runCatching {
            repository.ensureLoaded()
            val pack = setId ?: stickerId?.let { repository.setIdOf(it) } ?: return@runCatching null
            repository.ensureSet(pack)?.also { repository.ensureStickers(it.stickerIds) }
        }.getOrNull()
        set = loaded
        failed = loaded == null
    }
    val favorite = set?.let { found -> shelf?.favoriteSetIds?.contains(found.id) } == true
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val showNotification = LocalShowNotification.current
    val context = LocalContext.current
    val added = stringResource(R.string.sticker_pack_sheet_added)
    val removed = stringResource(R.string.sticker_pack_sheet_removed)
    val actionFailed = stringResource(R.string.sticker_pack_sheet_action_failed)
    val linkUnavailable = stringResource(R.string.sticker_pack_sheet_link_unavailable)
    val linkCopied = stringResource(R.string.shared_link_copied)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = cs.surfaceContainerHigh,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height((LocalConfiguration.current.screenHeightDp * SHEET_SHARE).dp),
        ) {
            val shown = set
            when {
                shown != null -> Column(Modifier.fillMaxSize()) {
                    Header(shown) {
                        val link = shown.link
                        if (link == null) {
                            showNotification(linkUnavailable)
                        } else {
                            copy(context, link)
                            showNotification(linkCopied)
                        }
                    }
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(4),
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 12.dp),
                    ) {
                        items(shown.stickerIds.distinct(), key = { it }) { id ->
                            val sticker = stickers[id]
                            Box(Modifier.aspectRatio(1f).padding(6.dp)) {
                                if (sticker != null) StickerImage(sticker.url, sticker.lottieUrl, Modifier.fillMaxSize())
                            }
                        }
                    }
                    Button(
                        onClick = {
                            if (busy) return@Button
                            busy = true
                            scope.launch {
                                val done = runCatching { repository.setFavoriteSet(shown.id, !favorite) }.getOrDefault(false)
                                busy = false
                                showNotification(if (!done) actionFailed else if (favorite) removed else added)
                            }
                        },
                        modifier = Modifier
                            .navigationBarsPadding()
                            .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 12.dp)
                            .fillMaxWidth()
                            .height(52.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (favorite) cs.surfaceContainerHighest else cs.primary,
                            contentColor = if (favorite) cs.onSurface else cs.onPrimary,
                        ),
                    ) {
                        if (busy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(22.dp),
                                strokeWidth = 2.dp,
                                color = if (favorite) cs.onSurface else cs.onPrimary,
                            )
                        } else {
                            Text(
                                stringResource(if (favorite) R.string.sticker_pack_sheet_remove else R.string.chat_info_add_members_action),
                                fontSize = 16.sp,
                                fontWeight = FontWeight.W600,
                            )
                        }
                    }
                }
                failed -> EmptyState(stringResource(R.string.sticker_pack_sheet_unavailable), Modifier.fillMaxSize())
                else -> LoadingState(Modifier.fillMaxSize())
            }
        }
    }
}

@Composable
private fun Header(set: StickerSet, onCopyLink: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.padding(start = 20.dp, end = 8.dp, top = 6.dp, bottom = 14.dp)) {
        Column(Modifier.weight(1f)) {
            Text(
                set.name,
                color = cs.onSurface,
                fontSize = 20.sp,
                fontWeight = FontWeight.W700,
                fontFamily = UnboundedFontFamily,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                pluralStringResource(R.plurals.sticker_pack_sheet_sticker_count, set.stickerIds.size, set.stickerIds.size),
                color = cs.onSurfaceVariant,
                fontSize = 14.sp,
            )
        }
        Box {
            Box(
                Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable { menu = true },
                contentAlignment = Alignment.Center,
            ) {
                SymbolIcon(Symbols.more_horiz, color = cs.onSurfaceVariant, size = 24.dp)
            }
            DropdownMenu(
                expanded = menu,
                onDismissRequest = { menu = false },
                shape = RoundedCornerShape(14.dp),
                containerColor = cs.surfaceContainerHighest,
            ) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.msg_actions_copy_link)) },
                    leadingIcon = { SymbolIcon(Symbols.link, color = cs.onSurface, size = 20.dp) },
                    onClick = {
                        menu = false
                        onCopyLink()
                    },
                )
            }
        }
    }
}

private fun copy(context: Context, text: String) {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText(text, text))
}

private const val SHEET_SHARE = 0.78f
