package pw.komet.app.data.media

import java.net.HttpURLConnection
import java.net.URL

/**
 * A connection for a web address the server or a peer named, or null for anything else: a
 * `file:` or `jar:` address from the wire made `URL.openConnection` answer a connection of
 * another kind, and the cast to [HttpURLConnection] threw outside every handler.
 */
internal fun openHttp(url: String): HttpURLConnection? = runCatching {
    val address = URL(url)
    if (address.protocol != "https" && address.protocol != "http") return null
    address.openConnection() as? HttpURLConnection
}.getOrNull()
