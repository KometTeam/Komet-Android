package pw.komet.app.data.chats

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatReactionSettingsTest {
    private val catalog = listOf("👍", "❤️", "🔥", "😢")

    @Test
    fun aForbiddenListLeavesTheRestAllowedWhateverTheVariationSelector() {
        val settings = ChatReactionSettings(isActive = true, count = 8, included = false, reactionIds = listOf("❤", "🔥"))
        assertEquals(setOf("👍", "😢"), settings.allowedOf(catalog))
        assertTrue(settings.restricted)
    }

    @Test
    fun anIncludedListIsTheOnlyOnesAllowed() {
        val settings = ChatReactionSettings(isActive = true, count = 8, included = true, reactionIds = listOf("👍"))
        assertEquals(setOf("👍"), settings.allowedOf(catalog))
    }

    @Test
    fun noListAllowsEverythingAndIsNotRestricted() {
        val settings = ChatReactionSettings(isActive = true, count = 3, included = false, reactionIds = emptyList())
        assertEquals(catalog.toSet(), settings.allowedOf(catalog))
        assertFalse(settings.restricted)
    }

    @Test
    fun whatIsSentIsTheCatalogMinusTheAllowedInCatalogOrder() {
        assertEquals(listOf("❤️", "😢"), ChatReactionSettings.forbiddenOf(catalog, setOf("🔥", "👍")))
    }

    @Test
    fun offAllowsNothingAndAForbiddenOneStaysForbidden() {
        val off = ChatReactionSettings(isActive = false, count = 8, included = false, reactionIds = emptyList())
        assertFalse(off.allowsOn("👍", emptyList()))
        val forbidding = ChatReactionSettings(isActive = true, count = 8, included = false, reactionIds = listOf("❤"))
        assertFalse(forbidding.allowsOn("❤️", emptyList()))
        assertTrue(forbidding.allowsOn("👍", emptyList()))
    }

    @Test
    fun aFullMessageTakesOnlyWhatItAlreadyCarries() {
        val two = ChatReactionSettings(isActive = true, count = 2, included = false, reactionIds = emptyList())
        val present = listOf("👍", "🔥")
        assertFalse(two.allowsOn("😢", present))
        assertTrue(two.allowsOn("🔥", present))
        assertTrue(two.allowsOn("😢", listOf("👍")))
    }

    @Test
    fun myOwnLoneReactionDoesNotCountAsPresent() {
        val counters = listOf("👍" to 1, "🔥" to 3)
        assertEquals(listOf("🔥"), ChatReactionSettings.presentWithoutMine(counters, "👍"))
        assertEquals(listOf("👍", "🔥"), ChatReactionSettings.presentWithoutMine(listOf("👍" to 2, "🔥" to 3), "👍"))
    }
}
