package pw.komet.app.data.animoji

import kolibri.sdk.ReactionCatalog
import pw.komet.app.backend.sdk.SdkCalls

interface AnimojiSource {
    suspend fun catalog(): List<Animoji>
    suspend fun reactions(): List<Animoji>
}

class SdkAnimoji(private val sdk: SdkCalls) : AnimojiSource {
    override suspend fun reactions(): List<Animoji> = reactionAssets(sdk.run { messagesReactionCatalog() })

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

internal fun reactionAssets(catalog: ReactionCatalog): List<Animoji> = catalog.reactions.mapNotNull { item ->
    val id = item.assetId.toLongOrNull()?.takeIf { it != 0L } ?: return@mapNotNull null
    if (item.reactionId.isBlank()) return@mapNotNull null
    Animoji(id, item.reactionId, item.iconUrl, item.lottieUrl, item.lottiePlayUrl)
}.distinctBy(Animoji::id)
