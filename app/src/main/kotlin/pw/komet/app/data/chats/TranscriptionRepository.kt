package pw.komet.app.data.chats

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import pw.komet.app.backend.Api
import pw.komet.app.backend.Opcode
import pw.komet.app.backend.protocol.ServerPush
import pw.komet.app.backend.protocol.intValue
import pw.komet.app.backend.protocol.longValue
import pw.komet.app.backend.sdk.SdkCalls
import pw.komet.app.core.coroutines.surviving
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentMap

/** Where a transcription stands, as the server numbers it (0 processing, 1 ready, 2 failed, 3 media not ready). */
enum class TranscriptionStatus {
    Requested,
    Processing,
    Ready,
    Failed,
    ;

    companion object {
        fun ofWire(value: Int?): TranscriptionStatus = when (value) {
            0 -> Processing
            1 -> Ready
            else -> Failed
        }

        fun ofSdk(value: String): TranscriptionStatus = when (value) {
            "processing" -> Processing
            "ready" -> Ready
            else -> Failed
        }
    }
}

/** A voice's or a round note's text; [expanded] is whether it is shown under the bubble. */
data class Transcript(val status: TranscriptionStatus, val text: String?, val expanded: Boolean)

/** The server's NOTIF_TRANSCRIPTION (293): `{chatId, messageId, mediaId, transcriptionStatus, transcription}`. */
data class TranscriptPush(val chatId: Long, val messageId: Long, val status: TranscriptionStatus, val text: String?) {
    companion object {
        fun of(payload: JsonObject): TranscriptPush? {
            val messageId = payload["messageId"].longValue()?.takeIf { it > 0 } ?: return null
            return TranscriptPush(
                chatId = payload["chatId"].longValue() ?: return null,
                messageId = messageId,
                status = TranscriptionStatus.ofWire(payload["transcriptionStatus"].intValue()),
                text = payload["transcription"]?.jsonPrimitive?.contentOrNull,
            )
        }
    }
}

fun interface TranscriptionSource {
    suspend fun transcribe(chatId: Long, messageId: Long, mediaId: Long): Pair<TranscriptionStatus, String?>
}

class SdkTranscriptionSource(private val sdk: SdkCalls) : TranscriptionSource {
    override suspend fun transcribe(chatId: Long, messageId: Long, mediaId: Long): Pair<TranscriptionStatus, String?> {
        val answer = sdk.run { messagesTranscribe(chatId, messageId, mediaId) }
        return TranscriptionStatus.ofSdk(answer.status) to answer.text
    }
}

/**
 * The text of voices and round notes, the original's `TranscriptionCache` with its request: a tap
 * asks the server (`messagesTranscribe`), which answers with the text or that it is still at work;
 * the text then comes as NOTIF_TRANSCRIPTION (293), and is asked for again every [recheckMillis]
 * in case the push is lost. Kept for the account's lifetime, in memory only, by the message the
 * media belongs to (a forward's source message).
 */
class TranscriptionRepository(
    private val scope: CoroutineScope,
    private val source: TranscriptionSource,
    private val recheckMillis: Long = RECHECK_MILLIS,
) {
    private val _items = MutableStateFlow<Map<String, Transcript>>(emptyMap())
    val items: StateFlow<Map<String, Transcript>> = _items.asStateFlow()
    private val running = ConcurrentHashMap<String, Job>()

    fun observePushes() {
        scope.launch {
            Api.pushes.filterIsInstance<ServerPush.Unsupported>().collect { push ->
                if (push.rawOpcode != Opcode.NOTIF_TRANSCRIPTION.wireValue) return@collect
                surviving("transcription push") { TranscriptPush.of(push.payload)?.let(::apply) }
            }
        }
    }

    fun apply(push: TranscriptPush) {
        val key = key(push.chatId, push.messageId)
        if (push.status != TranscriptionStatus.Processing) running.remove(key)?.cancel()
        _items.update { known ->
            known + (key to Transcript(push.status, push.text, known[key]?.expanded ?: false))
        }
    }

    /** Shows or hides the text, asking for it the first time (and again after a failure). */
    fun toggle(chatId: Long, messageId: Long, mediaId: Long) {
        if (messageId <= 0 || mediaId <= 0) return
        val key = key(chatId, messageId)
        val known = _items.value[key]
        when {
            known == null || known.status == TranscriptionStatus.Failed -> request(key, chatId, messageId, mediaId)
            known.status == TranscriptionStatus.Requested -> Unit
            else -> _items.update { it + (key to known.copy(expanded = !known.expanded)) }
        }
    }

    private fun request(key: String, chatId: Long, messageId: Long, mediaId: Long) {
        _items.update { it + (key to Transcript(TranscriptionStatus.Requested, null, expanded = true)) }
        running.remove(key)?.cancel()
        running[key] = scope.launch {
            try {
                repeat(RECHECKS) { attempt ->
                    if (attempt > 0) delay(recheckMillis)
                    Api.authorized.first { it }
                    val (status, text) = source.transcribe(chatId, messageId, mediaId)
                    set(key, status, text)
                    if (status != TranscriptionStatus.Processing) return@launch
                }
                set(key, TranscriptionStatus.Failed, null)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                set(key, TranscriptionStatus.Failed, null)
            } finally {
                coroutineContext[Job]?.let { (running as ConcurrentMap<String, Job>).remove(key, it) }
            }
        }
    }

    private fun set(key: String, status: TranscriptionStatus, text: String?) {
        _items.update { known ->
            val current = known[key]
            if (current?.status == TranscriptionStatus.Ready && status != TranscriptionStatus.Ready) return@update known
            known + (key to Transcript(status, text, current?.expanded ?: true))
        }
    }

    companion object {
        const val RECHECK_MILLIS = 10_000L
        private const val RECHECKS = 6

        fun key(chatId: Long, messageId: Long) = "$chatId:$messageId"
    }
}
