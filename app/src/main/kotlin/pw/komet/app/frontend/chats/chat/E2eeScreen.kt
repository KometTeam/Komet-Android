package pw.komet.app.frontend.chats.chat

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pw.komet.app.R
import pw.komet.app.data.crypto.E2eePhase
import pw.komet.app.frontend.LocalAccountSession
import pw.komet.app.frontend.widgets.ConfirmCard
import pw.komet.app.frontend.widgets.KometPill
import pw.komet.app.frontend.widgets.KometTopBar
import pw.komet.app.frontend.widgets.LocalShowNotification
import pw.komet.app.frontend.widgets.ScreenNavigator
import pw.komet.app.frontend.widgets.SettingsCard
import pw.komet.app.frontend.widgets.SettingsToggleTile
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols
import pw.komet.app.frontend.widgets.launchIfPossible

/** Where a chat's encryption is set: a dialog's end-to-end session, any other chat's password. */
@Composable
fun EncryptionScreenFor(chatId: Long, type: String?, onBack: () -> Unit) {
    val myId = LocalAccountSession.current.accountId
    if (type == "DIALOG" && chatId != 0L && (chatId xor myId) != myId) {
        E2eeScreen(chatId = chatId, peerId = chatId xor myId, onBack = onBack)
    } else {
        ChatEncryptionScreen(chatId = chatId, onBack = onBack)
    }
}

fun pushEncryptionScreen(navigator: ScreenNavigator?, chatId: Long, type: String?) {
    navigator?.push("ChatEncryption") { EncryptionScreenFor(chatId, type) { navigator.pop() } }
}

private enum class E2eeConfirm { Reset, Rotate }

private enum class TransferStep { Export, Import }

