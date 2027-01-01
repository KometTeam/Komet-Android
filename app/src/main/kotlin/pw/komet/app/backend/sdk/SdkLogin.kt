package pw.komet.app.backend.sdk

import kolibri.sdk.ChatPage
import kolibri.sdk.ConfigDelta
import kolibri.sdk.ConfigServerDelta
import kolibri.sdk.ConfigUserDelta
import kolibri.sdk.LoginFolder
import kolibri.sdk.LoginSnapshot
import kolibri.sdk.User
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import pw.komet.app.backend.protocol.ChatPayload
import pw.komet.app.backend.protocol.ContactPayload
import pw.komet.app.backend.protocol.LoginResponse
import pw.komet.app.backend.protocol.ProtocolJson

/**
 * The SDK's picture of a LOGIN — its typed snapshot and the first page of chats — written back
 * in the server's own keys, so everything that has read a LOGIN answer so far reads it unchanged.
 * The snapshot carries no raw data, so only what it types survives; a key it reports cleared is
 * written as null.
 */
object SdkLogin {
    fun response(snapshot: LoginSnapshot, chats: ChatPage): LoginResponse {
        val wire = buildJsonObject {
            put("chats", JsonArray(chats.items.map { SdkWire.decode(it.rawMsgpackHex) }))
            chats.nextMarker?.let { put("chatMarker", it) }
            snapshot.config?.let { put("config", config(it)) }
            snapshot.presence?.let { rows ->
                put(
                    "presence",
                    buildJsonObject {
                        rows.forEach { row ->
                            put(
                                row.userId,
                                buildJsonObject {
                                    row.status?.let { put("status", it) }
                                    row.seenUnixSeconds?.toLongOrNull()?.let { put("seen", it) }
                                },
                            )
                        }
                    },
                )
            }
            snapshot.ownContact?.let { put("profile", buildJsonObject { put("contact", contact(it)) }) }
        }
        return ProtocolJson.decodeFromJsonElement(LoginResponse.serializer(), wire)
    }

    /** A `config.changed` as NOTIF_CONFIG (134) carried it: `{config: {...}}`. */
    fun configPush(delta: ConfigDelta): JsonObject = buildJsonObject { put("config", config(delta)) }

    fun config(delta: ConfigDelta): JsonObject = buildJsonObject {
        delta.chats?.let { rows ->
            put(
                "chats",
                buildJsonObject {
                    rows.forEach { row ->
                        put(
                            row.chatId,
                            buildJsonObject {
                                row.dontDisturbUntil?.toLongOrNull()?.let { put("dontDisturbUntil", it) }
                                row.favIndex?.let { put("favIndex", it) }
                            },
                        )
                    }
                },
            )
        }
        delta.chatFolders?.let { folders ->
            put(
                "chatFolders",
                buildJsonObject {
                    folders.folders?.let { put("FOLDERS", JsonArray(it.map(::folder))) }
                    folders.order?.let { put("foldersOrder", strings(it)) }
                },
            )
        }
        delta.user?.let { put("user", user(it)) }
        delta.server?.let { put("server", server(it)) }
    }

    fun contact(user: User): JsonObject = buildJsonObject {
        put("id", user.id.toLongOrNull() ?: 0L)
        user.phone?.toLongOrNull()?.let { put("phone", it) }
        user.baseUrl?.let { put("baseUrl", it) }
        user.baseRawUrl?.let { put("baseRawUrl", it) }
        user.photoId?.toLongOrNull()?.let { put("photoId", it) }
        user.link?.let { put("link", it) }
        user.description?.let { put("description", it) }
        user.updateTime?.toLongOrNull()?.let { put("updateTime", it) }
        user.accountStatus?.toLongOrNull()?.let { put("accountStatus", it) }
        user.options?.let { put("options", strings(it)) }
        user.names?.let { names ->
            put(
                "names",
                JsonArray(
                    names.map { name ->
                        buildJsonObject {
                            name.kind?.let { put("type", it) }
                            name.name?.let { put("name", it) }
                            name.firstName?.let { put("firstName", it) }
                            name.lastName?.let { put("lastName", it) }
                        }
                    },
                ),
            )
        }
    }

    fun contactPayload(user: User): ContactPayload =
        ProtocolJson.decodeFromJsonElement(ContactPayload.serializer(), contact(user))

    fun chatPayloads(page: ChatPage): List<ChatPayload> = page.items.mapNotNull(::chatPayload)

    /** The server's own chat row the SDK carries, or null when it carries none or it does not read. */
    fun chatPayload(chat: kolibri.sdk.Chat): ChatPayload? =
        runCatching { ProtocolJson.decodeFromJsonElement(ChatPayload.serializer(), SdkWire.decode(chat.rawMsgpackHex)) }.getOrNull()

