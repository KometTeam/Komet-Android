package pw.komet.app.data.chats

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import pw.komet.app.backend.ApiError
import pw.komet.app.backend.ApiException
import pw.komet.app.backend.protocol.ChatPayload
import pw.komet.app.backend.sdk.SdkCalls
import pw.komet.app.backend.sdk.SdkLogin
import java.io.File

/** New groups and channels and their first picture; failures are thrown. */
interface ChatCreationSource {
    suspend fun create(kind: ChatCreationRepository.Kind, title: String, memberIds: List<Long>, clientId: Long): ChatPayload

    /** [picture] is the prepared JPEG; the answer is the chat with it, when the server sends it. */
    suspend fun setPhoto(chatId: Long, picture: File): ChatPayload?
}

/**
 * The same through the SDK: `chatsCreateGroup` with its members, `chatsCreateChannel` with the
 * title alone (a channel is created with nobody in it), the picture through
 * `chatsEditGroupSettings`, which uploads the file itself.
 */
class SdkChatCreation(private val sdk: SdkCalls) : ChatCreationSource {
    override suspend fun create(kind: ChatCreationRepository.Kind, title: String, memberIds: List<Long>, clientId: Long): ChatPayload {
        val created = when (kind) {
            ChatCreationRepository.Kind.Group -> {
                val input = buildJsonObject {
                    put("title", title)
                    put("user_ids", JsonArray(memberIds.map { JsonPrimitive(it.toString()) }))
                    put("client_id", clientId.toString())
                }.toString()
                sdk.run { chatsCreateGroup(input) }
            }
            ChatCreationRepository.Kind.Channel -> {
                if (memberIds.isNotEmpty()) throw ApiException(ApiError.Rejected("unsupported_capability"))
                val input = buildJsonObject {
                    put("title", title)
                    put("client_id", clientId.toString())
                }.toString()
                sdk.run { chatsCreateChannel(input) }
            }
        }
        return SdkLogin.chatPayload(created.chat) ?: throw ApiException(ApiError.MalformedResponse)
    }

    override suspend fun setPhoto(chatId: Long, picture: File): ChatPayload? {
        val input = buildJsonObject {
            put("chat_id", chatId.toString())
            put("avatar_path", picture.absolutePath)
        }.toString()
        return SdkLogin.chatPayload(sdk.run { chatsEditGroupSettings(input) })
    }
}
