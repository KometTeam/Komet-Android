package pw.komet.app.frontend.settings

import pw.komet.app.frontend.widgets.TraceScroll
import pw.komet.app.frontend.widgets.LocalScreenNavigator
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.Button
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pw.komet.app.R
import pw.komet.app.backend.asApiError
import pw.komet.app.backend.text
import pw.komet.app.data.profile.AccountSessionInfo
import pw.komet.app.frontend.LocalAccountSession
import pw.komet.app.frontend.widgets.ConfirmCard
import pw.komet.app.frontend.widgets.KometTopBar
import pw.komet.app.frontend.widgets.LocalShowNotification
import pw.komet.app.frontend.widgets.SettingsCard
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols
import pw.komet.app.ui.format.formatChatListTime
import pw.komet.app.ui.theme.UnboundedFontFamily

private val OnlineGreen = Color(0xFF69F0AE)

/**
 * Port of `devices_screen.dart`: where the account is signed in, letting a web or desktop sign-in
 * through by its QR (`QrScanScreen`, then `rememberWebQrLogin`), and ending every session but this
 * one. Deviations: the "end all others" button asks first — the original ends them on the tap;
 * not ported: the IP lookup, and the original's paste-the-link dialog, which it offers only where
 * there is no camera.
 */
@Composable
fun DevicesScreen(onBack: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val account = LocalAccountSession.current
    val showNotification = LocalShowNotification.current
    val scope = rememberCoroutineScope()
    var sessions by remember { mutableStateOf<List<AccountSessionInfo>?>(null) }
    var confirming by remember { mutableStateOf(false) }
    val allTerminated = stringResource(R.string.devices_all_terminated)

    suspend fun load() {
        runCatching { withContext(Dispatchers.Default) { account.sessions.list() } }
            .onSuccess { sessions = it }
            .onFailure { error ->
                if (error is CancellationException) throw error
                sessions = emptyList()
                showNotification(context.getString(R.string.devices_load_failed, error.asApiError().text(context)))
            }
    }
    LaunchedEffect(Unit) { load() }
    val navigator = LocalScreenNavigator.current
    val webQr = rememberWebQrLogin(onApproved = { scope.launch { load() } })

    Column(Modifier.fillMaxSize().background(cs.surface).statusBarsPadding()) {
        KometTopBar(title = stringResource(R.string.devices_title), onBack = onBack)
        val scroll = rememberScrollState()
        TraceScroll("Devices", scroll)
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(scroll)
                .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 32.dp),
        ) {
            SettingsCard {
                Column(
                    Modifier.fillMaxWidth().padding(vertical = 24.dp, horizontal = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .background(cs.surfaceContainerHighest, CircleShape)
                            .border(1.dp, cs.onSurface.copy(alpha = 0.1f), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        SymbolIcon(Symbols.devices, color = cs.onSurface, size = 28.dp)
                    }
                    Spacer(Modifier.height(16.dp))
                    Text(
                        text = stringResource(R.string.devices_promo_title),
                        color = cs.onSurface,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.W700,
                        fontFamily = UnboundedFontFamily,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.devices_promo_subtitle),
                        color = cs.onSurfaceVariant.copy(alpha = 0.7f),
                        fontSize = 14.sp,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(20.dp))
                    Button(
                        onClick = {
                            val target = navigator ?: return@Button
                            target.push("QrScan") {
                                QrScanScreen(
                                    onBack = { target.pop() },
                                    onScanned = { code ->
                                        target.pop()
                                        webQr.ask(code, fromLink = false)
                                    },
                                )
                            }
                        },
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
                    ) {
                        SymbolIcon(Symbols.qr_code_scanner, color = cs.onPrimary, size = 22.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            stringResource(R.string.devices_scan_qr_button),
                            fontSize = 15.sp,
                            fontWeight = FontWeight.W600,
                            fontFamily = UnboundedFontFamily,
                        )
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            SettingsCard {
                Column(Modifier.padding(vertical = 8.dp)) {
                    val list = sessions
                    if (list == null) {
                        Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(Modifier.size(26.dp), color = cs.primary, strokeWidth = 2.5.dp)
                        }
                    } else {
                        list.forEach { SessionRow(it) }
                        Spacer(Modifier.height(12.dp))
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 20.dp),
                            thickness = 1.dp,
                            color = cs.onSurface.copy(alpha = 0.05f),
                        )
                        Text(
                            text = stringResource(R.string.devices_terminate_others_button),
                            color = cs.error.copy(alpha = 0.8f),
                            fontSize = 15.sp,
                            fontWeight = FontWeight.W600,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { confirming = true }
                                .padding(20.dp),
                        )
                    }
                }
            }
        }
    }

    if (confirming) {
        ConfirmCard(
            title = stringResource(R.string.devices_title),
            message = stringResource(R.string.devices_terminate_confirm_message),
            confirmLabel = stringResource(R.string.devices_terminate_confirm),
            cancelLabel = stringResource(R.string.chat_info_action_cancel),
            destructive = true,
            onConfirm = {
                confirming = false
                scope.launch {
                    runCatching { account.sessions.closeOthers() }
                        .onSuccess {
                            showNotification(allTerminated)
                            load()
                        }
                        .onFailure { error ->
                            showNotification(context.getString(R.string.devices_generic_error, error.asApiError().text(context)))
                        }
                }
            },
            onDismiss = { confirming = false },
        )
    }
}

@Composable
private fun SessionRow(session: AccountSessionInfo) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(
                text = session.client + if (session.current) stringResource(R.string.devices_current_suffix) else "",
                color = cs.onSurface,
                fontSize = 16.sp,
                fontWeight = FontWeight.W700,
                fontFamily = UnboundedFontFamily,
            )
            Spacer(Modifier.height(2.dp))
            if (session.info.isNotEmpty()) {
                Text(session.info, color = cs.onSurfaceVariant.copy(alpha = 0.7f), fontSize = 13.sp)
            }
            if (session.location.isNotEmpty()) {
                Text(session.location, color = cs.onSurfaceVariant.copy(alpha = 0.7f), fontSize = 13.sp)
            }
        }
        Spacer(Modifier.width(12.dp))
        if (session.current) {
            Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(6.dp).background(OnlineGreen, CircleShape))
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.devices_online_status),
                    color = OnlineGreen,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.W500,
                )
            }
        } else if (session.time > 0L) {
            Text(
                text = formatChatListTime(session.time),
                color = cs.onSurfaceVariant.copy(alpha = 0.5f),
                fontSize = 13.sp,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}
