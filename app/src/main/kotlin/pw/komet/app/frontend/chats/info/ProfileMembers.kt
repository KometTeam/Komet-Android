package pw.komet.app.frontend.chats.info

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import pw.komet.app.backend.session.AccountSession
import pw.komet.app.data.chats.ChatMember

/**
 * A group's members for the profile's "Members" tab, walked with CHAT_MEMBERS (59) 50 at a time
 * as the list nears its end — the original's `MembersPager`. CHAT_INFO names only the first
 * hundred, which is why a big group used to end its list there.
 */
@Stable
class GroupMembersState(private val chatId: Long, private val account: AccountSession) {
    val members = mutableStateListOf<ChatMemberInfo>()
    var loading by mutableStateOf(false)
        private set
    var reachedEnd by mutableStateOf(false)
        private set
    private var marker: String? = null

    suspend fun loadMore() {
        if (loading || reachedEnd) return
        loading = true
        val page = account.members.page(chatId, marker)
        loading = false
        if (page == null) return
        val chat = account.chats.payloadOf(chatId)
        val owner = chat?.resolvedOwner ?: 0L
        val admins = chat?.adminIds().orEmpty()
        val known = members.mapTo(HashSet()) { it.profile.id }
        val fresh = page.members.filter { known.add(it.id) }.map { it.toInfo(owner, admins) }
        members.addAll(fresh)
        if (fresh.isEmpty() || page.marker == marker) reachedEnd = true
        marker = page.marker
    }

    /** Re-marks who owns and administers the chat after a change, without paging again. */
    fun relabel(owner: Long, admins: Set<Long>) {
        members.indices.forEach { index ->
            val member = members[index]
            members[index] = member.copy(owner = member.profile.id == owner, admin = member.profile.id in admins)
        }
    }

    suspend fun reload() {
        members.clear()
        marker = null
        reachedEnd = false
        loadMore()
    }

    private fun ChatMember.toInfo(owner: Long, admins: Set<Long>) = ChatMemberInfo(
        profile = ContactProfileInfo(
            id = id,
            name = name,
            realName = null,
            avatarUrl = avatarUrl,
            phone = null,
            bio = null,
            link = null,
            verified = verified,
            bot = false,
            deleted = false,
            saved = isContact,
            presenceStatus = presenceStatus,
            seenTime = seenTime,
        ),
        owner = id == owner,
        admin = id in admins,
    )
}
