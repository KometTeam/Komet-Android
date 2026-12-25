package pw.komet.app.data.chats

/**
 * Which reactions a chat accepts, the original's `ChatReactionSettings`: off altogether, or on
 * with at most [count] different ones per message and [reactionIds] either the only ones
 * allowed ([included]) or the ones forbidden. Emoji are compared without the variation
 * selector, as the server and the catalog do not always agree on it.
 */
data class ChatReactionSettings(
    val isActive: Boolean,
    val count: Int,
    val included: Boolean,
    val reactionIds: List<String>,
) {
    val restricted: Boolean get() = included || reactionIds.isNotEmpty()

    /**
     * The original's `filterFor`: whether [emoji] may be added to a message that already carries
     * [present] (others' reactions — see [presentWithoutMine]). Off allows nothing; a listed emoji
     * is allowed only when the list is of allowed ones; and once a message holds [count]
     * different reactions, only those may be added again.
     */
    fun allowsOn(emoji: String, present: Collection<String>): Boolean {
        if (!isActive) return false
        val key = normalize(emoji)
        if ((key in reactionIds.mapTo(HashSet(), ::normalize)) != included) return false
        val onMessage = present.mapTo(HashSet(), ::normalize)
        return onMessage.size < count || key in onMessage
    }

    fun allowedOf(catalog: List<String>): Set<String> {
        val listed = reactionIds.mapTo(HashSet(), ::normalize)
        return catalog.filterTo(LinkedHashSet()) { (normalize(it) in listed) == included }
    }

    companion object {
        const val MAX_COUNT = 8

        /** The server's `default-reactions-settings`: on, eight, nothing forbidden. */
        val DEFAULT = ChatReactionSettings(isActive = true, count = MAX_COUNT, included = false, reactionIds = emptyList())
        val OFF = DEFAULT.copy(isActive = false)

        fun normalize(emoji: String): String = emoji.replace("️", "")

        /** The reactions a message carries apart from the account's own one, when it alone put that one there. */
        fun presentWithoutMine(counters: List<Pair<String, Int>>, mine: String?): List<String> {
            val mineKey = mine?.let(::normalize)
            return counters.filter { (emoji, count) -> normalize(emoji) != mineKey || count > 1 }.map { it.first }
        }

        /** What is sent: the catalog minus [allowed], in the catalog's order. */
        fun forbiddenOf(catalog: List<String>, allowed: Set<String>): List<String> = catalog.filter { it !in allowed }
    }
}
