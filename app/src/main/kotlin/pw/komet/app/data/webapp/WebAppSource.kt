package pw.komet.app.data.webapp

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import pw.komet.app.backend.protocol.longValue
import pw.komet.app.backend.protocol.textValue
import pw.komet.app.backend.sdk.SdkCalls

/**
 * A mini app's signed address and the account's number for it. Failures are thrown, an answer
 * without what is needed as [WebAppUnavailable].
 */
interface WebAppSource {
    suspend fun launch(botId: Long, startParam: String?, chatId: Long?): WebAppLaunch

    /** Asked only after the user agreed in MAX's "Share phone number?" sheet. */
    suspend fun phone(botId: Long): WebAppPhone
}

class SdkWebAppSource(private val sdk: SdkCalls) : WebAppSource {
    override suspend fun launch(botId: Long, startParam: String?, chatId: Long?): WebAppLaunch {
        val input = buildJsonObject {
            put("bot_id", botId.toString())
            if (chatId != null) put("chat_id", chatId.toString())
            if (startParam != null) put("start_param", startParam)
        }
        val launch = sdk.run { miniAppLaunch(input.toString()) }
        return WebAppLaunch(launch.url.takeIf { it.isNotEmpty() } ?: throw WebAppUnavailable(), botId, launch.queryId)
    }

    override suspend fun phone(botId: Long): WebAppPhone {
        val shared = sdk.run { shareMiniAppPhone(botId, 1) }
        val authDate = shared.authDate.toLongOrNull()?.takeIf { it != 0L } ?: throw WebAppUnavailable()
        if (shared.phone.isEmpty() || shared.hash.isEmpty()) throw WebAppUnavailable()
        return WebAppPhone(shared.phone, shared.hash, authDate)
    }
}