/** The original's `E2eeScreen`: the session's state, its safety code, the transfer and the key. */
@Composable
fun E2eeScreen(chatId: Long, peerId: Long, onBack: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val account = LocalAccountSession.current
    val crypto = account.crypto
    val e2ee = crypto.e2ee
    val context = LocalContext.current
    val showNotification = LocalShowNotification.current
    val scope = rememberCoroutineScope()
    val sessions by e2ee.all.collectAsStateWithLifecycle()
    val passwordChats by crypto.passwordChats.collectAsStateWithLifecycle()
    val info = sessions[chatId]
    val phase = info?.phase ?: E2eePhase.None
    val peerName = remember(peerId) { account.contacts.get(peerId)?.name }.orEmpty()
    var fingerprint by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<E2eeConfirm?>(null) }
    var asking by remember { mutableStateOf<TransferStep?>(null) }
    var exportPassword by remember { mutableStateOf<String?>(null) }
    var importBytes by remember { mutableStateOf<ByteArray?>(null) }

    LaunchedEffect(chatId, info?.peerPublic, phase) {
        fingerprint = e2ee.fingerprint(chatId)
    }

    fun run(failure: Int, action: suspend () -> Boolean) {
        if (busy) return
        busy = true
        scope.launch {
            val ok = withContext(NonCancellable) { action() }
            busy = false
            if (!ok) showNotification(context.getString(failure))
        }
    }

    val exportTarget = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val password = exportPassword
        exportPassword = null
        if (uri == null || password == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            val blob = withContext(NonCancellable) { e2ee.exportTransfer(password) }
            val written = blob != null && withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openOutputStream(uri)?.use { it.write(blob) } != null }.getOrDefault(false)
            }
            busy = false
            showNotification(context.getString(if (written) R.string.e2ee_exported_and_disabled else R.string.e2ee_export_failed))
        }
    }
    val importSource = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val bytes = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
            }
            if (bytes == null || bytes.size > MAX_TRANSFER_BYTES) {
                showNotification(context.getString(R.string.e2ee_import_failed))
            } else {
                importBytes = bytes
                asking = TransferStep.Import
            }
        }
    }

    Column(Modifier.fillMaxSize().background(cs.surface).statusBarsPadding()) {
        KometTopBar(title = stringResource(R.string.e2ee_title), onBack = onBack)
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
        ) {
            E2eeCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SymbolIcon(phase.icon(), color = cs.primary, size = 28.dp)
                    Spacer(Modifier.width(14.dp))
                    Text(
                        text = phase.status(peerName),
                        color = cs.onSurface,
                        fontSize = 16.sp,
                        lineHeight = 20.8.sp,
                        fontWeight = FontWeight.W600,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            if (chatId in passwordChats) {
                E2eeCard {
                    Text(
                        text = stringResource(R.string.e2ee_legacy_description),
                        color = cs.onSurface,
                        fontSize = 15.sp,
                        lineHeight = 19.5.sp,
                    )
                    Spacer(Modifier.height(12.dp))
                    FilledTonalButton(
                        onClick = {
                            scope.launch {
                                crypto.save(chatId, "", enabled = false)
                                showNotification(context.getString(R.string.chat_encryption_disabled))
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(R.string.e2ee_legacy_disable)) }
                }
                Spacer(Modifier.height(16.dp))
            }
            when (phase) {
                E2eePhase.None -> PrimaryButton(stringResource(R.string.e2ee_enable), busy, enabled = peerId != 0L) {
                    run(R.string.e2ee_offer_failed) { e2ee.startOffer(chatId, peerId) }
                }
                E2eePhase.Offered -> SecondaryButton(stringResource(R.string.e2ee_cancel_offer)) {
                    scope.launch { e2ee.resetSession(chatId) }
                }
                E2eePhase.PendingConsent, E2eePhase.KeyChanged -> {
                    PrimaryButton(stringResource(R.string.e2ee_accept), busy) {
                        run(R.string.e2ee_accept_failed) { e2ee.acceptOffer(chatId) }
                    }
                    Spacer(Modifier.height(8.dp))
                    SecondaryButton(stringResource(R.string.e2ee_decline)) { scope.launch { e2ee.declineOffer(chatId) } }
                }
                E2eePhase.Established -> SecondaryButton(stringResource(R.string.e2ee_reset)) { confirm = E2eeConfirm.Reset }
            }
            if (phase == E2eePhase.Established || phase == E2eePhase.KeyChanged) {
                Spacer(Modifier.height(16.dp))
                FingerprintCard(fingerprint, peerName)
                Spacer(Modifier.height(16.dp))
                SettingsCard {
                    SettingsToggleTile(
                        icon = Symbols.verified_user,
                        label = stringResource(R.string.e2ee_verified),
                        value = info?.verified == true,
                        onChanged = { scope.launch { e2ee.setVerified(chatId, it) } },
                    )
                }
            }
            Spacer(Modifier.height(24.dp))
            Text(
                text = stringResource(R.string.e2ee_transfer_title),
                color = cs.onSurface,
                fontSize = 16.sp,
                fontWeight = FontWeight.W600,
            )
            Spacer(Modifier.height(8.dp))
            HintText(stringResource(R.string.e2ee_transfer_hint))
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = { asking = TransferStep.Export }, modifier = Modifier.weight(1f), enabled = !busy) {
                    Text(stringResource(R.string.e2ee_export))
                }
                OutlinedButton(
                    onClick = {
                        if (!importSource.launchIfPossible(arrayOf("*/*"))) {
                            showNotification(context.getString(R.string.no_app_for_action))
                        }
                    },
                    modifier = Modifier.weight(1f),
                    enabled = !busy,
                ) { Text(stringResource(R.string.e2ee_import)) }
            }
            Spacer(Modifier.height(12.dp))
            SecondaryButton(stringResource(R.string.e2ee_rotate_identity), enabled = !busy) { confirm = E2eeConfirm.Rotate }
            Spacer(Modifier.height(24.dp))
            HintText("${stringResource(R.string.e2ee_ceiling)}\n\n${stringResource(R.string.e2ee_needs_komet, peerName)}")
        }
    }

    when (confirm) {
        E2eeConfirm.Reset -> ConfirmCard(
            title = stringResource(R.string.e2ee_reset),
            message = stringResource(R.string.e2ee_reset_confirm),
            confirmLabel = stringResource(R.string.e2ee_reset),
            cancelLabel = stringResource(R.string.e2ee_decline),
            destructive = true,
            onConfirm = {
                confirm = null
                scope.launch { e2ee.resetSession(chatId) }
            },
            onDismiss = { confirm = null },
        )
        E2eeConfirm.Rotate -> ConfirmCard(
            title = stringResource(R.string.e2ee_rotate_identity),
            message = stringResource(R.string.e2ee_rotate_confirm),
            confirmLabel = stringResource(R.string.e2ee_rotate_identity),
            cancelLabel = stringResource(R.string.e2ee_decline),
            destructive = true,
            onConfirm = {
                confirm = null
                busy = true
                scope.launch {
                    val ok = withContext(NonCancellable) { e2ee.rotateIdentity() }
                    busy = false
                    showNotification(context.getString(if (ok) R.string.e2ee_rotated else R.string.e2ee_rotate_failed))
                }
            },
            onDismiss = { confirm = null },
        )
        null -> Unit
    }

    asking?.let { step ->
        TransferPasswordDialog(
            onDismiss = {
                asking = null
                importBytes = null
            },
            onPassword = { password ->
                asking = null
                when (step) {
                    TransferStep.Export -> {
                        exportPassword = password
                        if (!exportTarget.launchIfPossible("komet-e2ee-${account.accountId}.kct")) {
                            exportPassword = null
                            showNotification(context.getString(R.string.no_app_for_action))
                        }
                    }
                    TransferStep.Import -> {
                        val bytes = importBytes ?: return@TransferPasswordDialog
                        importBytes = null
                        busy = true
                        scope.launch {
                            val count = withContext(NonCancellable) { e2ee.importTransfer(bytes, password) }
                            busy = false
                            showNotification(
                                if (count == null) {
                                    context.getString(R.string.e2ee_import_failed)
                                } else {
                                    context.getString(R.string.e2ee_imported, count)
                                },
                            )
                        }
                    }
                }
            },
        )
    }
}

