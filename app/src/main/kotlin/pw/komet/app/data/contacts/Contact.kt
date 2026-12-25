package pw.komet.app.data.contacts

/** Last known presence of a peer: 1 = online, 2/3 = recently, [seen] in seconds. */
data class ContactPresence(val status: Int, val seen: Long)

data class ContactRef(
    val name: String,
    val verified: Boolean,
    val avatarUrl: String?,
)

data class ContactEntry(
    val id: Long,
    val name: String,
    val phone: String,
    val seenRecently: Boolean = false,
    val isVerified: Boolean = false,
    val avatarUrl: String? = null,
)
