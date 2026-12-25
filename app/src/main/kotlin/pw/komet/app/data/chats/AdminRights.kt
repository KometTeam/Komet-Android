package pw.komet.app.data.chats

/** One right an admin may hold, the original's `AdminRight`: the bits it sets in `permissions`. */
enum class AdminRight(val mask: Int) {
    EditInfo(8),
    CreatePosts(32 or 256),
    EditPosts(512),
    DeletePosts(1024),
    DeleteMessages(1),
    PinMessages(16),
    ManageFollowers(2 or 128),
    ManageMembers(2),
    EditLink(128),
    ViewStats(2048),
    ManageAdmins(4),
}

/**
 * An admin's `permissions` bits, the original's `AdminRights`. A group admin always carries two
 * bits no switch shows (32 | 64), which is what appointing one sends; a right is held only when
 * every bit of its mask is.
 */
@JvmInline
value class AdminRights(val bits: Int) {
    fun has(right: AdminRight): Boolean = bits and right.mask == right.mask

    fun with(right: AdminRight, enabled: Boolean): AdminRights =
        AdminRights(if (enabled) bits or right.mask else bits and right.mask.inv())

    /** No right of the switches [channel]'s screen shows is held, even in part. */
    fun isEmptyFor(channel: Boolean): Boolean = layoutOf(channel).flatten().all { bits and it.mask == 0 }

    companion object {
        const val OWNER_BITS = 4095
        private const val GROUP_BASE_BITS = 32 or 64

        /** The switches in the order the rights screen groups them. */
        fun layoutOf(channel: Boolean): List<List<AdminRight>> = if (channel) {
            listOf(
                listOf(AdminRight.EditInfo),
                listOf(AdminRight.CreatePosts, AdminRight.EditPosts, AdminRight.DeletePosts, AdminRight.PinMessages),
                listOf(AdminRight.ManageFollowers),
                listOf(AdminRight.ViewStats),
                listOf(AdminRight.ManageAdmins),
            )
        } else {
            listOf(
                listOf(AdminRight.EditInfo),
                listOf(AdminRight.DeleteMessages, AdminRight.PinMessages),
                listOf(AdminRight.ManageMembers, AdminRight.EditLink),
                listOf(AdminRight.ManageAdmins),
            )
        }

        /** What a new admin is offered: everything in a channel, all but links and admins in a group. */
        fun appointDefaults(channel: Boolean): AdminRights = if (channel) {
            AdminRights(layoutOf(true).flatten().fold(0) { bits, right -> bits or right.mask })
        } else {
            AdminRights(
                listOf(AdminRight.EditInfo, AdminRight.DeleteMessages, AdminRight.PinMessages, AdminRight.ManageMembers)
                    .fold(GROUP_BASE_BITS) { bits, right -> bits or right.mask },
            )
        }
    }
}

/**
 * What a group's plain members may do, the original's `MemberPermission`: each is a chat option,
 * some phrased as a ban (`inverted`), so "allowed" is the option's value unless it is inverted.
 */
enum class MemberPermission(val option: String, private val inverted: Boolean = false) {
    EditInfo("ONLY_OWNER_CAN_CHANGE_ICON_TITLE", inverted = true),
    AddMembers("ONLY_ADMIN_CAN_ADD_MEMBER", inverted = true),
    PinMessages("ALL_CAN_PIN_MESSAGE"),
    InviteByLink("MEMBERS_CAN_SEE_PRIVATE_LINK"),
    Call("ONLY_ADMIN_CAN_CALL", inverted = true);

    fun allowedIn(options: Set<String>): Boolean = (option in options) != inverted

    fun optionFor(allowed: Boolean): Map<String, Boolean> = mapOf(option to (allowed != inverted))
}

/**
 * What a chat forbids everyone, each a plain chat option. A group has only [ForwardDisabled], and
 * only its owner sets it; [ConfirmBeforeSend] is a channel's. Deviation: the Flutter original also
 * offers MESSAGE_COPY_NOT_ALLOWED and confirm-before-send in a group, which MAX 26.45.0 has not.
 */
enum class ChatRestriction(val option: String) {
    ForwardDisabled("DISABLE_FORWARD"),
    ConfirmBeforeSend("CONFIRM_BEFORE_SEND"),
    ;

    companion object {
        val group = listOf(ForwardDisabled)
    }
}
