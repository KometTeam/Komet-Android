package pw.komet.app.data.profile

import kolibri.sdk.ConfigUserDelta
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

class SdkUserSettingsTest {
    @Test
    fun theSdksSettingsReadInTheServersKeys() {
        val wire = SdkUserSettings.wire(
            ConfigUserDelta(
                hidden = true,
                showReadMark = false,
                chatsPushNotification = "reply",
                doubleTapReactionValue = "🔥",
                cleared = listOf("push_details"),
            ),
        )

        assertEquals(JsonPrimitive(true), wire["HIDDEN"])
        assertEquals(JsonPrimitive(false), wire["SHOW_READ_MARK"])
        assertEquals(JsonPrimitive("REPLY"), wire[PrivacySettings.CHATS_PUSH])
        assertEquals(JsonPrimitive("🔥"), wire["DOUBLE_TAP_REACTION_VALUE"])
        assertEquals(JsonNull, wire[PrivacySettings.PUSH_DETAILS])
        val settings = PrivacySettings(wire)
        assertEquals("🔥", settings.doubleTapReaction)
        assertEquals(PrivacySettings.PUSH_REPLIES, settings.chatsPush)
    }
}
