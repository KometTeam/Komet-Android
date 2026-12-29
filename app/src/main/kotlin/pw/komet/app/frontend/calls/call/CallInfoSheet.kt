package pw.komet.app.frontend.calls.call

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import pw.komet.app.R
import pw.komet.app.core.calls.CallPhase
import pw.komet.app.core.calls.CallQuality
import pw.komet.app.core.calls.CallState
import pw.komet.app.ui.theme.UnboundedFontFamily
import java.util.Locale

/**
 * "About the call", opened from the connection badge: what the SDK measures of the network over the
 * last couple of seconds, refreshed as it comes, and what the incoming call said of the caller.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CallInfoSheet(state: CallState, onDismiss: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = cs.surfaceContainerLow,
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 16.dp)) {
            Text(
                text = stringResource(R.string.call_info_title),
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                style = MaterialTheme.typography.titleLarge,
                fontFamily = UnboundedFontFamily,
                color = cs.onSurface,
            )
            Spacer(Modifier.height(8.dp))
            val stats = state.stats
            InfoRow(stringResource(R.string.call_info_status), stringResource(if (state.phase == CallPhase.Active) R.string.call_status_value_connected else R.string.call_status_value_connecting))
            if (stats == null) {
                Text(
                    text = stringResource(R.string.call_info_no_data_yet),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = cs.onSurfaceVariant,
                )
            } else {
                InfoRow(stringResource(R.string.call_info_quality), stringResource(qualityText(stats.quality)))
                stats.rttMs?.let { InfoRow(stringResource(R.string.call_info_rtt), stringResource(R.string.call_info_ms, it)) }
                stats.lossPercent?.let { InfoRow(stringResource(R.string.call_info_loss), "%.1f %%".format(Locale.getDefault(), it)) }
                stats.jitterMs?.let { InfoRow(stringResource(R.string.call_info_jitter), stringResource(R.string.call_info_ms, it.toLong())) }
                stats.receiveKbps?.let { InfoRow(stringResource(R.string.call_info_receive), stringResource(R.string.call_info_kbps, it)) }
                stats.sendKbps?.let { InfoRow(stringResource(R.string.call_info_send), stringResource(R.string.call_info_kbps, it)) }
                stats.availableSendKbps?.let { InfoRow(stringResource(R.string.call_info_available), stringResource(R.string.call_info_kbps, it)) }
                stats.limitedBy?.let { InfoRow(stringResource(R.string.call_info_limited_by), it) }
            }
            if (state.phase == CallPhase.Active && state.group == null) {
                InfoRow(stringResource(R.string.call_info_peer_mic), stringResource(if (state.peerMuted) R.string.call_mic_value_off else R.string.call_mic_value_on))
                state.peerMedia?.let { media ->
                    InfoRow(stringResource(R.string.call_info_peer_camera), stringResource(if (media.camera) R.string.call_camera_value_on else R.string.call_camera_value_off))
                    InfoRow(stringResource(R.string.call_info_peer_screen), stringResource(if (media.screenSharing) R.string.call_camera_value_on else R.string.call_camera_value_off))
                }
            }
            state.country?.let { InfoRow(stringResource(R.string.call_info_country), Locale("", it).displayCountry.ifBlank { it }) }
            state.inContacts?.let { InfoRow(stringResource(R.string.call_info_in_contacts), stringResource(if (it) R.string.call_value_yes else R.string.call_value_no)) }
            state.conversationId?.let {
                HorizontalDivider(Modifier.padding(horizontal = 24.dp, vertical = 8.dp), color = cs.outlineVariant)
                InfoRow(stringResource(R.string.call_info_conversation_id), it)
            }
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 10.dp), verticalAlignment = Alignment.Top) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = cs.onSurfaceVariant)
        Text(value, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = cs.onSurface, textAlign = TextAlign.End)
    }
}

private fun qualityText(quality: CallQuality): Int = when (quality) {
    CallQuality.Good -> R.string.call_quality_good
    CallQuality.Fair -> R.string.call_quality_fair
    CallQuality.Poor -> R.string.call_quality_bad
}