    private fun folder(folder: LoginFolder): JsonObject = buildJsonObject {
        put("id", folder.id)
        folder.title?.let { put("title", it) }
        folder.emoji?.let { put("emoji", it) }
        folder.include?.let { put("include", numbers(it)) }
        folder.exclude?.let { put("exclude", numbers(it)) }
        folder.favorites?.let { put("favorites", numbers(it)) }
        folder.filters?.let { put("filters", strings(it)) }
        folder.options?.let { put("options", strings(it)) }
    }

    private fun user(user: ConfigUserDelta): JsonObject = buildJsonObject {
        text("INCOMING_CALL", user.incomingCall)
        text("CHATS_INVITE", user.chatsInvite)
        text("SEARCH_BY_PHONE", user.searchByPhone)
        text("PHONE_NUMBER_PRIVACY", user.phoneNumberPrivacy)
        flag("HIDDEN", user.hidden)
        text("FAMILY_PROTECTION", user.familyProtection)
        flag("SAFE_MODE", user.safeMode)
        flag("SAFE_MODE_NO_PIN", user.safeModeNoPin)
        flag("CONTENT_LEVEL_ACCESS", user.contentLevelAccess)
        flag("SHOW_READ_MARK", user.showReadMark)
        flag("ALT_KEYBOARD", user.altKeyboard)
        flag("UNSAFE_FILES", user.unsafeFiles)
        flag("AUDIO_TRANSCRIPTION_ENABLED", user.audioTranscriptionEnabled)
        flag("DOUBLE_TAP_REACTION_DISABLED", user.doubleTapReactionDisabled)
        text("DOUBLE_TAP_REACTION_VALUE", user.doubleTapReactionValue)
        flag("PUSH_DETAILS", user.pushDetails)
        text("DIALOGS_PUSH_NOTIFICATION", user.dialogsPushNotification)
        text("CHATS_PUSH_NOTIFICATION", user.chatsPushNotification)
        text("M_CALL_PUSH_NOTIFICATION", user.mCallPushNotification)
        flag("PUSH_NEW_CONTACTS", user.pushNewContacts)
        user.cleared.forEach { put(it, JsonNull) }
    }

    private fun server(server: ConfigServerDelta): JsonObject = buildJsonObject {
        server.inviteLink?.let { put("invite-link", it) }
        server.settingsEntryBanners?.let { banners ->
            put(
                "settings-entry-banners",
                JsonArray(
                    banners.map { banner ->
                        buildJsonObject {
                            put(
                                "items",
                                JsonArray(
                                    banner.items.orEmpty().map { item ->
                                        buildJsonObject {
                                            item.appId?.let { id -> put("appid", id.toLongOrNull()?.let(::JsonPrimitive) ?: JsonPrimitive(id)) }
                                            item.icon?.let { put("icon", it) }
                                            item.title?.let { put("title", it) }
                                            item.url?.let { put("url", it) }
                                            item.startParam?.let { put("startParam", it) }
                                        }
                                    },
                                ),
                            )
                        }
                    },
                ),
            )
        }
        server.moneyTransferBotId?.toLongOrNull()?.let { put("money-transfer-botid", it) }
        server.storiesBlacklist?.let { put("stories-blacklist", it) }
        server.storiesLinkLimit?.let { put("stories-link-limit", it) }
        server.storiesConfig?.let { limits ->
            put(
                "stories-config",
                buildJsonObject {
                    limits.photoDuration?.let { put("photo-duration", it) }
                    limits.contentRefresh?.let { put("content-refresh", it) }
                    limits.maxStories?.let { put("max-stories", it) }
                    limits.blacklist?.let { put("blacklist", it) }
                    limits.trimLimit?.let { put("trim-limit", it) }
                    limits.pickDuration?.let { put("pick-duration", it) }
                    limits.cleared.forEach { put(it, JsonNull) }
                },
            )
        }
        server.defaultReactionsSettings?.let { defaults ->
            put(
                "default-reactions-settings",
                buildJsonObject {
                    defaults.isActive?.let { put("isActive", it) }
                    defaults.count?.let { put("count", it) }
                    defaults.included?.let { put("included", it) }
                    defaults.reactionIds?.let { put("reactionIds", strings(it)) }
                    defaults.cleared.forEach { put(it, JsonNull) }
                },
            )
        }
    }

    private fun JsonObjectBuilder.text(key: String, value: String?) {
        value?.let { put(key, it) }
    }

    private fun JsonObjectBuilder.flag(key: String, value: Boolean?) {
        value?.let { put(key, it) }
    }

    private fun strings(values: List<String>): JsonElement = buildJsonArray { values.forEach { add(JsonPrimitive(it)) } }

    private fun numbers(values: List<String>): JsonElement =
        buildJsonArray { values.forEach { add(it.toLongOrNull()?.let(::JsonPrimitive) ?: JsonPrimitive(it)) } }
}
