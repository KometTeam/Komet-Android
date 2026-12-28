package pw.komet.app.data.media

import pw.komet.app.backend.sdk.SdkRuntime
import kotlinx.coroutines.CancellationException
import pw.komet.app.backend.sdk.SdkCalls

/** FILE_DOWNLOAD (88): the signed address of a message's file; failures are thrown. */
fun interface FileAddressSource {
    suspend fun url(chatId: Long, messageId: Long, fileId: Long, postId: Long?): String?
}

/** The same through the SDK, which asks without downloading. */
class SdkFileAddress(private val sdk: SdkCalls) : FileAddressSource {
    override suspend fun url(chatId: Long, messageId: Long, fileId: Long, postId: Long?): String =
        sdk.run {
            if (postId == null) messagesFileAddress(chatId, messageId, fileId)
            else messagesCommentFileAddress(chatId, postId, messageId, fileId)
        }.url
}

/**
 * A file's address is not in the message, it is handed out on request and only for a message
 * the server knows — a local id resolves to nothing.
 */
object FileAddress {
    @Volatile
    var source: FileAddressSource = SdkFileAddress(SdkRuntime.calls)

    suspend fun url(chatId: Long, messageId: Long, fileId: Long, postId: Long? = null): String? {
        if (fileId == 0L || messageId <= 0L || postId != null && postId <= 0L) return null
        return try {
            source.url(chatId, messageId, fileId, postId)?.ifEmpty { null }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            null
        }
    }
}
