package pw.komet.app.data.webapp

import kolibri.sdk.ConfigBanner
import kolibri.sdk.ConfigBannerItem
import kolibri.sdk.ConfigServerDelta
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MiniAppsTest {
    private fun server(json: String): Map<String, JsonElement> = Json.parseToJsonElement(json).jsonObject

    @Test
    fun entryAppsAreToldByTheirIconFirstAndTheirTitleAfter() {
        val config = server(
            """
            {"settings-entry-banners": [
              {"items": [
                {"appid": 11, "icon": "https://cdn/sferum.png", "title": "Что-то"},
                {"appid": 22, "icon": "https://cdn/x.png", "title": "Цифровой ID"},
                {"appid": 33, "icon": "https://cdn/y.png", "title": "Сферум"}
              ]},
              {"items": "broken"}
            ]}
            """,
        )
        assertEquals(mapOf(EntryApp.Sferum to 11L, EntryApp.DigitalId to 22L), MiniApps.entryAppIds(config))
        assertEquals(emptyMap<EntryApp, Long>(), MiniApps.entryAppIds(server("{}")))
    }

    @Test
    fun digitalIdUsesOnlyTheConfiguredBotsStartParameter() {
        val server = ConfigServerDelta(
            digitalIdBotId = "9007199254740993",
            settingsEntryBanners = listOf(
                ConfigBanner(listOf(ConfigBannerItem(appId = "22", icon = "digital", startParam = "another"))),
                ConfigBanner(listOf(ConfigBannerItem(appId = "9007199254740993", startParam = "launch", url = "ignored"))),
            ),
        )
        val launch = MiniApps.digitalIdLaunch(server)
        assertEquals(DigitalIdLaunch(9_007_199_254_740_993L, "launch"), launch)
        assertFalse(launch.toString().contains("launch"))
        assertEquals(DigitalIdLaunch(11L), MiniApps.digitalIdLaunch(server.copy(digitalIdBotId = "11")))
    }

    @Test
    fun withoutAConfiguredIdTheIconWinsOverTheTitleAndAnAppWinsOverItsUrl() {
        val server = ConfigServerDelta(
            digitalIdBotId = "0",
            settingsEntryBanners = listOf(
                ConfigBanner(
                    listOf(
                        ConfigBannerItem(title = "Цифровой ID", url = "https://example.org/id"),
                        ConfigBannerItem(icon = "DIGITAL.png", appId = "12", url = "ignored", startParam = "  "),
                    ),
                ),
            ),
        )
        assertEquals(DigitalIdLaunch(12L), MiniApps.digitalIdLaunch(server))
        val item = ConfigBannerItem(title = "Цифровой ID", appId = "33", startParam = "open")
        val titleOnly = server.copy(settingsEntryBanners = listOf(ConfigBanner(listOf(item))))
        assertEquals(DigitalIdLaunch(33L, "open"), MiniApps.digitalIdLaunch(titleOnly))
    }

    @Test
    fun onlyAUrlBannerWithoutAnAppOrConfiguredIdLaunchesALink() {
        val url = "https://example.org/id"
        fun launch(appId: String? = null, configured: String? = null, link: String = url): DigitalIdLaunch {
            val item = ConfigBannerItem(appId, title = "Цифровой ID", url = link, startParam = "unused")
            return MiniApps.digitalIdLaunch(
                ConfigServerDelta(digitalIdBotId = configured, settingsEntryBanners = listOf(ConfigBanner(listOf(item)))),
            )
        }
        assertEquals(DigitalIdLaunch(null, url = url), launch())
        assertFalse(launch().toString().contains(url))
        assertEquals(DigitalIdLaunch(42L), launch(configured = "42"))
        assertEquals(DigitalIdLaunch(8250447L), launch(appId = "0"))
        assertEquals(DigitalIdLaunch(8250447L), launch(link = " "))
        assertEquals(DigitalIdLaunch(8250447L), MiniApps.digitalIdLaunch(ConfigServerDelta()))
    }

    @Test
    fun theMoneyBotIsReadAsTheConfigSaysAndAMiniAppIsAnyOfItsSpellings() {
        assertEquals(0L, MiniApps.moneyBotId(server("""{"money-transfer-botid": 0}""")))
        assertEquals(5L, MiniApps.moneyBotId(server("""{"money-transfer-botid": "5"}""")))
        assertNull(MiniApps.moneyBotId(server("{}")))
        assertTrue(MiniApps.hasMiniApp(listOf("BOT", "HAS_WEB_APP")))
        assertFalse(MiniApps.hasMiniApp(listOf("BOT")))
        assertFalse(MiniApps.hasMiniApp(null))
    }
}
