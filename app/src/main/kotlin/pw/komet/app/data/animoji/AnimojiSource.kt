package pw.komet.app.data.animoji

import pw.komet.app.backend.protocol.longValue
import pw.komet.app.backend.sdk.SdkCalls

/** The account's animoji in the server's order; failures are thrown. */
fun interface AnimojiSource {
    suspend fun catalog(): List<Animoji>
}

/** The same catalogue, read by the SDK in one call; an animoji with no emoji is left out. */
class SdkAnimoji(private val sdk: SdkCalls) : AnimojiSource {
    override suspend fun catalog(): List<Animoji> {
        val catalog = sdk.run { messagesAnimojiCatalog() }
        val byId = catalog.items.associateBy { it.id }
        return catalog.animojiIds.distinct().mapNotNull { id ->
            val item = byId[id] ?: return@mapNotNull null
            val number = id.toLongOrNull()?.takeIf { it != 0L } ?: return@mapNotNull null
            item.emoji.takeIf { it.isNotEmpty() }?.let { Animoji(number, it, item.iconUrl, item.lottieUrl, item.lottiePlayUrl) }
        }
    }
}
