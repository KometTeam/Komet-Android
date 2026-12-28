package pw.komet.app.data.chats

import kolibri.sdk.DraftAttachment
import kolibri.sdk.DraftReply
import kolibri.sdk.Ksdk
import kolibri.sdk.MessageDraft
import kolibri.sdk.Operation
import kolibri.sdk.SendCancel
import kolibri.sdk.SendReceipt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import pw.komet.app.backend.ApiError
import pw.komet.app.backend.ApiException
import pw.komet.app.backend.protocol.ContentMessagePayload
import pw.komet.app.backend.sdk.SdkCalls
import pw.komet.app.backend.sdk.SdkDraft
import pw.komet.app.backend.sdk.SdkWire
import pw.komet.app.data.media.PendingAttachment
import pw.komet.app.data.media.PendingAttachmentKind
import pw.komet.app.data.media.PreparedUpload
import pw.komet.app.data.media.UploadPreparation
import pw.komet.app.data.media.VoiceWave
import kotlin.math.abs

/**
 * A queued message through the SDK: one [MessageDraft] for every kind, the reply with it, which
 * puts the files up and sends in one operation. Photos are prepared as for the CDN first
 * ([preparation]). A cancel stops it through the SDK's own `cancelSend`, which either keeps the
 * message from going out or says MSG_SEND has already gone. The SDK wants a positive client id,
 * so the queue's negative one is turned. A story reply is its own operation and takes no reply.
 */
class SdkOutboxDelivery(
    private val sdk: SdkCalls,
    private val preparation: UploadPreparation,
) : OutboxDelivery {
    override suspend fun deliver(
        message: OutboxMessage,
        attachments: List<PendingAttachment>,
        onProgress: (List<Float>) -> Unit,
        gate: SendGate,
    ): ContentMessagePayload {
        val files = attachments.filter { !it.kind.isNamed }
        val prepared = files.map { preparation.prepare(it) }
        try {
            val paths = files.zip(prepared).associate { (attachment, upload) -> attachment to upload.file.absolutePath }
            val storyReply = attachments.singleOrNull()?.takeIf { it.kind == PendingAttachmentKind.STORY_REPLY }
            if (storyReply != null && message.replyToId != null) throw ApiException(ApiError.Rejected("reply_unsupported"))
            val draft = if (storyReply == null) draft(message, attachments, paths) else null
            val receipt = sdk.run(
                operation = {
                    gate.stopWith(create = {
                        if (storyReply != null) {
                            messagesSendStoryReply(storyReply.contactId, storyReply.storyId, abs(message.cid), message.text)
                        } else {
                            messagesSendDraft(Ksdk.SEND_TARGET_CHAT, message.chatId, abs(message.cid), requireNotNull(draft))
                        }
                    }, stop = { it.stopBeforeSend() })
                },
                watch = if (files.isEmpty()) null else { operation -> reportSendProgress(operation, files.size, onProgress) },
            )
            return try {
                SdkWire.message(receipt.message)
            } catch (e: ApiException) {
                throw ApiException(e.error, unknownDelivery = true)
            }
        } finally {
            prepared.filter(PreparedUpload::temporary).forEach { it.file.delete() }
        }
    }

    private fun draft(message: OutboxMessage, attachments: List<PendingAttachment>, paths: Map<PendingAttachment, String>) = MessageDraft(
        text = message.text.takeIf { it.isNotEmpty() },
        elements = if (message.text.isEmpty()) emptyList() else SdkDraft.elements(message.text, message.elements),
        attachments = attachments.map { attachment -> attachment(attachment, paths[attachment]) },
        reply = message.replyToId?.let { DraftReply(message.chatId, it) },
    )

    private fun attachment(attachment: PendingAttachment, path: String?): DraftAttachment = when (attachment.kind) {
        PendingAttachmentKind.PHOTO -> DraftAttachment.photo(requireNotNull(path))
        PendingAttachmentKind.VIDEO -> DraftAttachment.video(requireNotNull(path))
        PendingAttachmentKind.FILE -> DraftAttachment.file(requireNotNull(path), attachment.name.takeIf { it.isNotBlank() })
        PendingAttachmentKind.VOICE -> DraftAttachment.voice(requireNotNull(path), attachment.durationMs, wave(attachment.wave))
        PendingAttachmentKind.VIDEO_NOTE -> DraftAttachment.videoMessage(requireNotNull(path), attachment.durationMs)
        PendingAttachmentKind.STICKER -> DraftAttachment.sticker(attachment.stickerId)
        PendingAttachmentKind.LOCATION -> DraftAttachment.location(attachment.latitude, attachment.longitude, attachment.zoom.takeIf { it > 0 })
        PendingAttachmentKind.CONTACT -> DraftAttachment.contact(contactId = attachment.contactId)
        PendingAttachmentKind.POLL -> DraftAttachment.poll(
            title = attachment.name,
            answers = attachment.pollAnswers,
            anonymous = attachment.pollSettings and Poll.ANONYMOUS != 0,
            multiple = attachment.pollSettings and Poll.MULTIPLE != 0,
            allowRevote = attachment.pollSettings and Poll.REVOTE != 0,
        )
        PendingAttachmentKind.STORY_REPLY -> throw ApiException(ApiError.Rejected("unsupported_attachment"))
    }

    private fun wave(bars: List<Int>): ByteArray = ByteArray(VoiceWave.BARS) { (bars.getOrNull(it) ?: 0).toByte() }
}

internal fun Operation<SendReceipt>.stopBeforeSend(): Boolean =
    runCatching { cancelSend() == SendCancel.BEFORE_SEND }.getOrDefault(false)

internal suspend fun CoroutineScope.reportSendProgress(
    operation: Operation<SendReceipt>,
    count: Int,
    onProgress: (List<Float>) -> Unit,
) {
    while (isActive && !operation.isDone()) {
        val (sent, total) = runCatching { operation.progress() }.getOrNull() ?: return
        if (total != null && total > 0) onProgress(List(count) { (sent.toFloat() / total).coerceIn(0f, 1f) })
        delay(PROGRESS_MILLIS)
    }
}

private const val PROGRESS_MILLIS = 100L
