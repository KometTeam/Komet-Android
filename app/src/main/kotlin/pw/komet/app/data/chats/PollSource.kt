package pw.komet.app.data.chats

import kolibri.sdk.PollState
import kolibri.sdk.PollVoters
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import pw.komet.app.backend.sdk.SdkCalls
import kolibri.sdk.Poll as SdkPoll

/** Polls as [PollParser] reads them, in the server's shape; failures are thrown as `ApiException`. */
interface PollSource {
    suspend fun polls(chatId: Long, messageId: Long, pollId: Long): List<JsonObject>

    /** The poll's new `state`, when the answer carries one. */
    suspend fun vote(chatId: Long, messageId: Long, pollId: Long, answerIds: List<Long>): JsonObject?

    suspend fun voters(query: PollVoterQuery, marker: Long): PollVoterPage
}

/**
 * The SDK's typed poll written back in the server's shape. It names neither the share of each
 * answer (the bar then follows the counts) nor who voted, only whether the account did.
 */
class SdkPollSource(private val sdk: SdkCalls) : PollSource {
    override suspend fun polls(chatId: Long, messageId: Long, pollId: Long): List<JsonObject> {
        val refs = buildJsonArray { add(buildJsonObject { put("message_id", messageId); put("poll_id", pollId) }) }
        return sdk.run { messagesGetPollUpdates(chatId, refs.toString()) }.polls.map(::wire)
    }

    override suspend fun vote(chatId: Long, messageId: Long, pollId: Long, answerIds: List<Long>): JsonObject? =
        wire(sdk.run { messagesVotePoll(chatId, messageId, pollId, JsonArray(answerIds.map(::JsonPrimitive)).toString()) })

    override suspend fun voters(query: PollVoterQuery, marker: Long): PollVoterPage = voterPage(
        sdk.run { messagesPollVoters(query.chatId, query.messageId, query.pollId, query.answerId, marker) },
    )

    companion object {
        internal fun voterPage(page: PollVoters) = PollVoterPage(
            voteCount = page.voteCount,
            voters = page.voters.mapNotNull { voter ->
                val id = voter.userId.toLongOrNull()?.takeIf { it > 0L } ?: return@mapNotNull null
                PollVoter(id, voter.timestamp.toLongOrNull()?.takeIf { it > 0L })
            },
            nextMarker = page.nextMarker?.toLongOrNull()?.takeIf { it > 0L },
        )

        fun wire(poll: SdkPoll): JsonObject = buildJsonObject {
            put("pollId", poll.pollId.toLongOrNull() ?: 0L)
            put("title", poll.title)
            put("settings", (if (poll.multiple) Poll.MULTIPLE else 0) or (if (poll.anonymous) Poll.ANONYMOUS else 0) or (if (poll.allowRevote) Poll.REVOTE else 0))
            put(
                "answers",
                buildJsonArray {
                    poll.answers.forEach { answer -> add(buildJsonObject { put("answerId", answer.answerId); put("text", answer.text) }) }
                },
            )
            poll.state?.let { put("state", wire(it)) }
        }

        fun wire(state: PollState): JsonObject = buildJsonObject {
            put("total", state.total)
            put(
                "result",
                buildJsonArray {
                    state.results.forEach { row ->
                        add(
                            buildJsonObject {
                                put("answerId", row.answerId)
                                put("voteCount", row.voteCount)
                                put("options", if (row.selected) 1 else 0)
                            },
                        )
                    }
                },
            )
        }

    }
}