@Composable
private fun E2eePhase.status(peer: String): String = when (this) {
    E2eePhase.None -> stringResource(R.string.e2ee_status_none)
    E2eePhase.Offered -> stringResource(R.string.e2ee_status_offered, peer)
    E2eePhase.PendingConsent -> stringResource(R.string.e2ee_status_pending, peer)
    E2eePhase.Established -> stringResource(R.string.e2ee_status_established)
    E2eePhase.KeyChanged -> stringResource(R.string.e2ee_status_key_changed, peer)
}

private fun E2eePhase.icon(): Int = when (this) {
    E2eePhase.None -> Symbols.lock_open
    E2eePhase.Offered -> Symbols.hourglass_top
    E2eePhase.PendingConsent -> Symbols.key
    E2eePhase.Established -> Symbols.lock
    E2eePhase.KeyChanged -> Symbols.warning
}

@Composable
private fun E2eeCard(content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(20.dp),
    ) { content() }
}

/** Sixty digits in twelve groups of five, three rows, as the original lays them out. */
@Composable
private fun FingerprintCard(digits: String?, peer: String) {
    val cs = MaterialTheme.colorScheme
    E2eeCard {
        Text(
            text = stringResource(R.string.e2ee_fingerprint),
            color = cs.onSurface,
            fontSize = 16.sp,
            fontWeight = FontWeight.W600,
        )
        Spacer(Modifier.height(12.dp))
        if (digits == null || digits.length < FINGERPRINT_DIGITS) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(24.dp), color = cs.primary, strokeWidth = 2.dp)
            }
        } else {
            digits.chunked(GROUP).chunked(GROUPS_PER_ROW).forEach { row ->
                Text(
                    text = row.joinToString("  "),
                    color = cs.onSurface,
                    fontSize = 18.sp,
                    lineHeight = 28.8.sp,
                    fontFamily = FontFamily.Monospace,
                    letterSpacing = 1.5.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        HintText(stringResource(R.string.e2ee_fingerprint_hint, peer))
    }
}

@Composable
private fun HintText(text: String) {
    Text(
        text = text,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontSize = 13.sp,
        lineHeight = 17.6.sp,
    )
}

@Composable
private fun PrimaryButton(label: String, busy: Boolean, enabled: Boolean = true, onTap: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    KometPill(
        color = if (enabled) cs.primary else cs.surfaceContainerHighest,
        modifier = Modifier.fillMaxWidth().height(52.dp),
        shape = RoundedCornerShape(16.dp),
        onTap = { if (enabled && !busy) onTap() },
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (busy) {
                CircularProgressIndicator(Modifier.size(20.dp), color = cs.onPrimary, strokeWidth = 2.dp)
            } else {
                Text(
                    text = label,
                    color = if (enabled) cs.onPrimary else cs.onSurfaceVariant,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.W600,
                )
            }
        }
    }
}

@Composable
private fun SecondaryButton(label: String, enabled: Boolean = true, onTap: () -> Unit) {
    OutlinedButton(onClick = onTap, enabled = enabled, modifier = Modifier.fillMaxWidth()) { Text(label) }
}

@Composable
private fun TransferPasswordDialog(onDismiss: () -> Unit, onPassword: (String) -> Unit) {
    var password by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = { Text(stringResource(R.string.e2ee_transfer_password)) },
        text = {
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password),
            )
        },
        confirmButton = {
            TextButton(onClick = { if (password.isNotEmpty()) onPassword(password) }, enabled = password.isNotEmpty()) {
                Text(stringResource(android.R.string.ok))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.e2ee_decline)) } },
    )
}

private const val FINGERPRINT_DIGITS = 60
private const val GROUP = 5
private const val GROUPS_PER_ROW = 4
private const val MAX_TRANSFER_BYTES = 4 * 1024 * 1024
