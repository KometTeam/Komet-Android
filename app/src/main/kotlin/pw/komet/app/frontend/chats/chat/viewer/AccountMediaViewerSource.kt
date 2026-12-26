package pw.komet.app.frontend.chats.chat.viewer

import pw.komet.app.backend.session.AccountSession
import pw.komet.app.data.crypto.Decryption
import pw.komet.app.data.media.VideoSources
import pw.komet.app.frontend.chats.chat.MediaAttach
import pw.komet.app.frontend.chats.info.SharedContentKind
import pw.komet.app.frontend.chats.info.SharedContentService

/**
 * The viewer's view of one account: CHAT_MEDIA (51) for the feed, VIDEO_PLAY (83) for the
 * addresses, the chat's key for captions — the feed carries them as the server stores them,
 * and a caption that cannot be read is shown as none rather than as ciphertext.
 */
class AccountMediaViewerSource(private val account: AccountSession) : MediaViewerSource {
    private val shared = SharedContentService(account)

    override fun newFeed(chatId: Long): MediaFeed = MediaFeed(
        resolveAnchor = { shared.resolveAnchor(chatId, null) },
        fetchPage = { anchor, initial -> shared.fetch(chatId, anchor, SharedContentKind.MEDIA, initial) },
    )

    override suspend fun videoSources(chatId: Long, messageId: String, media: MediaAttach): Map<String, String> =
        VideoSources.fetch(chatId, messageId, media.videoId, media.videoToken)

    override suspend fun caption(chatId: Long, raw: String?): String? {
        if (raw.isNullOrEmpty()) return null
        return when (val text = account.crypto.decrypt(chatId, raw)) {
            is Decryption.Text -> text.value
            Decryption.WrongKey, is Decryption.Ticket -> null
            Decryption.Plain -> raw
        }
    }

    override fun senderName(senderId: Long): String? = account.contacts.get(senderId)?.name
}
