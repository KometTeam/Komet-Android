package pw.komet.app.frontend.chats.info

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import pw.komet.app.R
import pw.komet.app.data.chats.ChannelNameCheck
import pw.komet.app.data.chats.PublicChannelEligibility
import pw.komet.app.frontend.webapp.WebAppEntryPoint
import pw.komet.app.frontend.webapp.rememberDigitalIdOpener

private val LinkInset = 16.dp
private val LinkGap = 8.dp

@Composable
internal fun ChannelEligibilityMessage(result: PublicChannelEligibility?) {
    val message = when (result) {
        null -> R.string.channel_link_checking_eligibility
        PublicChannelEligibility.Allowed -> return
        PublicChannelEligibility.DigitalIdRequired -> R.string.channel_link_digital_id
        PublicChannelEligibility.TooManyPublicChannels -> R.string.channel_link_limit
        PublicChannelEligibility.Failed -> R.string.channel_link_check_failed
    }
    Text(
        stringResource(message),
        style = MaterialTheme.typography.bodyMedium,
        color = if (result == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
        modifier = Modifier.padding(horizontal = LinkInset, vertical = LinkGap).semantics { liveRegion = LiveRegionMode.Polite },
    )
    if (result == PublicChannelEligibility.DigitalIdRequired) {
        TextButton(
            onClick = rememberDigitalIdOpener(WebAppEntryPoint.CREATE_CHANNEL),
            modifier = Modifier.padding(horizontal = LinkInset),
        ) { Text(stringResource(R.string.digital_id_create)) }
    }
}

@Composable
internal fun PublicChannelNameField(
    name: TextFieldValue,
    status: ChannelNameCheck,
    enabled: Boolean,
    onChange: (TextFieldValue) -> Unit,
    onRetry: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val invalid = status is ChannelNameCheck.Invalid || status is ChannelNameCheck.Taken || status is ChannelNameCheck.MissingPrefix
    val text = when (status) {
        ChannelNameCheck.Empty -> stringResource(R.string.channel_link_enter_name)
        ChannelNameCheck.Current -> stringResource(R.string.channel_link_current)
        ChannelNameCheck.Checking -> stringResource(R.string.channel_link_checking_name)
        ChannelNameCheck.Available -> stringResource(R.string.channel_link_available)
        is ChannelNameCheck.MissingPrefix -> stringResource(R.string.channel_link_needs_prefix, status.prefix)
        is ChannelNameCheck.Taken -> status.reason ?: stringResource(R.string.channel_link_taken)
        is ChannelNameCheck.Invalid -> status.reason ?: stringResource(R.string.channel_link_invalid)
        is ChannelNameCheck.Failed -> status.reason ?: stringResource(R.string.channel_link_check_failed)
    }
    Column(Modifier.padding(horizontal = LinkInset, vertical = LinkGap)) {
        OutlinedTextField(
            value = name,
            onValueChange = onChange,
            enabled = enabled,
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
            prefix = { Text(stringResource(R.string.channel_link_prefix)) },
            placeholder = { Text(stringResource(R.string.channel_link_name)) },
            singleLine = true,
            isError = invalid,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false, imeAction = ImeAction.Done),
        )
        Text(
            text = text,
            color = when {
                invalid || status is ChannelNameCheck.Failed -> colors.error
                status == ChannelNameCheck.Available -> colors.primary
                else -> colors.onSurfaceVariant
            },
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(top = LinkGap).semantics { liveRegion = LiveRegionMode.Polite },
        )
        if (status is ChannelNameCheck.Failed) {
            TextButton(onClick = onRetry, enabled = enabled) { Text(stringResource(R.string.send_failed_retry)) }
        }
    }
}
