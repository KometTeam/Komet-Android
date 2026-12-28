package pw.komet.app.frontend.chats.search

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import pw.komet.app.backend.protocol.ContactPayload
import pw.komet.app.backend.protocol.SearchResultPayload
import pw.komet.app.backend.session.AccountSession
import pw.komet.app.data.chats.ChatMeta
import pw.komet.app.data.chats.ChatPreview
import pw.komet.app.data.chats.MessagePreview
import pw.komet.app.data.contacts.ContactEntry

data class PhoneSearchHit(
    val id: Long,
    val name: String,
    val avatarUrl: String?,
    val phone: String,
)

data class PublicChatSearchHit(
    val id: Long,
    val type: String,
    val title: String,
    val avatarUrl: String?,
    val subtitle: String?,
)

data class SearchResults(
    val phone: PhoneSearchHit?,
    val contacts: List<ContactEntry>,
    val chats: List<ChatPreview>,
    val publicChats: List<PublicChatSearchHit>,
) {
    val isEmpty: Boolean
        get() = phone == null && contacts.isEmpty() && chats.isEmpty() && publicChats.isEmpty()

    companion object {
        val Empty = SearchResults(null, emptyList(), emptyList(), emptyList())
    }
}

class SearchService(
    private val account: AccountSession,
    private val source: SearchSource = account.searchSource,
) {
    suspend fun search(query: String, online: Boolean, savedMessagesTitle: String): SearchResults {
        val term = query.trim()
        if (term.isEmpty()) return SearchResults.Empty

        val (localContacts, localChats) = withContext(Dispatchers.Default) {
            val contacts = account.contacts.addressBook.value.filter {
                it.name.contains(term, ignoreCase = true) || it.phone.contains(term)
            }
            contacts to account.chats.searchLocal(term, savedMessagesTitle).map { chat ->
                if (account.crypto.isEnabled(chat.id) || account.crypto.e2ee.isEncryptedText(account.chats.lastMessageOf(chat.id)?.text)) {
                    chat.copy(preview = MessagePreview.Empty)
                } else chat
            }
        }
        if (!online) {
            return SearchResults(null, localContacts, localChats, emptyList())
        }

        return coroutineScope {
            val public = async { searchPublic(term) }
            val phone = phoneCandidate(term)?.let { normalized ->
                async { searchPhone(normalized) }
            }
            val localIds = localChats.mapTo(HashSet()) { it.id }
            val publicResults = public.await().filter { it.id !in localIds }
            publicResults.forEach {
                account.chats.rememberSearchChat(it.id, it.type, it.title, it.avatarUrl)
            }
            SearchResults(
                phone = phone?.await(),
                contacts = localContacts,
                chats = localChats,
                publicChats = publicResults,
            )
        }
    }

    suspend fun messages(query: String, cursor: String?): GlobalMessagePage = withContext(Dispatchers.Default) {
        source.messages(query, cursor).visible(account.crypto.encryptedChats.value, account.crypto.e2ee::isEncryptedText)
    }

    private suspend fun searchPublic(query: String): List<PublicChatSearchHit> = try {
        withContext(Dispatchers.Default) {
            parsePublicSearch(source.public(query).result).map { hit ->
                if (account.crypto.isEnabled(hit.id) || account.crypto.e2ee.isEncryptedText(hit.subtitle)) hit.copy(subtitle = null) else hit
            }
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        emptyList()
    }

    private suspend fun searchPhone(phone: String): PhoneSearchHit? = try {
        parsePhoneSearch(source.phone(phone), phone)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

}

internal fun searchChatPreview(
    chatId: Long,
    local: ChatPreview?,
    public: PublicChatSearchHit? = null,
    meta: () -> ChatMeta?,
): ChatPreview {
    if (chatId == 0L) return ChatPreview(id = chatId, title = null, isSavedMessages = true)
    if (local != null) return local
    val fallback = meta()
    return ChatPreview(
        id = chatId,
        title = fallback?.title ?: public?.title?.ifEmpty { null },
        avatarUrl = fallback?.avatarUrl ?: public?.avatarUrl,
        isVerified = fallback?.verified == true,
    )
}

internal fun phoneCandidate(query: String): String? {
    if (!query.matches(Regex("^[+\\d\\s\\-()]+$"))) return null
    val digits = query.filter(Char::isDigit)
    if (digits.length < 5) return null
    return "+$digits"
}

internal fun parsePublicSearch(result: List<SearchResultPayload>): List<PublicChatSearchHit> {
    return buildList {
        for (item in result) {
            val chat = item.chat ?: continue
            val id = chat.resolvedId
            if (id == 0L) continue
            val link = chat.link.orEmpty().trim().replace(Regex("^(?:https?://)?(?:www\\.)?max\\.ru/", RegexOption.IGNORE_CASE), "").trimEnd('/')
            val lastText = chat.lastMessage?.text
            add(
                PublicChatSearchHit(
                    id = id,
                    type = chat.type.orEmpty().ifEmpty { "CHAT" },
                    title = chat.title.orEmpty(),
                    avatarUrl = chat.baseIconUrl?.ifEmpty { null },
                    subtitle = if (link.isNotEmpty()) "@$link" else lastText?.ifEmpty { null },
                ),
            )
        }
    }
}

internal fun parsePhoneSearch(contact: ContactPayload?, fallbackPhone: String): PhoneSearchHit? {
    contact ?: return null
    val id = contact.resolvedId
    if (id == 0L) return null
    val phone = contact.resolvedPhone.takeIf { it > 0 }?.let { "+$it" } ?: fallbackPhone
    return PhoneSearchHit(
        id = id,
        name = contactName(contact) ?: "User #$id",
        avatarUrl = contact.baseUrl?.ifEmpty { null },
        phone = phone,
    )
}

private fun contactName(contact: ContactPayload): String? =
    (contact.names.firstOrNull { it.type == "ONEME" } ?: contact.names.firstOrNull())?.fullName()
