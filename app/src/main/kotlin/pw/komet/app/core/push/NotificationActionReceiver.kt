package pw.komet.app.core.push

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import pw.komet.app.R
import pw.komet.app.backend.Api
import pw.komet.app.backend.session.AccountSession
import pw.komet.app.backend.session.SessionManager
import pw.komet.app.backend.session.SessionPhase
import pw.komet.app.core.coroutines.AppScope

/**
 * "Reply" and "Mark as read" from a message notification. Either may arrive in a process the
 * system has just started for it, so the session is brought up first. A reply goes through the
 * outbox like any other message — it survives a missing connection and is sent when there is
 * one — and, as in the original, it quotes the message it answers and reads the chat.
 */
class NotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val chatId = intent.getLongExtra(EXTRA_CHAT_ID, 0L)
        val accountId = intent.getLongExtra(EXTRA_ACCOUNT_ID, 0L)
        if (accountId == 0L) return
        val reply = if (intent.action == ACTION_REPLY) {
            RemoteInput.getResultsFromIntent(intent)?.getCharSequence(KEY_REPLY_TEXT)?.toString()?.trim()
        } else {
            null
        }
        if (intent.action == ACTION_REPLY && reply.isNullOrEmpty()) return
        val replyTo = intent.getLongExtra(EXTRA_REPLY_TO, 0L).takeIf { it != 0L }
        val result = goAsync()
        AppScope.launch {
            try {
                SessionManager.start(app)
                val account = withTimeoutOrNull(SESSION_WAIT_MILLIS) {
                    (SessionManager.phase.first { it !is SessionPhase.Starting } as? SessionPhase.SignedIn)?.account
                }?.takeIf { it.accountId == accountId } ?: return@launch
                if (account.notifier.concealed(chatId)) return@launch
                if (reply != null) {
                    if (account.crypto.isEnabled(chatId)) {
                        replyFailed(app, chatId)
                        return@launch
                    }
                    account.outbox.enqueue(chatId, reply, replyToId = replyTo)
                }
                markRead(account, chatId)
            } finally {
                result.finish()
            }
        }
    }

    private suspend fun markRead(account: AccountSession, chatId: Long) {
        val shown = account.notifier.lastShown(chatId)
        account.notifier.cancel(chatId)
        val last = account.chats.lastMessageOf(chatId)
        val messageId = last?.resolvedId?.toLongOrNull() ?: shown?.first ?: return
        val mark = last?.resolvedTime ?: shown?.second ?: return
        account.chats.markChatReadLocal(chatId, mark)
        withTimeoutOrNull(SESSION_WAIT_MILLIS) { Api.authorized.first { it } } ?: return
        runCatching { account.chats.sendReadMark(chatId, messageId, mark) }
    }

    @SuppressLint("MissingPermission")
    private fun replyFailed(context: Context, chatId: Long) {
        NotificationManagerCompat.from(context).notify(
            MessageNotifier.TAG_CHAT,
            MessageNotifier.notificationId(chatId),
            NotificationCompat.Builder(context, MessageNotifier.CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(context.getString(R.string.app_name))
                .setContentText(context.getString(R.string.notif_reply_failed_encrypted))
                .setAutoCancel(true)
                .build(),
        )
    }

    companion object {
        const val ACTION_REPLY = "pw.komet.app.NOTIFICATION_REPLY"
        const val ACTION_READ = "pw.komet.app.NOTIFICATION_READ"
        const val KEY_REPLY_TEXT = "reply_text"
        const val EXTRA_REPLY_TO = "replyTo"
        private const val EXTRA_CHAT_ID = "chatId"
        private const val EXTRA_ACCOUNT_ID = "accountId"
        private const val SESSION_WAIT_MILLIS = 20_000L

        fun intent(context: Context, action: String, accountId: Long, chatId: Long): Intent =
            Intent(context, NotificationActionReceiver::class.java)
                .setAction(action)
                .putExtra(EXTRA_ACCOUNT_ID, accountId)
                .putExtra(EXTRA_CHAT_ID, chatId)
    }
}
