package pw.komet.app.data.webapp

import kotlinx.serialization.json.JsonElement
import pw.komet.app.core.database.KometDatabase
import pw.komet.app.core.database.put

/** Where a mini app opens: the signed address and the bot it belongs to. */
data class WebAppLaunch(val url: String, val botId: Long, val queryId: String?)

/** The number the account let a bot have, with the server's signature over it. */
data class WebAppPhone(val phone: String, val hash: String, val authDate: Long)

class WebAppUnavailable : Exception()

/**
 * The original's `WebAppModule`: WEB_APP_INIT_DATA (160) gives the signed address a bot's mini
 * app opens at, PHONE_WEBAPP_SHARE (106) the account's number for it — only ever after the user
 * says so. The ids of the apps opened from settings and of the money bot come with LOGIN's
 * `config.server` and are kept in `sync_state`, the known ones standing in until they do.
 */
class WebAppRepository(
    private val accountId: Long,
    private val database: KometDatabase,
    private val source: WebAppSource,
) {
    val storage = WebAppStorage(accountId, database)

    suspend fun launch(botId: Long, startParam: String? = null, chatId: Long? = null): WebAppLaunch =
        source.launch(botId, startParam?.takeIf { it.isNotBlank() }, chatId)

    suspend fun requestPhone(botId: Long): WebAppPhone = source.phone(botId)

    suspend fun entryAppId(app: EntryApp): Long =
        database.syncState().value(accountId, app.syncKey)?.toLongOrNull() ?: app.knownBotId

    suspend fun moneyBotId(): Long =
        database.syncState().value(accountId, MiniApps.MONEY_SYNC_KEY)?.toLongOrNull() ?: MiniApps.MONEY_KNOWN_BOT_ID

    suspend fun applyServerConfig(server: Map<String, JsonElement>) {
        if (server.isEmpty()) return
        MiniApps.entryAppIds(server).forEach { (app, id) -> database.syncState().put(accountId, app.syncKey, id.toString()) }
        MiniApps.moneyBotId(server)?.let { database.syncState().put(accountId, MiniApps.MONEY_SYNC_KEY, it.toString()) }
    }
}
