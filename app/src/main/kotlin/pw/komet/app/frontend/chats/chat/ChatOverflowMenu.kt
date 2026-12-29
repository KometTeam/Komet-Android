package pw.komet.app.frontend.chats.chat

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import pw.komet.app.frontend.chats.rememberToggleMute
import pw.komet.app.R
import pw.komet.app.frontend.webapp.WebAppEntryPoint
import pw.komet.app.frontend.webapp.openMiniApp
import pw.komet.app.frontend.LocalAccountSession
import pw.komet.app.frontend.calls.call.rememberCallsReachable
import pw.komet.app.frontend.chats.info.ChatDanger
import pw.komet.app.frontend.chats.info.ChatDangerConfirm
import pw.komet.app.frontend.chats.info.canDeleteChat
import pw.komet.app.frontend.widgets.LocalScreenNavigator
import pw.komet.app.frontend.widgets.LocalShowNotification
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols
import pw.komet.app.frontend.chats.chat.wallpaper.ChatWallpaperScreen

/**
 * The chat's own ⋮, the original's `_openChatMenu`: notifications on or off, search, clear
 * history, the wallpaper, message encryption and delete — clear and delete asking first, as the
 * profile does. Deviations: no money transfer (a mini app); a channel has no encryption entry, as on its profile; delete is offered only where the
 * profile offers it.
 */
@Composable
internal fun ChatOverflowMenu(controller: ChatController, onSearch: () -> Unit, onVideoCall: (() -> Unit)?) {
    val cs = MaterialTheme.colorScheme
    val account = LocalAccountSession.current
    val navigator = LocalScreenNavigator.current
    val showNotification = LocalShowNotification.current
    val pinFailed = stringResource(R.string.pinned_message_failed)
    val chatId = controller.chatId
    val type = controller.meta?.type
    var open by remember { mutableStateOf(false) }
    var danger by remember { mutableStateOf<ChatDanger?>(null) }
    val listed by account.chats.chats.collectAsStateWithLifecycle()
    val archived by account.chats.archivedChats.collectAsStateWithLifecycle()
    val muted = (listed.firstOrNull { it.id == chatId } ?: archived.firstOrNull { it.id == chatId })?.isMuted == true
    val toggleMute = rememberToggleMute(chatId, muted)
    val hiddenPin = controller.meta?.takeIf { it.hidePinnedMessage }?.pinned
    val encryptedChats by account.crypto.encryptedChats.collectAsStateWithLifecycle()
    val encrypted = chatId in encryptedChats
    val canDelete = canDeleteChat(chatId, type)
    val peerId = chatId xor account.accountId
    val moneyBotId by produceState(0L, chatId, type) {
        if (type != "DIALOG" || peerId == account.accountId || peerId == 0L) return@produceState
        if (account.contacts.isBot(peerId)) return@produceState
        value = account.webApps.moneyBotId()
    }
    val moneyTitle = stringResource(R.string.web_app_money_transfer)

    fun close(then: () -> Unit) {
        open = false
        then()
    }

    Box {
        IconButton(onClick = { open = true }) {
            SymbolIcon(Symbols.more_vert, color = cs.onSurface)
        }
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            containerColor = cs.surfaceContainerHigh,
            shape = RoundedCornerShape(16.dp),
        ) {
            ChatMenuRow(
                if (muted) Symbols.volume_off else Symbols.volume_up,
                stringResource(if (muted) R.string.notifications_fkm_enable_label else R.string.chat_screen_menu_mute),
                cs.onSurface,
            ) {
                close(toggleMute)
            }
            if (hiddenPin != null) {
                ChatMenuRow(Symbols.push_pin, stringResource(R.string.chat_show_pin), cs.onSurface) {
                    close {
                        account.scope.launch(Dispatchers.Main) {
                            if (!account.chats.setPinVisible(chatId, hiddenPin.id, true)) showNotification(pinFailed)
                        }
                    }
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 4.dp), color = cs.outlineVariant.copy(alpha = 0.5f))
            ChatMenuRow(Symbols.search, stringResource(R.string.chat_info_members_search_hint), cs.onSurface) {
                close(onSearch)
            }
            if (onVideoCall != null) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.preview_call_video)) },
                    leadingIcon = { SymbolIcon(Symbols.videocam, color = LocalContentColor.current, size = 20.dp) },
                    enabled = rememberCallsReachable(),
                    onClick = { close(onVideoCall) },
                )
            }
            if (moneyBotId > 0L) {
                ChatMenuRow(Symbols.currency_ruble, moneyTitle, cs.onSurface) {
                    close { navigator?.openMiniApp(moneyBotId, moneyTitle, WebAppEntryPoint.MONEY, chatId = chatId) }
                }
            }
            ChatMenuRow(Symbols.wallpaper, stringResource(R.string.chat_screen_menu_change_wallpaper), cs.onSurface) {
                close {
                    navigator?.push("ChatWallpaper") { ChatWallpaperScreen(account.accountId, chatId, onBack = { navigator.pop() }) }
                }
            }
            ChatMenuRow(Symbols.mop, stringResource(R.string.chat_info_menu_clear_history), cs.onSurface) {
                close { danger = ChatDanger.Clear }
            }
            if (type != "CHANNEL") {
                ChatMenuRow(
                    if (encrypted) Symbols.lock else Symbols.lock_open,
                    stringResource(R.string.chat_screen_menu_encryption),
                    cs.onSurface,
                ) {
                    close {
                        pushEncryptionScreen(navigator, chatId, type)
                    }
                }
            }
            if (canDelete) {
                ChatMenuRow(Symbols.delete, stringResource(R.string.chat_info_menu_delete_chat), cs.error) {
                    close { danger = ChatDanger.Delete }
                }
            }
        }
    }
    ChatDangerConfirm(danger, chatId, type) { danger = null }
}

@Composable
private fun ChatMenuRow(icon: Int, title: String, color: Color, onClick: () -> Unit) {
    DropdownMenuItem(
        text = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SymbolIcon(icon, color = color, size = 20.dp)
                Spacer(Modifier.width(12.dp))
                Text(title, color = color, fontSize = 14.sp, fontWeight = FontWeight.W500)
            }
        },
        onClick = onClick,
    )
}
