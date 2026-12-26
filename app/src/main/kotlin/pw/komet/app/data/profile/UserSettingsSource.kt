package pw.komet.app.data.profile

import kolibri.sdk.ConfigUserDelta
import kolibri.sdk.PushMode
import kolibri.sdk.UserSettingsChange
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import pw.komet.app.backend.ApiError
import pw.komet.app.backend.ApiException
import pw.komet.app.backend.protocol.booleanValue
import pw.komet.app.backend.protocol.textValue
import pw.komet.app.backend.sdk.SdkCalls

/**
 * CONFIG (22) for `config.user`: [changes] in the server's keys; the answer is what the server
 * holds after it, in the same keys. Failures are thrown.
 */
fun interface UserSettingsSource {
    suspend fun update(changes: Map<String, JsonElement>): Map<String, JsonElement>
}

/**
 * The same through the SDK, which types the keys: safe mode is its own request, each audience a
 * request of its own (`clientSetPrivacy`), the rest one `UserSettingsChange`. A key it does not
 * know is refused before anything is sent.
 */
class SdkUserSettings(private val sdk: SdkCalls) : UserSettingsSource {
    override suspend fun update(changes: Map<String, JsonElement>): Map<String, JsonElement> {
        changes["SAFE_MODE"]?.booleanValue()?.let { on ->
            if (changes == PrivacySettings.safeModeChanges(on)) return wire(sdk.run { clientSetSafeMode(on) })
        }
        if (changes.keys.any { it !in AUDIENCES && it !in TYPED }) throw ApiException(ApiError.Rejected("unsupported_setting"))
        val answer = LinkedHashMap<String, JsonElement>()
        for ((key, value) in changes.filterKeys { it in AUDIENCES }) {
            val input = buildJsonObject {
                put("setting", AUDIENCES.getValue(key))
                put("audience", audience(key, value))
            }.toString()
            val confirmed = sdk.run { clientSetPrivacy(input) }
            answer[key] = serverAudience(key, confirmed.audience)
        }
        val rest = changes.filterKeys { it in TYPED }
        if (rest.isNotEmpty()) answer += wire(sdk.run { clientSetUserSettings(change(rest)) })
        return answer
    }

    private fun audience(key: String, value: JsonElement): String = when (key) {
        "HIDDEN" -> if (value.booleanValue()) "nobody" else "contacts"
        else -> when (value.textValue()) {
            "ALL" -> "everyone"
            "CONTACTS" -> "contacts"
            "NOBODY" -> "nobody"
            else -> throw ApiException(ApiError.Rejected("unsupported_setting"))
        }
    }

    private fun serverAudience(key: String, audience: String): JsonElement = when (key) {
        "HIDDEN" -> JsonPrimitive(audience == "nobody")
        else -> JsonPrimitive(
            when (audience) {
                "everyone" -> "ALL"
                "nobody" -> "NOBODY"
                else -> "CONTACTS"
            },
        )
    }

    private fun change(values: Map<String, JsonElement>): UserSettingsChange {
        fun flag(key: String) = values[key]?.booleanValue()
        fun push(key: String) = values[key]?.textValue()?.let { mode ->
            when (mode) {
                PrivacySettings.PUSH_ON -> PushMode.ON
                PrivacySettings.PUSH_REPLIES -> PushMode.REPLY
                else -> PushMode.OFF
            }
        }
        return UserSettingsChange(
            contentLevelAccess = flag("CONTENT_LEVEL_ACCESS"),
            showReadMark = flag("SHOW_READ_MARK"),
            altKeyboard = flag("ALT_KEYBOARD"),
            unsafeFiles = flag("UNSAFE_FILES"),
            audioTranscriptionEnabled = flag("AUDIO_TRANSCRIPTION_ENABLED"),
            doubleTapReactionDisabled = flag("DOUBLE_TAP_REACTION_DISABLED"),
            doubleTapReactionValue = values["DOUBLE_TAP_REACTION_VALUE"]?.textValue(),
            pushDetails = flag(PrivacySettings.PUSH_DETAILS),
            dialogsPush = push(PrivacySettings.DIALOGS_PUSH),
            chatsPush = push(PrivacySettings.CHATS_PUSH),
            callPush = push(PrivacySettings.CALL_PUSH),
            pushNewContacts = flag(PrivacySettings.PUSH_NEW_CONTACTS),
            returnChatsFromArchive = flag(PrivacySettings.RETURN_CHATS_FROM_ARCHIVE),
        )
    }

