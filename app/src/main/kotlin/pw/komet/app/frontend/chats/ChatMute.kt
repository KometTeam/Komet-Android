package pw.komet.app.frontend.chats

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import pw.komet.app.R
import pw.komet.app.data.chats.MuteDuration
import pw.komet.app.frontend.LocalAccountSession
import pw.komet.app.frontend.widgets.LocalShowNotification

@Composable
internal fun rememberToggleMute(chatId: Long, muted: Boolean): () -> Unit {
    val change = rememberMuteAction()
    return { change(listOf(chatId), !muted) }
}

@Composable
internal fun rememberMuteAction(onApply: (() -> Unit)? = null): (List<Long>, Boolean) -> Unit {
    val account = LocalAccountSession.current
    val resources = LocalContext.current.resources
    val notify by rememberUpdatedState(LocalShowNotification.current)
    val applied by rememberUpdatedState(onApply)
    var pending by remember(account) { mutableStateOf<List<Long>?>(null) }
    val apply = remember(account, resources) {
        { ids: List<Long>, muted: Boolean, duration: MuteDuration ->
            val selection = applied
            selection?.invoke()
            account.scope.launch(Dispatchers.Main) {
                val failed = account.chatActions.setMuted(ids, muted, duration)
                when {
                    failed > 0 && selection != null -> notify(resources.getString(
                        R.string.chat_list_mute_failed_count, failed, resources.getString(R.string.error_generic),
                    ))
                    failed > 0 -> notify(resources.getString(R.string.error_generic))
                    selection == null -> notify(resources.getString(
                        if (muted) R.string.chat_info_notifications_off else R.string.chat_info_notifications_on,
                    ))
                }
            }
        }
    }
    pending?.let { ids ->
        MuteDurationSheet(
            onChoose = { duration ->
                pending = null
                apply(ids, true, duration)
            },
            onDismiss = { pending = null },
        )
    }
    return remember(apply) {
        { ids, muted ->
            if (muted) pending = ids else apply(ids, false, MuteDuration.Forever)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MuteDurationSheet(onChoose: (MuteDuration) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
            for (duration in MuteDuration.entries) {
                val label = when (duration) {
                    MuteDuration.Hour -> R.string.chat_mute_hour
                    MuteDuration.FourHours -> R.string.chat_mute_four_hours
                    MuteDuration.Day -> R.string.chat_mute_day
                    MuteDuration.Forever -> R.string.chat_mute_forever
                }
                DropdownMenuItem(text = { Text(stringResource(label)) }, onClick = { onChoose(duration) })
            }
        }
    }
}
