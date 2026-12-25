package pw.komet.app.data.contacts

/**
 * The original's `contactMatchesQuery`: the name holds what is typed, ignoring case, or — once
 * three digits are typed — the phone holds those digits, whatever else was typed around them.
 */
object ContactSearch {
    private const val MIN_DIGITS = 3

    fun matches(query: String, name: String, phone: String): Boolean {
        val needle = query.trim().lowercase()
        return matches(needle, needle.filter(Char::isDigit), name, phone)
    }

    fun filter(contacts: List<ContactEntry>, query: String): List<ContactEntry> {
        val needle = query.trim().lowercase()
        if (needle.isEmpty()) return contacts
        val digits = needle.filter(Char::isDigit)
        return contacts.filter { matches(needle, digits, it.name, it.phone) }
    }

    private fun matches(needle: String, digits: String, name: String, phone: String): Boolean =
        needle.isEmpty() || needle in name.lowercase() ||
            (digits.length >= MIN_DIGITS && digits in phone.filter(Char::isDigit))
}
