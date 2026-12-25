package pw.komet.app.data.webapp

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
    fun theMoneyBotIsReadAsTheConfigSaysAndAMiniAppIsAnyOfItsSpellings() {
        assertEquals(0L, MiniApps.moneyBotId(server("""{"money-transfer-botid": 0}""")))
        assertEquals(5L, MiniApps.moneyBotId(server("""{"money-transfer-botid": "5"}""")))
        assertNull(MiniApps.moneyBotId(server("{}")))
        assertTrue(MiniApps.hasMiniApp(listOf("BOT", "HAS_WEB_APP")))
        assertFalse(MiniApps.hasMiniApp(listOf("BOT")))
        assertFalse(MiniApps.hasMiniApp(null))
    }
}
