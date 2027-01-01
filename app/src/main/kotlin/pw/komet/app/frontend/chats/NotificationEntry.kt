package pw.komet.app.frontend.chats

import pw.komet.app.core.security.AppLock
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pw.komet.app.core.push.BackgroundConnection
import pw.komet.app.core.push.LaunchRequests
import pw.komet.app.data.links.DigitalIdCallback
import pw.komet.app.frontend.LocalAccountSession
import pw.komet.app.frontend.links.rememberMaxLinkOpener
import pw.komet.app.frontend.chats.chat.ChatScreen
import pw.komet.app.frontend.widgets.ScreenNavigator

/**
 * What the chat list does for the system: opens the chat a tapped notification names, takes
 * what another app shared to a chat picked for it (the original's `ShareIntentBridge`), opens a `max.ru`
 * address it was handed (the original's `DeepLinkService`), and
 * asks for the notification permission right after sign-in — the chat list is the first thing
 * a signed-in account sees — once per sign-in, while the background connection is on.
 */
@Composable
fun NotificationEntry(navigator: ScreenNavigator) {
    val account = LocalAccountSession.current
    val request by LaunchRequests.pending.collectAsStateWithLifecycle()
    val locked by AppLock.locked.collectAsStateWithLifecycle()
    LaunchedEffect(request, locked) {
        if (locked) return@LaunchedEffect
        val open = request ?: return@LaunchedEffect
        LaunchRequests.consume(open)
        if (open.accountId != 0L && open.accountId != account.accountId) return@LaunchedEffect
        navigator.openOnTop("Chat") { ChatScreen(chatId = open.chatId, onBack = { navigator.pop() }) }
    }
    val links = rememberMaxLinkOpener(navigator)
    val link by LaunchRequests.link.collectAsStateWithLifecycle()
    LaunchedEffect(link, locked) {
        if (locked) return@LaunchedEffect
        val address = link ?: return@LaunchedEffect
        LaunchRequests.consumeLink(address)
        if (DigitalIdCallback.parse(address) == null) navigator.popToRoot()
        links.open(address)
    }
    val share by LaunchRequests.share.collectAsStateWithLifecycle()
    LaunchedEffect(share, locked) {
        if (locked) return@LaunchedEffect
        val shared = share ?: return@LaunchedEffect
        LaunchRequests.consumeShare(shared)
        if (!shared.take()) return@LaunchedEffect
        navigator.openOnTop("SharePicker") {
            SharePickerScreen(
                share = shared,
                onBack = { navigator.pop() },
                onSentToOne = { chatId -> navigator.replaceTop("Chat") { ChatScreen(chatId = chatId, onBack = { navigator.pop() }) } },
            )
        }
    }

    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) {
        if (!BackgroundConnection.isEnabled(context)) return@LaunchedEffect
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (granted || !BackgroundConnection.claimPermissionAsk(context)) return@LaunchedEffect
        launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}
