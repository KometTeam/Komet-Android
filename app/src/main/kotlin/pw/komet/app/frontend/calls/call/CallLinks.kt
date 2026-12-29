package pw.komet.app.frontend.calls.call

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PersistableBundle
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import pw.komet.app.R
import pw.komet.app.backend.sdk.SdkRuntime
import pw.komet.app.data.calls.createCallLink
import pw.komet.app.frontend.chats.TextSharePickerScreen
import pw.komet.app.frontend.widgets.LinkQrSheet
import pw.komet.app.frontend.widgets.LocalScreenHidden
import pw.komet.app.frontend.widgets.LocalScreenNavigator
import pw.komet.app.frontend.widgets.LocalShowNotification
import pw.komet.app.frontend.widgets.NotificationHost
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols
import pw.komet.app.frontend.widgets.startIfPossible
import pw.komet.app.ui.theme.UnboundedFontFamily

internal fun copyCallLink(context: Context, link: String): Boolean {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return false
    val clip = ClipData.newPlainText(context.getString(R.string.call_link_title), link)
    if (Build.VERSION.SDK_INT >= 24) {
        clip.description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
    }
    return try {
        clipboard.setPrimaryClip(clip)
        true
    } catch (_: SecurityException) {
        false
    }
}

internal fun shareCallLink(context: Context, link: String): Boolean {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, link)
    return context.startIfPossible(Intent.createChooser(send, null))
}

@Composable
internal fun CreateCallLink(enabled: Boolean, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val showNotification = LocalShowNotification.current
    val navigator = LocalScreenNavigator.current
    val joinCall = rememberJoinCall()
    val failed = stringResource(R.string.call_link_create_failed)
    var creating by remember { mutableStateOf(false) }
    var originDepth by remember { mutableIntStateOf(0) }
    var invitation by remember { mutableStateOf<String?>(null) }
    val color = if (enabled) cs.primary else cs.onSurface.copy(alpha = 0.38f)

    fun create() {
        if (creating || invitation != null) return
        originDepth = navigator?.stack?.size ?: 0
        creating = true
        scope.launch {
            try {
                invitation = createCallLink(SdkRuntime.calls)
                if (invitation == null) showNotification(failed)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                showNotification(failed)
            } finally {
                creating = false
            }
        }
    }

    Row(
        modifier.fillMaxWidth()
            .clickable(enabled = enabled && !creating, role = Role.Button, onClick = ::create)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (creating) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
        else SymbolIcon(Symbols.link, color = color, size = 24.dp)
        Text(stringResource(R.string.call_link_create), color = color, style = MaterialTheme.typography.titleMedium)
    }

    val link = invitation ?: return
    var sent by remember(link) { mutableStateOf(false) }
    if (LocalScreenHidden.current.value || (navigator?.stack?.size ?: 0) != originDepth) return
    CallLinkSheet(
        link = link,
        sent = sent,
        onNotified = { sent = false },
        onJoin = {
            if (invitation == link) {
                invitation = null
                joinCall(link)
            }
        },
        onSend = navigator?.let { target ->
            {
                target.push("CallLinkShare") {
                    TextSharePickerScreen(link) { queued ->
                        sent = queued
                        target.pop()
                    }
                }
            }
        },
        onDismiss = { invitation = null },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CallLinkSheet(
    link: String,
    sent: Boolean,
    onNotified: () -> Unit,
    onJoin: () -> Unit,
    onSend: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    var qr by remember(link) { mutableStateOf(false) }
    if (qr) {
        LinkQrSheet(
            name = stringResource(R.string.call_link_group_call),
            avatarUrl = null,
            title = stringResource(R.string.call_link_title),
            hint = stringResource(R.string.call_link_qr_hint),
            unavailable = stringResource(R.string.link_qr_unavailable),
            loadLink = { link },
            onDismiss = { qr = false },
        )
        return
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = cs.surfaceContainerHigh,
    ) {
        NotificationHost(modifier = Modifier.fillMaxWidth()) {
            val context = LocalContext.current
            val notify = LocalShowNotification.current
            if (sent) {
                LaunchedEffect(link) {
                    notify(context.getString(R.string.call_link_sent))
                    onNotified()
                }
            }
            Column(
                Modifier.fillMaxWidth().navigationBarsPadding().verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp).padding(bottom = 16.dp),
            ) {
                Text(
                    stringResource(R.string.call_link_title),
                    color = cs.onSurface,
                    style = MaterialTheme.typography.titleLarge,
                    fontFamily = UnboundedFontFamily,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.call_link_hint), color = cs.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(16.dp))
                Text(
                    link,
                    Modifier.fillMaxWidth().background(cs.surfaceContainerHighest, MaterialTheme.shapes.medium).padding(16.dp),
                    color = cs.onSurface,
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(8.dp))
                CallLinkAction(Symbols.content_copy, stringResource(R.string.shared_copy_link)) {
                    val copied = copyCallLink(context, link)
                    notify(context.getString(if (copied) R.string.shared_link_copied else R.string.call_link_copy_failed))
                }
                CallLinkAction(Symbols.forward, stringResource(R.string.group_invite_share)) {
                    if (!shareCallLink(context, link)) notify(context.getString(R.string.max_link_share_failed))
                }
                if (onSend != null) CallLinkAction(Symbols.send, stringResource(R.string.share_target_label), onSend)
                CallLinkAction(Symbols.qr_code_2, stringResource(R.string.settings_qr_code)) { qr = true }
                Spacer(Modifier.height(8.dp))
                Button(onClick = onJoin, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.chat_call_join))
                }
            }
        }
    }
}

@Composable
private fun CallLinkAction(icon: Int, label: String, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SymbolIcon(icon, color = cs.onSurfaceVariant)
        Text(label, color = cs.onSurface, style = MaterialTheme.typography.bodyLarge)
    }
}
