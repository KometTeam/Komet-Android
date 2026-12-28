package pw.komet.app.frontend.links

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import pw.komet.app.R
import pw.komet.app.data.links.LinkInvitation
import pw.komet.app.frontend.contacts.ContactAvatar
import pw.komet.app.frontend.widgets.ConfirmCard
import pw.komet.app.ui.theme.UnboundedFontFamily

@Composable
internal fun LinkInvitationDialog(invitation: LinkInvitation, onJoin: () -> Unit, onDismiss: () -> Unit) {
    val join = stringResource(R.string.chat_info_action_join)
    val cancel = stringResource(R.string.chat_info_action_cancel)
    if (!invitation.group) {
        ConfirmCard(
            title = join,
            message = invitation.title?.let { stringResource(R.string.max_link_join_chat_confirm, it) }
                ?: stringResource(R.string.max_link_join_this_chat_confirm),
            confirmLabel = join,
            cancelLabel = cancel,
            destructive = false,
            onConfirm = { onJoin() },
            onDismiss = onDismiss,
        )
        return
    }

    val name = invitation.title ?: stringResource(R.string.max_link_group_invitation)
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { ContactAvatar(name = name, avatarUrl = invitation.avatarUrl) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = name,
                    style = MaterialTheme.typography.titleLarge,
                    fontFamily = UnboundedFontFamily,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                invitation.members?.let { count ->
                    Text(pluralStringResource(R.plurals.shared_members_count, count, count))
                }
            }
        },
        confirmButton = { FilledTonalButton(onClick = onJoin) { Text(join) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(cancel) } },
    )
}

@Preview(widthDp = 360, heightDp = 640, locale = "ru")
@Preview(widthDp = 700, heightDp = 420, fontScale = 2f)
@Composable
private fun GroupInvitationPreview() {
    MaterialTheme {
        LinkInvitationDialog(LinkInvitation("", 1L, true, "Komet", null, 24), {}, {})
    }
}

@Preview(widthDp = 840, heightDp = 600, locale = "ru")
@Composable
private fun GroupInvitationDarkPreview() {
    MaterialTheme(colorScheme = darkColorScheme()) {
        LinkInvitationDialog(LinkInvitation("", 1L, true, null, null, 3), {}, {})
    }
}
