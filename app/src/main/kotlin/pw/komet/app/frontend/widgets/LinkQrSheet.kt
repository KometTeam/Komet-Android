package pw.komet.app.frontend.widgets

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pw.komet.app.R
import pw.komet.app.frontend.contacts.ContactAvatar
import pw.komet.app.ui.theme.UnboundedFontFamily
import kotlin.coroutines.cancellation.CancellationException

private val CardColor = Color(0xFFFFFFFF)
private val ModuleColor = Color(0xFF101418)

/**
 * The original's `showLinkQrSheet`: a title and hint, the link as a QR code on a white card —
 * the picture of whoever it leads to in its middle — and "Copy link". [loadLink] runs once
 * when the sheet opens; null, or a failure, shows [unavailable] where the code would be.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LinkQrSheet(
    name: String,
    avatarUrl: String?,
    title: String,
    hint: String,
    unavailable: String,
    loadLink: suspend () -> String?,
    onDismiss: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    var link by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val loaded = try {
            loadLink()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        link = loaded
        failed = loaded == null
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = cs.surfaceContainerHigh,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
    ) {
        NotificationHost(bottomPadding = 88.dp, modifier = Modifier.fillMaxWidth()) {
            SheetBody(name, avatarUrl, title, hint, unavailable, link, failed)
        }
    }
}

@Composable
private fun SheetBody(
    name: String,
    avatarUrl: String?,
    title: String,
    hint: String,
    unavailable: String,
    link: String?,
    failed: Boolean,
) {
    val cs = MaterialTheme.colorScheme
    val clipboard = LocalClipboardManager.current
    val showNotification = LocalShowNotification.current
    val copied = stringResource(R.string.shared_link_copied)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val qrSize = (maxWidth - 128.dp).coerceIn(180.dp, 260.dp)
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 24.dp, end = 24.dp, bottom = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                title,
                color = cs.onSurface,
                fontSize = 18.sp,
                fontWeight = FontWeight.W600,
                fontFamily = UnboundedFontFamily,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(6.dp))
            Text(hint, color = cs.onSurfaceVariant, fontSize = 13.sp, textAlign = TextAlign.Center)
            Spacer(Modifier.height(20.dp))
            Box(
                Modifier
                    .background(CardColor, RoundedCornerShape(20.dp))
                    .padding(24.dp)
                    .size(qrSize),
                contentAlignment = Alignment.Center,
            ) {
                val shown = link
                when {
                    failed -> Text(unavailable, color = ModuleColor, fontSize = 14.sp, textAlign = TextAlign.Center)
                    shown == null -> CircularProgressIndicator(Modifier.size(28.dp), color = cs.primary, strokeWidth = 3.dp)
                    else -> QrCodeView(data = shown, size = qrSize, moduleColor = ModuleColor) {
                        Box(Modifier.background(CardColor, CircleShape).padding(4.dp), contentAlignment = Alignment.Center) {
                            ContactAvatar(name = name, size = qrSize * 0.24f - 8.dp, avatarUrl = avatarUrl)
                        }
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
            Button(
                onClick = {
                    val current = link ?: return@Button
                    clipboard.setText(AnnotatedString(current))
                    showNotification(copied)
                },
                enabled = link != null,
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(vertical = 14.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                SymbolIcon(Symbols.link, color = if (link != null) cs.onPrimary else cs.onSurface.copy(alpha = 0.38f), size = 20.dp)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.shared_copy_link), fontSize = 15.sp)
            }
        }
    }
}

/** The account's own: the original's `showProfileQrSheet`. */
@Composable
fun ProfileQrSheet(name: String, avatarUrl: String?, loadLink: suspend () -> String?, onDismiss: () -> Unit) {
    LinkQrSheet(
        name = name,
        avatarUrl = avatarUrl,
        title = stringResource(R.string.profile_qr_title),
        hint = stringResource(R.string.profile_qr_hint),
        unavailable = stringResource(R.string.profile_qr_unavailable),
        loadLink = loadLink,
        onDismiss = onDismiss,
    )
}

/** A chat's or a person's, with a link already known: the original's chat QR. */
@Composable
fun ChatQrSheet(name: String, avatarUrl: String?, link: String?, onDismiss: () -> Unit) {
    LinkQrSheet(
        name = name,
        avatarUrl = avatarUrl,
        title = stringResource(R.string.chat_qr_title),
        hint = stringResource(R.string.chat_qr_hint),
        unavailable = stringResource(R.string.link_qr_unavailable),
        loadLink = { link },
        onDismiss = onDismiss,
    )
}
