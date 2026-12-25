package pw.komet.app.data.profile

import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DoubleTapReactionTest {
    @Test
    fun theHeartIsTheDefaultWhenNothingIsSet() {
        assertEquals(PrivacySettings.DEFAULT_DOUBLE_TAP, PrivacySettings().doubleTapReaction)
        assertEquals(
            PrivacySettings.DEFAULT_DOUBLE_TAP,
            PrivacySettings(mapOf("DOUBLE_TAP_REACTION_VALUE" to JsonPrimitive(""))).doubleTapReaction,
        )
    }

    @Test
    fun disabledWinsOverAValue() {
        val settings = PrivacySettings(
            mapOf(
                "DOUBLE_TAP_REACTION_DISABLED" to JsonPrimitive(true),
                "DOUBLE_TAP_REACTION_VALUE" to JsonPrimitive("🔥"),
            ),
        )
        assertNull(settings.doubleTapReaction)
    }

    @Test
    fun changesReadBackAsTheChosenReaction() {
        assertEquals("🔥", PrivacySettings(PrivacySettings.doubleTapChanges("🔥")).doubleTapReaction)
        assertNull(PrivacySettings(PrivacySettings.doubleTapChanges(null)).doubleTapReaction)
        assertEquals(mapOf("DOUBLE_TAP_REACTION_DISABLED" to JsonPrimitive(true)), PrivacySettings.doubleTapChanges(null))
    }
}
