package pw.komet.app.data.chats

import pw.komet.app.backend.protocol.ChatPayload
import pw.komet.app.backend.protocol.intValue

data class BotDialog(
    val id: Long,
    val suspended: Boolean,
    private val hasHistory: Boolean,
    private val active: Boolean,
    private val restrictions: Int,
) {
    val needsStart = suspended || !hasHistory
    val canStop = active && !needsStart && restrictions and CANNOT_STOP_BOT == 0
    val canDelete = restrictions and CANNOT_DELETE_CHAT == 0
    val canStopAndDelete = canStop && canDelete

    companion object {
        private const val CANNOT_STOP_BOT = 128
        private const val CANNOT_DELETE_CHAT = 1024

        internal fun from(chat: ChatPayload, accountId: Long, knownBot: (Long) -> Boolean?): BotDialog? {
            val chatId = chat.resolvedIdOrNull ?: return null
            if (chat.type != "DIALOG" || chatId <= 0L || accountId <= 0L) return null
            val botId = chatId xor accountId
            if (botId <= 0L || knownBot(botId) != true) return null
            val peer = ChatListParser.otherParticipant(chat.participantMarks(), accountId)
            if (peer != null && peer != botId) return null
            return BotDialog(
                id = botId,
                suspended = chat.isSuspended,
                hasHistory = chat.lastMessage != null,
                active = chat.status == null || chat.status == "ACTIVE",
                restrictions = chat.restrictions.intValue() ?: 0,
            )
        }
    }
}
