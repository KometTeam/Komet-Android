package pw.komet.app.frontend.chats.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import pw.komet.app.R
import pw.komet.app.data.crypto.ChatCryptoService
import pw.komet.app.frontend.LocalAccountSession
import pw.komet.app.frontend.widgets.KometPill
import pw.komet.app.frontend.widgets.KometTopBar
import pw.komet.app.frontend.widgets.LocalShowNotification
import pw.komet.app.frontend.widgets.SettingsCard
import pw.komet.app.frontend.widgets.SettingsToggleTile
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols

@Composable
fun ChatEncryptionScreen(chatId: Long, onBack: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val crypto = LocalAccountSession.current.crypto
    val showNotification = LocalShowNotification.current
    val scope = rememberCoroutineScope()

    var loading by remember { mutableStateOf(true) }
    var enabled by remember { mutableStateOf(false) }
    var password by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }

    LaunchedEffect(chatId) {
        password = crypto.password(chatId).orEmpty()
        enabled = crypto.passwordEnabled(chatId)
        loading = false
    }

    val keyRequired = stringResource(R.string.chat_encryption_key_required)
    val turnedOn = stringResource(R.string.chat_encryption_enabled)
    val turnedOff = stringResource(R.string.chat_encryption_disabled)

    fun save() {
        if (saving) return
        val key = password.trim()
        if (enabled && key.isEmpty()) {
            showNotification(keyRequired)
            return
        }
        saving = true
        scope.launch {
            crypto.save(chatId, key, enabled)
            warm(crypto, chatId, enabled)
            saving = false
            showNotification(if (enabled) turnedOn else turnedOff)
            onBack()
        }
    }

    Column(Modifier.fillMaxSize().background(cs.surface).statusBarsPadding()) {
        KometTopBar(title = stringResource(R.string.chat_encryption_title), onBack = onBack)
        if (loading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(36.dp), color = cs.primary)
            }
            return@Column
        }
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
        ) {
            SettingsCard {
                SettingsToggleTile(
                    icon = if (enabled) Symbols.lock else Symbols.lock_open,
                    label = stringResource(R.string.chat_encryption_toggle),
                    subtitle = stringResource(R.string.chat_encryption_toggle_hint),
                    value = enabled,
                    onChanged = { enabled = it },
                )
            }
            Spacer(Modifier.height(16.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(cs.surfaceContainerHigh)
                    .padding(20.dp),
            ) {
                Text(
                    text = stringResource(R.string.chat_encryption_key_label),
                    color = cs.onSurface,
                    fontSize = 16.sp,
                    lineHeight = 19.2.sp,
                    fontWeight = FontWeight.W600,
                )
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .background(cs.surfaceContainerHighest, RoundedCornerShape(12.dp)),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Spacer(Modifier.width(16.dp))
                    BasicTextField(
                        value = password,
                        onValueChange = { password = it },
                        modifier = Modifier.weight(1f),
                        textStyle = TextStyle(
                            color = cs.onSurface,
                            fontSize = 16.sp,
                            lineHeight = 19.2.sp,
                        ),
                        cursorBrush = SolidColor(cs.primary),
                        singleLine = true,
                        visualTransformation = if (passwordVisible) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.None,
                            autoCorrectEnabled = false,
                            keyboardType = KeyboardType.Password,
                        ),
                        decorationBox = { field ->
                            Box(contentAlignment = Alignment.CenterStart) {
                                if (password.isEmpty()) {
                                    Text(
                                        text = stringResource(R.string.chat_encryption_key_hint),
                                        color = cs.onSurfaceVariant,
                                        fontSize = 16.sp,
                                        lineHeight = 19.2.sp,
                                    )
                                }
                                field()
                            }
                        },
                    )
                    IconButton(onClick = { passwordVisible = !passwordVisible }) {
                        SymbolIcon(
                            codepoint = if (passwordVisible) {
                                Symbols.visibility_off
                            } else {
                                Symbols.visibility
                            },
                            color = cs.onSurfaceVariant,
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    text = stringResource(R.string.chat_encryption_key_note),
                    color = cs.onSurfaceVariant,
                    fontSize = 13.sp,
                    lineHeight = 17.6.sp,
                )
            }
            Spacer(Modifier.height(24.dp))
            KometPill(
                color = cs.primary,
                modifier = Modifier.fillMaxWidth().height(52.dp),
                shape = RoundedCornerShape(16.dp),
                onTap = ::save,
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    if (saving) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            color = cs.onPrimary,
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Text(
                            text = stringResource(R.string.chat_encryption_save),
                            color = cs.onPrimary,
                            fontSize = 16.sp,
                            lineHeight = 19.2.sp,
                            fontWeight = FontWeight.W600,
                        )
                    }
                }
            }
        }
    }
}

/** Argon2id runs here rather than on the first keystroke in the composer. */
private suspend fun warm(crypto: ChatCryptoService, chatId: Long, enabled: Boolean) {
    if (enabled) crypto.warmKey(chatId)
}
