package pw.komet.app.data.contacts

data class ContactPhoto(val url: String, val id: Long? = null)

data class ContactPhotoPage(val items: List<ContactPhoto>, val total: Long? = null)

internal data class ContactPhotoHistory(
    val items: List<ContactPhoto> = emptyList(),
    val nextOffset: Int? = 0,
    private val totalHint: Long = 0,
    /** Addresses found to show the current avatar, when the server named no photo ids to tell. */
    val copies: Set<String> = emptySet(),
) {
    fun withCopy(url: String) = copy(copies = copies + url)

    fun append(page: ContactPhotoPage): ContactPhotoHistory {
        val offset = nextOffset ?: return this
        val urls = items.mapTo(mutableSetOf()) { it.url }
        val ids = items.mapNotNullTo(mutableSetOf()) { it.id }
        val fresh = page.items.filter { photo ->
            photo.url.isNotBlank() && urls.add(photo.url) && (photo.id == null || ids.add(photo.id))
        }
        val next = offset.toLong() + page.items.size
        val hint = maxOf(totalHint, page.total ?: 0L)
        val merged = items + fresh
        return ContactPhotoHistory(
            items = merged,
            nextOffset = next.takeIf {
                fresh.isNotEmpty() && it <= Int.MAX_VALUE && (merged.size > 1 || it < hint)
            }?.toInt(),
            totalHint = hint,
            copies = copies,
        )
    }

    fun shouldLoad(page: Int, gallerySize: Int): Boolean {
        val offset = nextOffset ?: return false
        val prefetch = if (offset < totalHint || items.size >= 50) 3 else 1
        return page >= gallerySize - prefetch
    }

    fun gallery(avatar: ContactPhoto, thumbnailUrl: String): List<ContactPhoto> {
        if (items.size <= 1) return emptyList()
        return listOf(avatar) + items.filterNot {
            it.url == avatar.url || it.url == thumbnailUrl || it.url in copies ||
                (avatar.id != null && it.id == avatar.id)
        }
    }
}
