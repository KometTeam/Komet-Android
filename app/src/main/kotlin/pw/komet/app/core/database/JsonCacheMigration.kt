package pw.komet.app.core.database

import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import pw.komet.app.backend.protocol.ChatFolderPayload
import pw.komet.app.backend.protocol.ProtocolJson
import pw.komet.app.core.storage.CachedChatsSnapshot
import pw.komet.app.core.storage.ChatCache
import pw.komet.app.data.chats.ChatEntityMapper
import pw.komet.app.data.contacts.ContactEntityMapper
import pw.komet.app.data.contacts.ContactRef

/**
 * One-shot import of the pre-Room file cache. Runs before the first online sync so a
 * cold offline start still shows what the previous version had saved; the files are
 * dropped afterwards whether or not anything was imported.
 */
class JsonCacheMigration(
    private val database: KometDatabase,
    private val cache: ChatCache,
) {
    suspend fun run(accountId: Long) {
        val chats = cache.loadChats(accountId)
        if (chats != null) importChats(accountId, chats)
        cache.loadContacts(accountId)?.let { importContacts(accountId, it) }
        cache.clearAccount(accountId)
    }

    private suspend fun importChats(accountId: Long, snapshot: CachedChatsSnapshot) {
        val entities = snapshot.chats.mapNotNull { chat ->
            ChatEntityMapper.toEntity(chat, accountId, snapshot.config[chat.resolvedId.toString()])
        }
        if (entities.isEmpty()) return
        val participants = snapshot.chats.flatMap { ChatEntityMapper.toParticipants(it, accountId) }
        database.chats().upsertWithParticipants(accountId, entities, participants)

        if (snapshot.folders.isNotEmpty()) {
            database.syncState().put(
                accountId,
                SyncKeys.FOLDERS,
                ProtocolJson.encodeToString(
                    ListSerializer(ChatFolderPayload.serializer()),
                    snapshot.folders,
                ),
            )
            database.syncState().put(
                accountId,
                SyncKeys.FOLDERS_ORDER,
                ProtocolJson.encodeToString(
                    ListSerializer(String.serializer()),
                    snapshot.foldersOrder,
                ),
            )
        }

        snapshot.chats.forEach { chat ->
            val chatId = chat.resolvedIdOrNull ?: return@forEach
            val messages = cache.loadMessages(accountId, chatId).orEmpty()
                .mapNotNull { ChatEntityMapper.toMessageEntity(it, accountId, chatId) }
            if (messages.isNotEmpty()) database.messages().upsert(messages)
        }
    }

    private suspend fun importContacts(
        accountId: Long,
        contacts: List<pw.komet.app.core.storage.CachedContactRef>,
    ) {
        val entities = contacts.map { contact ->
            ContactEntityMapper.fromRef(
                ref = ContactRef(contact.name, contact.verified, contact.avatarUrl),
                accountId = accountId,
                id = contact.id,
                saved = contact.saved,
            )
        }
        if (entities.isNotEmpty()) database.contacts().upsert(entities)
    }
}
