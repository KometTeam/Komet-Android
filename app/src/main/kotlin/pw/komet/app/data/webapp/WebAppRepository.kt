package pw.komet.app.data.webapp

import kolibri.sdk.ConfigServerDelta
import kolibri.sdk.withDigitalIdDelta
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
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
    val callbacks = WebAppCallbacks(accountId, source)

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

    private val configLock = Mutex()
    private var generation: String? = null
    private var beforeLogin: Pair<String, ConfigServerDelta>? = null
    private val config = MutableStateFlow(DIGITAL_ID_DEFAULTS)
    val digitalIdConfig: StateFlow<ConfigServerDelta> = config.asStateFlow()

    @Volatile
    private var digitalId = DIGITAL_ID_DEFAULTS

    fun digitalIdLaunch(): DigitalIdLaunch = MiniApps.digitalIdLaunch(digitalId)

    internal suspend fun hydrate() = configLock.withLock {
        if (generation != null) return@withLock
        val saved = database.syncState().value(accountId, DIGITAL_ID_KEY) ?: return@withLock
        val server = try {
            Json.decodeFromString(ConfigServerDelta.serializer(), saved)
        } catch (_: IllegalArgumentException) {
            return@withLock
        }
        publish(DIGITAL_ID_DEFAULTS.merge(server))
    }

    internal suspend fun awaitLogin() = configLock.withLock {
        generation = null
        beforeLogin = null
    }

    internal suspend fun applyLogin(generation: String, server: ConfigServerDelta?) = configLock.withLock {
        if (generation.toULongOrNull() == null || this.generation == generation) return@withLock
        this.generation = generation
        val snapshot = server?.let { DIGITAL_ID_DEFAULTS.merge(it) } ?: DIGITAL_ID_DEFAULTS
        val early = beforeLogin?.takeIf { it.first == generation }?.second
        beforeLogin = null
        store(if (early == null) snapshot else snapshot.merge(early))
    }

    internal suspend fun applyDelta(generation: String, delta: ConfigServerDelta) = configLock.withLock {
        if (generation.toULongOrNull() == null) return@withLock
        if (this.generation == null) {
            val pending = beforeLogin?.takeIf { it.first == generation }?.second ?: ConfigServerDelta()
            beforeLogin = generation to pending.merge(delta)
        } else if (this.generation == generation) {
            val updated = digitalId.merge(delta)
            if (updated != digitalId) store(updated)
        }
    }

    private fun ConfigServerDelta.merge(delta: ConfigServerDelta): ConfigServerDelta =
        withDigitalIdDelta(delta).copy(settingsEntryBanners = delta.settingsEntryBanners ?: settingsEntryBanners)

    private fun publish(server: ConfigServerDelta) {
        digitalId = server
        config.value = DIGITAL_ID_DEFAULTS.withDigitalIdDelta(server)
    }

    private suspend fun store(server: ConfigServerDelta) {
        publish(server)
        database.syncState().put(accountId, DIGITAL_ID_KEY, Json.encodeToString(ConfigServerDelta.serializer(), server))
    }

    private companion object {
        const val DIGITAL_ID_KEY = "digital_id_config"
        val DIGITAL_ID_DEFAULTS = ConfigServerDelta(
            digitalIdBotId = "0",
            contactsSettingsMove = false,
            webAppPr = emptyList(),
            webAppPrV2 = emptyList(),
        )
    }
}