    companion object {
        private val AUDIENCES = mapOf(
            "INCOMING_CALL" to "calls",
            "CHATS_INVITE" to "chat_invites",
            "SEARCH_BY_PHONE" to "search_by_phone",
            "PHONE_NUMBER_PRIVACY" to "phone_number",
            "HIDDEN" to "online",
        )
        private val TYPED = setOf(
            "CONTENT_LEVEL_ACCESS", "SHOW_READ_MARK", "ALT_KEYBOARD", "UNSAFE_FILES", "AUDIO_TRANSCRIPTION_ENABLED",
            "DOUBLE_TAP_REACTION_DISABLED", "DOUBLE_TAP_REACTION_VALUE", PrivacySettings.PUSH_DETAILS,
            PrivacySettings.DIALOGS_PUSH, PrivacySettings.CHATS_PUSH, PrivacySettings.CALL_PUSH, PrivacySettings.PUSH_NEW_CONTACTS,
            PrivacySettings.RETURN_CHATS_FROM_ARCHIVE,
        )
        private val PUSH_KEYS = setOf(PrivacySettings.DIALOGS_PUSH, PrivacySettings.CHATS_PUSH, PrivacySettings.CALL_PUSH)

        /** The SDK's settings in the server's keys; a key the server cleared is written as null. */
        fun wire(delta: ConfigUserDelta): Map<String, JsonElement> = buildMap {
            fun text(key: String, value: String?) = value?.let { put(key, JsonPrimitive(if (key in PUSH_KEYS) it.uppercase() else it)) }
            fun flag(key: String, value: Boolean?) = value?.let { put(key, JsonPrimitive(it)) }
            text("INCOMING_CALL", delta.incomingCall)
            text("CHATS_INVITE", delta.chatsInvite)
            text("SEARCH_BY_PHONE", delta.searchByPhone)
            text("PHONE_NUMBER_PRIVACY", delta.phoneNumberPrivacy)
            flag("HIDDEN", delta.hidden)
            text("FAMILY_PROTECTION", delta.familyProtection)
            flag("SAFE_MODE", delta.safeMode)
            flag("SAFE_MODE_NO_PIN", delta.safeModeNoPin)
            flag("CONTENT_LEVEL_ACCESS", delta.contentLevelAccess)
            flag("SHOW_READ_MARK", delta.showReadMark)
            flag("ALT_KEYBOARD", delta.altKeyboard)
            flag("UNSAFE_FILES", delta.unsafeFiles)
            flag("AUDIO_TRANSCRIPTION_ENABLED", delta.audioTranscriptionEnabled)
            flag("DOUBLE_TAP_REACTION_DISABLED", delta.doubleTapReactionDisabled)
            text("DOUBLE_TAP_REACTION_VALUE", delta.doubleTapReactionValue)
            flag(PrivacySettings.PUSH_DETAILS, delta.pushDetails)
            text(PrivacySettings.DIALOGS_PUSH, delta.dialogsPushNotification)
            text(PrivacySettings.CHATS_PUSH, delta.chatsPushNotification)
            text(PrivacySettings.CALL_PUSH, delta.mCallPushNotification)
            flag(PrivacySettings.PUSH_NEW_CONTACTS, delta.pushNewContacts)
            flag(PrivacySettings.RETURN_CHATS_FROM_ARCHIVE, delta.returnChatsFromArchive)
            delta.cleared.forEach { put(it.uppercase(), JsonNull) }
        }
    }
}
