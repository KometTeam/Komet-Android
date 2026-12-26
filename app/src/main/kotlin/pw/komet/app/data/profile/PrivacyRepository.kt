package pw.komet.app.data.profile

import pw.komet.app.data.sync.configSection
import kotlinx.serialization.json.JsonObject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import pw.komet.app.backend.ApiError
import pw.komet.app.backend.asApiError
import pw.komet.app.backend.protocol.ProtocolJson
import pw.komet.app.backend.protocol.booleanValue
import pw.komet.app.backend.protocol.textValue
import pw.komet.app.core.database.KometDatabase
import pw.komet.app.core.database.SyncKeys
import pw.komet.app.core.database.put
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.cancellation.CancellationException

/**
 * Who may reach the account and what it shows, read from the server's `config.user` with the
 * original's defaults (`PrivacyConfig.fromMap`) for any key the server left out.
 */
data class PrivacySettings(private val values: Map<String, JsonElement> = emptyMap()) {
    private fun text(key: String, default: String) = values[key]?.textValue() ?: default
    private fun flag(key: String, default: Boolean) = values[key]?.let { it.booleanValue() } ?: default

    val incomingCall: String get() = text("INCOMING_CALL", CONTACTS)
    val chatsInvite: String get() = text("CHATS_INVITE", CONTACTS)
    val searchByPhone: String get() = text("SEARCH_BY_PHONE", ALL)
    val phoneNumberPrivacy: String get() = text("PHONE_NUMBER_PRIVACY", ALL)
    val hidden: Boolean get() = flag("HIDDEN", true)
    val contentLevelAccess: Boolean get() = flag("CONTENT_LEVEL_ACCESS", false)
    val safeMode: Boolean get() = flag("SAFE_MODE", false)
    val showReadMark: Boolean get() = flag("SHOW_READ_MARK", true)
    val unsafeFiles: Boolean get() = flag("UNSAFE_FILES", true)
    val altKeyboard: Boolean get() = flag("ALT_KEYBOARD", false)
    val audioTranscription: Boolean get() = flag("AUDIO_TRANSCRIPTION_ENABLED", true)
    val pushDetails: Boolean get() = flag(PUSH_DETAILS, false)
    val dialogsPush: String get() = text(DIALOGS_PUSH, PUSH_ON)
    val chatsPush: String get() = text(CHATS_PUSH, PUSH_ON)
    val callPush: Boolean get() = text(CALL_PUSH, PUSH_ON) == PUSH_ON
    val pushNewContacts: Boolean get() = flag(PUSH_NEW_CONTACTS, false)
    val returnChatsFromArchive: Boolean get() = flag(RETURN_CHATS_FROM_ARCHIVE, false)

    /** The original's `doubleTapReaction`: none once disabled, the heart when no value is set. */
    val doubleTapReaction: String?
        get() = if (flag(DOUBLE_TAP_DISABLED, false)) null else values[DOUBLE_TAP_VALUE]?.textValue()?.takeIf { it.isNotEmpty() } ?: DEFAULT_DOUBLE_TAP

    companion object {
        const val ALL = "ALL"
        const val CONTACTS = "CONTACTS"
        const val NOBODY = "NOBODY"
        const val DEFAULT_DOUBLE_TAP = "\u2764\uFE0F"
        const val PUSH_ON = "ON"
        const val PUSH_OFF = "OFF"
        const val PUSH_REPLIES = "REPLY"
        const val PUSH_DETAILS = "PUSH_DETAILS"
        const val DIALOGS_PUSH = "DIALOGS_PUSH_NOTIFICATION"
        const val CHATS_PUSH = "CHATS_PUSH_NOTIFICATION"
        const val CALL_PUSH = "M_CALL_PUSH_NOTIFICATION"
        const val PUSH_NEW_CONTACTS = "PUSH_NEW_CONTACTS"
        const val RETURN_CHATS_FROM_ARCHIVE = "RETURN_CHATS_FROM_ARCHIVE"
        private const val DOUBLE_TAP_DISABLED = "DOUBLE_TAP_REACTION_DISABLED"
        private const val DOUBLE_TAP_VALUE = "DOUBLE_TAP_REACTION_VALUE"

        /** The original's `setDoubleTapReaction`: null turns it off, an emoji turns it on with that one. */
        fun doubleTapChanges(emoji: String?): Map<String, JsonElement> = if (emoji == null) {
            mapOf(DOUBLE_TAP_DISABLED to JsonPrimitive(true))
        } else {
            mapOf(DOUBLE_TAP_DISABLED to JsonPrimitive(false), DOUBLE_TAP_VALUE to JsonPrimitive(emoji))
        }

        /** The original's `setSafeMode`: one switch that sets several settings at once. */
        fun safeModeChanges(on: Boolean): Map<String, JsonElement> = if (on) {
            mapOf(
                "INCOMING_CALL" to JsonPrimitive(CONTACTS),
                "SEARCH_BY_PHONE" to JsonPrimitive(CONTACTS),
                "SAFE_MODE_NO_PIN" to JsonPrimitive(true),
                "CONTENT_LEVEL_ACCESS" to JsonPrimitive(true),
                "CHATS_INVITE" to JsonPrimitive(CONTACTS),
                "SAFE_MODE" to JsonPrimitive(true),
            )
        } else {
            mapOf("SAFE_MODE_NO_PIN" to JsonPrimitive(false), "SAFE_MODE" to JsonPrimitive(false))
        }
    }
}

