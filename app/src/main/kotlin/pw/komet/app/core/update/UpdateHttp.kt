package pw.komet.app.core.update

import java.net.HttpURLConnection
import java.net.URL

internal inline fun <T> withUpdateResponse(
    channel: UpdateChannel,
    url: String,
    timeoutMillis: Int,
    userAgent: String,
    accept: String? = null,
    read: (HttpURLConnection) -> T,
): T {
    val github = channel == UpdateChannel.Beta
    if (github) require(url == GitHubUpdates.RELEASES || GitHubUpdates.isReleaseAsset(url))
    var address = URL(url)
    repeat(6) {
        val connection = address.openConnection() as HttpURLConnection
        try {
            connection.instanceFollowRedirects = !github
            connection.connectTimeout = timeoutMillis
            connection.readTimeout = timeoutMillis
            connection.setRequestProperty("User-Agent", userAgent)
            if (accept != null) {
                connection.setRequestProperty("Accept", accept)
                connection.setRequestProperty("Cache-Control", "no-cache")
                connection.useCaches = false
            }
            val status = connection.responseCode
            if (status == HttpURLConnection.HTTP_OK) return read(connection)
            check(github && url != GitHubUpdates.RELEASES && status in listOf(301, 302, 303, 307, 308)) { "HTTP $status" }
            address = URL(address, checkNotNull(connection.getHeaderField("Location")))
            check(GitHubUpdates.isAssetRedirect(address.toString()))
        } finally {
            connection.disconnect()
        }
    }
    error("Too many redirects")
}
