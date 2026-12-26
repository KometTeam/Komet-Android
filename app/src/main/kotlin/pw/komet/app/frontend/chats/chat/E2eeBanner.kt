package pw.komet.app.frontend.chats.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pw.komet.app.R
import pw.komet.app.data.crypto.E2eePhase
import pw.komet.app.frontend.LocalAccountSession
import pw.komet.app.frontend.widgets.LocalShowNotification
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols

/** The original's `E2eeBanner` over the composer: the peer offers encryption, or their key changed. */
@Composable
fun E2eeBanner(chatId: Long, peerName: String, onOpenDetails: () -> Unit) {
    val account = LocalAccountSession.current
    val e2ee = account.crypto.e2ee
    val sessions by e2ee.all.collectAsStateWithLifecycle()
    val info = sessions[chatId]?.takeIf { it.needsAttention } ?: return
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val showNotification = LocalShowNotification.current
    val scope = rememberCoroutineScope()
    val keyChanged = info.phase == E2eePhase.KeyChanged && e2ee.offerChangesPeer(chatId)
    val rehandshake = info.phase == E2eePhase.KeyChanged && !keyChanged
    Column(
        Modifier
            .padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 4.dp)
            .fillMaxWidth()
            .background(if (keyChanged) cs.surfaceContainerHighest else cs.primaryContainer, RoundedCornerShape(16.dp))
            .padding(start = 14.dp, end = 10.dp, top = 12.dp, bottom = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SymbolIcon(
                if (keyChanged) Symbols.warning else Symbols.lock,
                color = if (keyChanged) cs.error else cs.onPrimaryContainer,
                size = 20.dp,
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = stringResource(
                    when {
                        keyChanged -> R.string.e2ee_banner_key_changed
                        rehandshake -> R.string.e2ee_banner_rehandshake
                        else -> R.string.e2ee_banner_pending
                    },
                    peerName,
                ),
                color = if (keyChanged) cs.onSurface else cs.onPrimaryContainer,
                fontSize = 14.sp,
                lineHeight = 18.2.sp,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { scope.launch { e2ee.declineOffer(chatId) } }) {
                Text(stringResource(R.string.e2ee_decline))
            }
            if (keyChanged) {
                TextButton(onClick = onOpenDetails) { Text(stringResource(R.string.e2ee_fingerprint)) }
            }
            FilledTonalButton(
                onClick = {
                    scope.launch {
                        if (!withContext(NonCancellable) { e2ee.acceptOffer(chatId) }) showNotification(context.getString(R.string.e2ee_accept_failed))
                    }
                },
            ) { Text(stringResource(R.string.e2ee_accept)) }
        }
    }
}
