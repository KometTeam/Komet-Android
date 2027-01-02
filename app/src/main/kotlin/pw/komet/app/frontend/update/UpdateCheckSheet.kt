package pw.komet.app.frontend.update

import android.content.res.Configuration
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import java.util.TimeZone
import kotlinx.coroutines.launch
import pw.komet.app.R
import pw.komet.app.core.update.AppUpdate
import pw.komet.app.core.update.UpdateChannel
import pw.komet.app.core.update.UpdateCheckStatus
import pw.komet.app.core.update.UpdateChecker
import pw.komet.app.core.update.releaseAgeDays
import pw.komet.app.frontend.widgets.LocalShowNotification
import pw.komet.app.ui.theme.KometTheme
import pw.komet.app.ui.theme.UnboundedFontFamily

private val SheetMargin = 16.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun UpdateCheckSheet(onClose: (AppUpdate?) -> Unit) {
    val context = LocalContext.current
    val showNotification = LocalShowNotification.current
    val scope = rememberCoroutineScope()
    var channel by remember { mutableStateOf(UpdateChecker.channel(context)) }
    var checking by remember { mutableStateOf(false) }
    var stableAge by remember { mutableStateOf<Int?>(null) }
    var betaAge by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(Unit) {
        UpdateChecker.publicationDates { source, date ->
            val days = releaseAgeDays(date, System.currentTimeMillis(), TimeZone.getDefault())
            when (source) {
                UpdateChannel.Stable -> stableAge = days
                UpdateChannel.Beta -> betaAge = days
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = { onClose(null) },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        UpdateChannelPicker(
            channel = channel,
            stableAvailable = UpdateChecker.stableAvailable,
            stableAge = stableAge,
            betaAge = betaAge,
            checking = checking,
            onSelect = {
                UpdateChecker.select(context, it)
                channel = it
            },
            onCheck = {
                if (!checking) {
                    checking = true
                    scope.launch {
                        val result = UpdateChecker.checkNow(context)
                        onClose(result.update)
                        when (result.status) {
                            UpdateCheckStatus.Available -> Unit
                            UpdateCheckStatus.UpToDate -> showNotification(context.getString(R.string.update_up_to_date))
                            UpdateCheckStatus.Failed -> showNotification(context.getString(R.string.update_check_failed))
                        }
                    }
                }
            },
        )
    }
}

@Composable
private fun UpdateChannelPicker(
    channel: UpdateChannel,
    stableAvailable: Boolean,
    stableAge: Int?,
    betaAge: Int?,
    checking: Boolean,
    onSelect: (UpdateChannel) -> Unit,
    onCheck: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(bottom = SheetMargin)) {
        Text(
            stringResource(R.string.update_channel),
            style = MaterialTheme.typography.titleMedium,
            fontFamily = UnboundedFontFamily,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = SheetMargin),
        )
        Column(Modifier.selectableGroup().padding(vertical = SheetMargin / 2)) {
            UpdateChannelRow(
                title = stringResource(R.string.update_stable),
                age = stableAge,
                hint = if (stableAvailable) null else stringResource(R.string.update_stable_unavailable),
                selected = channel == UpdateChannel.Stable,
                enabled = !checking,
                onSelect = { onSelect(UpdateChannel.Stable) },
            )
            UpdateChannelRow(
                title = stringResource(R.string.update_beta),
                age = betaAge,
                hint = stringResource(R.string.update_beta_hint),
                selected = channel == UpdateChannel.Beta,
                enabled = !checking,
                onSelect = { onSelect(UpdateChannel.Beta) },
            )
        }
        Button(
            onClick = onCheck,
            enabled = !checking && (stableAvailable || channel == UpdateChannel.Beta),
            modifier = Modifier.fillMaxWidth().padding(horizontal = SheetMargin),
            shape = MaterialTheme.shapes.large,
        ) {
            if (checking) {
                CircularProgressIndicator(modifier = Modifier.size(ButtonDefaults.IconSize), color = LocalContentColor.current)
                Spacer(Modifier.size(ButtonDefaults.IconSpacing))
            }
            Text(stringResource(if (checking) R.string.update_checking else R.string.update_check))
        }
    }
}

@Preview(widthDp = 360)
@Preview(widthDp = 600, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(widthDp = 840, locale = "ru", fontScale = 2f)
@Composable
private fun UpdateChannelPreview() {
    KometTheme {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            UpdateChannelPicker(UpdateChannel.Stable, true, 12, 0, false, {}, {})
        }
    }
}

@Composable
private fun UpdateChannelRow(title: String, age: Int?, hint: String?, selected: Boolean, enabled: Boolean, onSelect: () -> Unit) {
    ListItem(
        modifier = Modifier.selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onSelect),
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        leadingContent = { RadioButton(selected = selected, enabled = enabled, onClick = null) },
        headlineContent = { Text(title) },
        supportingContent = {
            Column {
                if (age != null) {
                    Text(
                        when (age) {
                            0 -> stringResource(R.string.update_channel_today)
                            1 -> stringResource(R.string.update_channel_yesterday)
                            else -> pluralStringResource(R.plurals.update_channel_days, age, age)
                        },
                    )
                }
                if (hint != null) Text(hint)
            }
        },
    )
}
