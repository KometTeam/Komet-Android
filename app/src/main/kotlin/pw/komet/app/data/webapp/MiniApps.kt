package pw.komet.app.data.webapp

import kolibri.sdk.ConfigBannerItem
import kolibri.sdk.ConfigServerDelta
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import pw.komet.app.backend.protocol.longValue
import pw.komet.app.backend.protocol.textValue

/** The mini apps the app opens by itself, from settings rather than from a bot's chat. */
enum class EntryApp(val syncKey: String, val knownBotId: Long, val iconHint: String, val titleHint: String) {
    Sferum("entry_banner_app_sferum", 2340831L, "sferum", "ферум"),
    DigitalId("entry_banner_app_digital_id", 8250447L, "digital", "цифровой"),
}

data class DigitalIdLaunch(val botId: Long?, val startParam: String? = null, val url: String? = null) {
    override fun toString() = "DigitalIdLaunch([redacted])"
}

/**
 * The original's `EntryBannerApps`, `MoneyTransferApp` and `kMiniAppOptions`. LOGIN's
 * `config.server` lists `settings-entry-banners`, whose items name an app by `appid`; which of
 * them is Sferum or Digital ID is told by the icon's address first and the title after.
 */
object MiniApps {
    const val MONEY_CONFIG_KEY = "money-transfer-botid"
    const val MONEY_SYNC_KEY = "money_transfer_bot_id"
    const val MONEY_KNOWN_BOT_ID = 1134691L

    private val options = setOf("HAS_WEBAPP", "HAS_WEB_APP", "WEBAPP")

    fun hasMiniApp(options: Collection<String>?): Boolean = options != null && options.any { it in this.options }

    fun entryAppIds(server: Map<String, JsonElement>): Map<EntryApp, Long> {
        val banners = server["settings-entry-banners"] as? JsonArray ?: return emptyMap()
        val items = banners.flatMap { banner ->
            ((banner as? JsonObject)?.get("items") as? JsonArray).orEmpty().mapNotNull { row ->
                val item = row as? JsonObject ?: return@mapNotNull null
                val id = item["appid"].longValue() ?: return@mapNotNull null
                ConfigBannerItem(appId = id.toString(), icon = item["icon"].textValue(), title = item["title"].textValue())
            }
        }
        return EntryApp.entries.mapNotNull { app ->
            matchingBanner(app, items)?.appId?.toLongOrNull()?.let { app to it }
        }.toMap()
    }

    fun digitalIdLaunch(server: ConfigServerDelta): DigitalIdLaunch {
        val configured = server.digitalIdBotId?.toLongOrNull()?.takeIf { it > 0L }
        val items = server.settingsEntryBanners.orEmpty().flatMap { it.items.orEmpty() }
        val banner = if (configured != null) {
            items.firstOrNull { it.appId?.toLongOrNull() == configured }
        } else {
            matchingBanner(EntryApp.DigitalId, items.filter {
                if (it.appId == null) !it.url.isNullOrBlank() else (it.appId?.toLongOrNull() ?: 0L) > 0L
            })
        }
        val botId = configured ?: banner?.appId?.toLongOrNull()
        return when {
            botId != null -> DigitalIdLaunch(botId, banner?.startParam?.takeIf { it.isNotBlank() })
            banner != null -> DigitalIdLaunch(null, url = banner.url)
            else -> DigitalIdLaunch(EntryApp.DigitalId.knownBotId)
        }
    }

    private fun matchingBanner(app: EntryApp, items: List<ConfigBannerItem>): ConfigBannerItem? =
        items.firstOrNull { it.icon.orEmpty().contains(app.iconHint, ignoreCase = true) }
            ?: items.firstOrNull { it.title.orEmpty().contains(app.titleHint, ignoreCase = true) }

    /** The money bot, 0 when transfers are off; null when the config does not say. */
    fun moneyBotId(server: Map<String, JsonElement>): Long? = server[MONEY_CONFIG_KEY].longValue()
}
