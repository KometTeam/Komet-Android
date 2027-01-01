package pw.komet.app.frontend.links

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import pw.komet.app.R
import pw.komet.app.backend.Api
import pw.komet.app.backend.session.SessionManager
import pw.komet.app.core.security.AppLock
import pw.komet.app.data.webapp.WebAppCallbacks
import pw.komet.app.data.webapp.WebAppUnavailable
import pw.komet.app.frontend.webapp.WebAppEntryPoint
import pw.komet.app.frontend.webapp.openMiniApp
import pw.komet.app.backend.text
import pw.komet.app.data.links.LinkInvitation
import pw.komet.app.data.links.LinkJoin
import pw.komet.app.data.links.MaxLink
import pw.komet.app.data.links.ResolvedLink
import pw.komet.app.frontend.LocalAccountSession
import pw.komet.app.frontend.calls.call.rememberJoinCall
import pw.komet.app.frontend.chats.chat.ChatScreen
import pw.komet.app.frontend.chats.chat.MessageTarget
import pw.komet.app.frontend.chats.info.ChatInfoScreen
import pw.komet.app.frontend.settings.QrScanScreen
import pw.komet.app.frontend.settings.rememberWebQrLogin
import pw.komet.app.frontend.widgets.ConfirmCard
import pw.komet.app.frontend.widgets.LocalScreenNavigator
import pw.komet.app.frontend.widgets.LocalShowNotification
import pw.komet.app.frontend.widgets.ScreenNavigator

/** Opens a `max.ru` address inside the app; [open] answers false for one it does not take. */
@Stable
class MaxLinkOpener internal constructor(private val handler: (String) -> Boolean) {
    fun open(url: String): Boolean = handler(url)
}

private data class StartPrompt(val dialogId: Long, val name: String?, val payload: String)

/**
 * The original's `tryHandleMaxLink` for what is ported: the address is asked about with
 * LINK_INFO; a person opens their profile, a chat opens — a private one the account is not in
 * after "Join «…»?" and CHAT_JOIN, a public one with the join bar in place of the composer, a
 * post's chat at that post. With `?start=` a bot's dialog opens and the bot is started — after
 * "Start the bot «…»?" (deviation: the original starts it at once): starting sends a message
 * under the account's name, and the address may have come from another app or a web page.
 * A web or desktop sign-in's QR that came as an address asks first, with a warning that it was
 * not scanned (`rememberWebQrLogin`); `:qr-scanner` opens the scanner. The cards it may ask with
 * are drawn where this is called.
 */
