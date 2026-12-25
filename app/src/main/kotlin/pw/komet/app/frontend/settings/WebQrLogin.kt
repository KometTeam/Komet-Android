package pw.komet.app.frontend.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pw.komet.app.R
import pw.komet.app.backend.asApiError
import pw.komet.app.backend.text
import pw.komet.app.frontend.LocalAccountSession
import pw.komet.app.frontend.widgets.LocalShowNotification
import pw.komet.app.ui.theme.UnboundedFontFamily

/** Asks before a web or desktop sign-in is let through; [ask] opens the sheet where this was remembered. */
@Stable
class WebQrLogin internal constructor() {
    internal data class Request(val qrLink: String, val fromLink: Boolean)

    internal var request by mutableStateOf<Request?>(null)
    internal var approving by mutableStateOf(false)

    /** [fromLink]: the code came as an address (a chat, another app), not from the camera. */
    fun ask(qrLink: String, fromLink: Boolean) {
        val link = qrLink.trim()
        if (link.isEmpty() || approving) return
        request = Request(link, fromLink)
    }
}

/**
 * The original's `confirmAndAuthorizeWebQrLogin`: the sheet asks, a spinner holds the screen
 * while `SessionsRepository.approveQrLogin` runs on the account's scope, and the answer is told.
 * Deviation: a code that came as a link — a chat, another app — says so under the question, since
 * whoever sent it is who would be let in; the original asks the same either way.
 */
@Composable
fun rememberWebQrLogin(onApproved: () -> Unit = {}): WebQrLogin {
    val state = remember { WebQrLogin() }
    val account = LocalAccountSession.current
    val context = LocalContext.current
    val showNotification = LocalShowNotification.current
    val approved by rememberUpdatedState(onApproved)
    val confirmed = stringResource(R.string.web_qr_login_confirmed)

    state.request?.let { request ->
        WebQrLoginSheet(
            fromLink = request.fromLink,
            onCancel = { state.request = null },
            onConfirm = {
                state.request = null
                state.approving = true
                account.scope.launch {
                    val result = runCatching { account.sessions.approveQrLogin(request.qrLink) }
                    withContext(Dispatchers.Main) {
                        state.approving = false
                        result
                            .onSuccess {
                                showNotification(confirmed)
                                approved()
                            }
                            .onFailure { error ->
                                showNotification(context.getString(R.string.web_qr_login_failed, error.asApiError().text(context)))
                            }
                    }
                }
            },
        )
    }
    if (state.approving) {
        Dialog(
            onDismissRequest = {},
            properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
        ) {
            Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                Box(Modifier.padding(28.dp)) {
                    CircularProgressIndicator(Modifier.size(36.dp), color = MaterialTheme.colorScheme.primary, strokeWidth = 3.dp)
                }
            }
        }
    }
    return state
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WebQrLoginSheet(fromLink: Boolean, onCancel: () -> Unit, onConfirm: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = onCancel,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = cs.surfaceContainerHigh,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 24.dp),
        ) {
            Text(
                stringResource(R.string.web_qr_login_title),
                color = cs.onSurface,
                fontSize = 20.sp,
                fontWeight = FontWeight.W700,
                fontFamily = UnboundedFontFamily,
            )
            Spacer(Modifier.height(12.dp))
            Text(
                stringResource(R.string.web_qr_login_message),
                color = cs.onSurfaceVariant,
                fontSize = 15.sp,
                lineHeight = 20.25.sp,
            )
            if (fromLink) {
                Spacer(Modifier.height(12.dp))
                Text(
                    stringResource(R.string.web_qr_login_link_warning),
                    color = cs.error,
                    fontSize = 14.sp,
                    lineHeight = 18.9.sp,
                )
            }
            Spacer(Modifier.height(28.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = onCancel, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.chat_info_action_cancel), color = cs.onSurface)
                }
                Button(onClick = onConfirm, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.token_login_button))
                }
            }
        }
    }
}
