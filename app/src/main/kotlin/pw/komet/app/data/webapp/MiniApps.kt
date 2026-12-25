package pw.komet.app.data.webapp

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
            ((banner as? JsonObject)?.get("items") as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        }
        val resolved = LinkedHashMap<EntryApp, Long>()
        for (field in listOf("icon", "title")) {
            for (item in items) {
                val appId = item["appid"].longValue() ?: continue
                val value = item[field].textValue()?.lowercase().orEmpty()
                if (value.isEmpty()) continue
                for (app in EntryApp.entries) {
                    if (app in resolved) continue
                    val hint = if (field == "icon") app.iconHint else app.titleHint
                    if (value.contains(hint)) resolved[app] = appId
                }
            }
        }
        return resolved
    }

    /** The money bot, 0 when transfers are off; null when the config does not say. */
    fun moneyBotId(server: Map<String, JsonElement>): Long? = server[MONEY_CONFIG_KEY].longValue()
}