@Composable
fun rememberMaxLinkOpener(
    navigator: ScreenNavigator? = LocalScreenNavigator.current,
    digitalIdEntryPoint: String? = null,
): MaxLinkOpener {
    val context = LocalContext.current
    val account = LocalAccountSession.current
    val showNotification = LocalShowNotification.current
    val scope = rememberCoroutineScope()
    var prompt by remember { mutableStateOf<LinkInvitation?>(null) }
    var start by remember { mutableStateOf<StartPrompt?>(null) }
    var call by remember { mutableStateOf<MaxLink.Call?>(null) }
    val joinCall = rememberJoinCall()
    val openFailed = stringResource(R.string.max_link_open_chat_failed)
    val chatNotFound = stringResource(R.string.max_link_nav_chat_not_found)
    val botStartFailed = stringResource(R.string.chat_screen_bot_start_failed)
    val miniAppFailed = stringResource(R.string.mini_app_failed)
    val appFallback = stringResource(R.string.max_link_nav_app_fallback)
    val webQr = rememberWebQrLogin()

    fun openScanner() {
        val target = navigator ?: return
        target.push("QrScan") {
            QrScanScreen(
                onBack = { target.pop() },
                onScanned = { code ->
                    target.pop()
                    webQr.ask(code, fromLink = false)
                },
            )
        }
    }

    fun openChat(chatId: Long, joinLink: String?, openAt: MessageTarget? = null) {
        val target = navigator ?: return
        target.push("Chat") { ChatScreen(chatId = chatId, onBack = { target.pop() }, joinLink = joinLink, openAt = openAt) }
    }

    /** The original's `_openChatAndStartBot`: a dialog already on screen is started where it is. */
    fun startBot(dialogId: Long, payload: String) {
        if (account.chats.openChatId == dialogId) {
            scope.launch { if (account.messageActions.startBot(dialogId, payload) != null) showNotification(botStartFailed) }
            return
        }
        val target = navigator ?: return
        target.push("Chat") { ChatScreen(chatId = dialogId, onBack = { target.pop() }, botStart = payload) }
    }

    fun openUser(userId: Long, name: String?, avatarUrl: String?) {
        val target = navigator ?: return
        if (userId == account.accountId) return
        account.chats.rememberDialog(userId, name.orEmpty(), avatarUrl)
        if (name.isNullOrBlank()) scope.launch { account.contacts.resolve(setOf(userId)) }
        target.pushProfile("ChatInfo") { ChatInfoScreen(chatId = userId xor account.accountId, onBack = { target.pop() }) }
    }

    fun isMember(chatId: Long): Boolean =
        account.chats.chats.value.any { it.id == chatId } || account.chats.archivedChats.value.any { it.id == chatId }

    suspend fun openWebApp(link: MaxLink.WebApp) {
        val target = navigator ?: return
        var name: String? = null
        val botId = link.botId ?: when (val resolved = account.links.resolve(link.lookup ?: return)) {
            is ResolvedLink.User -> resolved.contactId.also { name = resolved.name }
            is ResolvedLink.Chat -> (resolved.chatId xor account.accountId).takeIf { resolved.chat.type == "DIALOG" }
                .also { name = resolved.chat.title }
            is ResolvedLink.Failed -> return showNotification(resolved.error.text(context))
            null -> null
        }
        if (botId == null || botId <= 0L) return showNotification(miniAppFailed)
        val digitalId = digitalIdEntryPoint != null || botId == account.webApps.digitalIdLaunch().botId
        val title = if (digitalId) context.getString(R.string.digital_id_title)
            else name?.trim()?.ifEmpty { null } ?: account.contacts.get(botId)?.name?.trim()?.ifEmpty { null } ?: appFallback
        target.openMiniApp(
            botId = botId,
            title = title,
            entryPoint = digitalIdEntryPoint ?: link.entryPoint ?: WebAppEntryPoint.URL,
            chatId = link.chatId ?: (account.accountId xor botId),
            startParam = link.startParam,
            digitalId = digitalId,
        )
    }

    suspend fun openCallback(link: MaxLink.Callback) {
        val target = navigator ?: return
        AppLock.locked.first { !it }
        if (SessionManager.account !== account) return
        val result = account.webApps.callbacks.handle(link.value, SystemClock.elapsedRealtime()) {
            Api.authorized.first { it }
            AppLock.locked.first { !it }
            if (SessionManager.account !== account) throw WebAppUnavailable()
        }
        AppLock.locked.first { !it }
        if (SessionManager.account !== account) return
        when (result) {
            WebAppCallbacks.Result.Duplicate -> Unit
            WebAppCallbacks.Result.Refused -> showNotification(context.getString(R.string.digital_id_callback_refused))
            WebAppCallbacks.Result.Failed -> showNotification(context.getString(R.string.digital_id_callback_failed))
            is WebAppCallbacks.Result.Open -> target.openMiniApp(
                botId = result.target.botId,
                title = context.getString(R.string.digital_id_title),
                entryPoint = WebAppEntryPoint.EXTERNAL_CALLBACK,
                startParam = result.target.startParam,
                digitalId = true,
            )
        }
    }

    suspend fun openContent(link: MaxLink.Content) {
        when (val resolved = account.links.resolve(link)) {
            null -> showNotification(openFailed)
            is ResolvedLink.Failed -> showNotification(if (resolved.accessDenied) openFailed else resolved.error.text(context))
            is ResolvedLink.User -> {
                val payload = link.startPayload
                if (payload != null && resolved.contactId != account.accountId) {
                    account.chats.rememberDialog(resolved.contactId, resolved.name.orEmpty(), resolved.avatarUrl)
                    start = StartPrompt(resolved.contactId xor account.accountId, resolved.name?.trim()?.ifEmpty { null }, payload)
                } else {
                    openUser(resolved.contactId, resolved.name, resolved.avatarUrl)
                }
            }
            is ResolvedLink.Chat -> {
                val chat = resolved.chat
                val chatId = resolved.chatId
                val payload = link.startPayload
                if (payload != null && chat.type == "DIALOG") {
                    if (!isMember(chatId)) account.chats.rememberLinkedChat(chat)
                    start = StartPrompt(chatId, chat.title?.trim()?.ifEmpty { null }, payload)
                    return
                }
                val openAt = resolved.message?.let { message ->
                    message.resolvedId?.let { MessageTarget(it, message.resolvedTime) }
                } ?: link.messageId?.let(MessageTarget::of)
                if (isMember(chatId)) {
                    openChat(chatId, joinLink = null, openAt = openAt)
                    return
                }
                resolved.invitation(link)?.let {
                    prompt = it
                    return
                }
                account.chats.rememberLinkedChat(chat)
                if (chat.type == "DIALOG") openChat(chatId, joinLink = null)
                else openChat(chatId, joinLink = link.url, openAt = openAt)
            }
        }
    }

    prompt?.let { asked ->
        LinkInvitationDialog(
            invitation = asked,
            onJoin = {
                if (prompt !== asked) return@LinkInvitationDialog
                prompt = null
                if (isMember(asked.chatId)) return@LinkInvitationDialog openChat(asked.chatId, joinLink = null)
                scope.launch {
                    when (val result = account.links.join(asked.url, asked.chatId, groupInvite = asked.group)) {
                        is LinkJoin.Joined -> {
                            account.chats.rememberLinkedChat(result.chat)
                            openChat(asked.chatId, joinLink = null)
                        }
                        LinkJoin.RequestSubmitted -> showNotification(context.getString(R.string.max_link_join_request_submitted))
                        is LinkJoin.Failed -> showNotification(result.error.text(context))
                    }
                }
            },
            onDismiss = { prompt = null },
        )
    }

    start?.let { asked ->
        ConfirmCard(
            title = stringResource(R.string.bot_start),
            message = asked.name?.let { stringResource(R.string.max_link_start_bot_confirm, it) }
                ?: stringResource(R.string.max_link_start_this_bot_confirm),
            confirmLabel = stringResource(R.string.bot_start),
            cancelLabel = stringResource(R.string.chat_info_action_cancel),
            destructive = false,
            onConfirm = {
                start = null
                startBot(asked.dialogId, asked.payload)
            },
            onDismiss = { start = null },
        )
    }

    call?.let { asked ->
        ConfirmCard(
            title = stringResource(R.string.call_link_join_prompt),
            message = asked.url,
            confirmLabel = stringResource(R.string.chat_call_join),
            cancelLabel = stringResource(R.string.chat_info_action_cancel),
            destructive = false,
            onConfirm = {
                if (call !== asked) return@ConfirmCard
                call = null
                joinCall(asked.url)
            },
            onDismiss = { call = null },
        )
    }

    val handle by rememberUpdatedState { url: String ->
        val link = MaxLink.parse(url)
        if (link != null) {
            scope.launch {
                when (link) {
                    is MaxLink.ContactId -> openUser(link.userId, null, null)
                    is MaxLink.ChatId ->
                        if (account.chats.meta(link.chatId) != null) openChat(link.chatId, null) else showNotification(chatNotFound)
                    is MaxLink.Content -> openContent(link)
                    is MaxLink.Call -> call = link
                    is MaxLink.Auth -> webQr.ask(link.qrLink, fromLink = true)
                    MaxLink.QrScanner -> openScanner()
                    is MaxLink.WebApp -> openWebApp(link)
                    is MaxLink.Callback -> openCallback(link)
                }
            }
        }
        link != null
    }
    return remember { MaxLinkOpener { handle(it) } }
}
