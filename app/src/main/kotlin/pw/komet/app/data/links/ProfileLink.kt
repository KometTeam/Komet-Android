package pw.komet.app.data.links

import java.net.URI

/**
 * The original's `profileLinkOf`: a public name — with or without its `@` — becomes its
 * `https://max.ru/<name>` address, a full address is kept if it names a path, and anything
 * empty is no link at all.
 */
object ProfileLink {
    private const val HOST = "https://max.ru"

    fun of(raw: String?): String? {
        val link = raw?.trim().orEmpty()
        if (link.isEmpty()) return null
        if ("://" !in link) {
            val name = link.removePrefix("@")
            return if (name.isEmpty()) null else "$HOST/$name"
        }
        val path = runCatching { URI(link).path }.getOrNull().orEmpty().replace("/", "")
        return if (path.isEmpty()) null else link
    }
}
