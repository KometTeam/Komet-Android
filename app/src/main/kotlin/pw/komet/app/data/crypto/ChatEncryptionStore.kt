package pw.komet.app.data.crypto

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import pw.komet.app.core.database.ChatSettingsEntity
import pw.komet.app.core.database.KometDatabase

/**
 * Which chats are encrypted and with what password. The password is wrapped by
 * [SecretStorage] before it reaches the database, so the row alone is not enough to read
 * the chat, and it is dropped together with the account.
 */
internal class ChatEncryptionStore(
    private val accountId: Long,
    database: KometDatabase,
    private val secrets: SecretStorage,
) {
    private val dao = database.chatSettings()
    private val enabled = MutableStateFlow<Set<Long>>(emptySet())

    val encryptedChats: StateFlow<Set<Long>> = enabled.asStateFlow()

    suspend fun hydrate() {
        enabled.value = dao.all(accountId)
            .filter { it.encryptionState == ENABLED }
            .mapTo(mutableSetOf()) { it.chatId }
    }

    fun isEnabled(chatId: Long): Boolean = chatId in enabled.value

    suspend fun password(chatId: Long): String? =
        dao.settings(accountId, chatId)?.encryptionKey?.let(secrets::unwrap)

    /** An empty [password] forgets the stored one, as the original's key field does. */
    suspend fun save(chatId: Long, password: String, on: Boolean) {
        val current = dao.settings(accountId, chatId)
        dao.upsert(
            ChatSettingsEntity(
                accountId = accountId,
                chatId = chatId,
                wallpaper = current?.wallpaper,
                encryptionState = if (on) ENABLED else null,
                encryptionKey = password.takeIf { it.isNotEmpty() }?.let(secrets::wrap),
                confirmBeforeSend = current?.confirmBeforeSend ?: false,
            ),
        )
        enabled.value = if (on) enabled.value + chatId else enabled.value - chatId
    }

    private companion object {
        const val ENABLED = "ENABLED"
    }
}
