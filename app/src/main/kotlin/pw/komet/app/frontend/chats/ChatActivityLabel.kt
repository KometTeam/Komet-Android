package pw.komet.app.frontend.chats

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import pw.komet.app.R
import pw.komet.app.data.chats.ChatActivity
import pw.komet.app.data.chats.ChatActivityKind
import pw.komet.app.frontend.observedContacts

/**
 * "Печатает…" on its own in a dialog; in a group the names come first, which is why the
 * verb has to agree with how many of them there are.
 */
@Composable
fun chatActivityLabel(activity: ChatActivity, withNames: Boolean): String {
    val plain = stringResource(
        when (activity.kind) {
            ChatActivityKind.Typing -> R.string.chat_activity_typing
            ChatActivityKind.Sticker -> R.string.chat_activity_sticker
        },
    )
    if (!withNames) return plain

    val contacts = observedContacts()
    val names = activity.userIds.mapNotNull { contacts.get(it)?.name?.firstWord() }
    if (names.isEmpty()) return plain

    val many = names.size > 1
    val verb = stringResource(
        when (activity.kind) {
            ChatActivityKind.Typing ->
                if (many) R.string.chat_activity_verb_typing_many else R.string.chat_activity_verb_typing_one
            ChatActivityKind.Sticker ->
                if (many) R.string.chat_activity_verb_sticker_many else R.string.chat_activity_verb_sticker_one
        },
    )
    return when {
        names.size == 1 -> stringResource(R.string.chat_activity_one, names[0], verb)
        names.size == 2 -> stringResource(R.string.chat_activity_two, names[0], names[1], verb)
        else -> stringResource(R.string.chat_activity_many, names[0], names.size - 1, verb)
    }
}

private fun String.firstWord(): String? {
    val trimmed = trim()
    if (trimmed.isEmpty()) return null
    val space = trimmed.indexOf(' ')
    return if (space > 0) trimmed.substring(0, space) else trimmed
}
