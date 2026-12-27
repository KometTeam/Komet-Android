package pw.komet.app.core.push

import android.content.Context
import android.content.Intent
import pw.komet.app.BuildConfig
import android.content.ContentResolver
import android.net.Uri
import androidx.core.content.IntentCompat
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import pw.komet.app.KometActivity

/**
 * What the system asked the app to do — open the chat a notification names, or send what
 * another app shared — held until the chat list is there to do it.
 */
object LaunchRequests {
    private const val ACTION_OPEN_CHAT = "pw.komet.app.OPEN_CHAT"
    private const val EXTRA_CHAT_ID = "chatId"
    private const val EXTRA_ACCOUNT_ID = "accountId"

    data class OpenChat(val accountId: Long, val chatId: Long)

    private val _pending = MutableStateFlow<OpenChat?>(null)
    val pending: StateFlow<OpenChat?> = _pending.asStateFlow()

    /** One file another app handed over; [mime] is the type the intent declared for all of them. */
    data class SharedItem(val uri: Uri, val mime: String?)

    /**
     * What arrived with ACTION_SEND or ACTION_SEND_MULTIPLE, the original's `SharedPayload`.
     * [take] answers true once: a chat screen composed again must not send it twice.
     */
    data class Share(val text: String?, val items: List<SharedItem>) {
        private val taken = AtomicBoolean(false)

        fun take(): Boolean = taken.compareAndSet(false, true)
    }

    private val _share = MutableStateFlow<Share?>(null)
    val share: StateFlow<Share?> = _share.asStateFlow()

    private val _link = MutableStateFlow<String?>(null)

    /** A `max.ru`, `komet://` or `max://` address opened from outside the app. */
    val link: StateFlow<String?> = _link.asStateFlow()

    fun chatIntent(context: Context, accountId: Long, chatId: Long): Intent =
        Intent(context, KometActivity::class.java)
            .setAction(ACTION_OPEN_CHAT)
            .putExtra(EXTRA_CHAT_ID, chatId)
            .putExtra(EXTRA_ACCOUNT_ID, accountId)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)

    fun accept(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND || intent?.action == Intent.ACTION_SEND_MULTIPLE) {
            acceptShare(intent)
            return
        }
        if (intent?.action == Intent.ACTION_VIEW && intent.hasExtra(EXTRA_CHAT_ID)) intent.action = ACTION_OPEN_CHAT
        if (intent?.action == Intent.ACTION_VIEW) {
            intent.dataString?.let { _link.value = it }
            intent.action = null
            return
        }
        if (intent?.action != ACTION_OPEN_CHAT) return
        if (!intent.hasExtra(EXTRA_CHAT_ID)) return
        _pending.value = OpenChat(
            accountId = intent.getLongExtra(EXTRA_ACCOUNT_ID, 0L),
            chatId = intent.getLongExtra(EXTRA_CHAT_ID, 0L),
        )
        intent.action = null
    }

    fun consume(request: OpenChat) {
        _pending.compareAndSet(request, null)
    }

    fun consumeLink(link: String) {
        _link.compareAndSet(link, null)
    }

    fun consumeShare(share: Share) {
        _share.compareAndSet(share, null)
    }

    private fun acceptShare(intent: Intent) {
        val uris = if (intent.action == Intent.ACTION_SEND_MULTIPLE) {
            IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
        } else {
            listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
        }
        val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.trim()?.ifEmpty { null }
        intent.action = null
        val shared = uris.filter(::isForeignContent)
        if (shared.isEmpty() && text == null) return
        _share.value = Share(text, shared.map { SharedItem(it, intent.type) })
    }

    /**
     * Only another app's content is taken: Komet reads a shared address with its own rights, so
     * a `file://` path or one of its own providers (the decrypted copies of downloads among them)
     * would let any app have Komet's private files sent into a chat. The system reads an
     * authority past a `user@` prefix, so the comparison does too.
     */
    internal fun isForeignContent(uri: Uri): Boolean {
        if (uri.scheme != ContentResolver.SCHEME_CONTENT) return false
        val authority = uri.authority?.substringAfterLast('@') ?: return false
        return authority != BuildConfig.APPLICATION_ID && !authority.startsWith("${BuildConfig.APPLICATION_ID}.")
    }
}