/**
 * The original's `PrivacyModule`: the settings arrive in LOGIN's `config.user` and are kept
 * in `sync_state`, so the screen shows them offline; a change is CONFIG (22)
 * `{settings: {user: {KEY: value}}}`, whose answer is the server's whole `user` map.
 *
 * The push settings go through [updateLocally], the original's `_applyLocally`: they take
 * effect here at once and stay as overrides — laid over every later LOGIN snapshot — until
 * the server's answer agrees, since they decide what this device shows and the server may
 * refuse or forget them.
 */
class PrivacyRepository(
    private val accountId: Long,
    private val database: KometDatabase,
    private val source: UserSettingsSource,
) {
    private val _settings = MutableStateFlow(PrivacySettings())
    val settings: StateFlow<PrivacySettings> = _settings.asStateFlow()
    private var stored: Map<String, JsonElement> = emptyMap()
    private var overrides: Map<String, JsonElement> = emptyMap()
    private val localMutex = Mutex()

    suspend fun hydrate() {
        stored = decode(database.syncState().value(accountId, SyncKeys.PRIVACY))
        overrides = decode(database.syncState().value(accountId, SyncKeys.PRIVACY_OVERRIDES))
        _settings.value = PrivacySettings(stored + overrides)
    }

    suspend fun applyLogin(user: Map<String, JsonElement>) {
        if (user.isNotEmpty()) merge(user)
    }

    /** NOTIF_CONFIG (134), its user part: a privacy or notification setting changed on another device. */
    suspend fun applyConfigPush(payload: JsonObject) {
        configSection(payload, "user")?.let { applyLogin(it) }
    }

    /** Null on success, else why not. */
    suspend fun update(changes: Map<String, JsonElement>): ApiError? = try {
        merge(changes + source.update(changes))
        null
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        e.asApiError()
    }

    /** Applies [changes] at once and keeps them whatever the server says; the error, if it refused. */
    suspend fun updateLocally(changes: Map<String, JsonElement>): ApiError? = localMutex.withLock {
        saveOverrides(overrides + changes)
        merge(emptyMap())
        try {
            val answer = source.update(changes)
            saveOverrides(overrides.filterNot { (key, value) -> changes[key] == value && answer[key] == value })
            merge(answer)
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            e.asApiError()
        }
    }

    private suspend fun saveOverrides(next: Map<String, JsonElement>) {
        overrides = next
        database.syncState().put(accountId, SyncKeys.PRIVACY_OVERRIDES, ProtocolJson.encodeToString(serializer, next))
    }

    private suspend fun merge(user: Map<String, JsonElement>) {
        stored = stored + user
        _settings.value = PrivacySettings(stored + overrides)
        database.syncState().put(accountId, SyncKeys.PRIVACY, ProtocolJson.encodeToString(serializer, stored))
    }

    private fun decode(saved: String?): Map<String, JsonElement> =
        saved?.let { runCatching { ProtocolJson.decodeFromString(serializer, it) }.getOrNull() } ?: emptyMap()

    private companion object {
        val serializer = MapSerializer(String.serializer(), JsonElement.serializer())
    }
}
