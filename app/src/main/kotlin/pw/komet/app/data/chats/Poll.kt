package pw.komet.app.data.chats

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

data class PollAnswer(
    val answerId: Long,
    val text: String,
    val voteCount: Int = 0,
    val rate: Double = 0.0,
    val voters: List<Long> = emptyList(),
    val mine: Boolean = false,
)

data class PollVoterQuery(val chatId: Long, val messageId: Long, val pollId: Long, val answerId: Int)

data class PollVoter(val userId: Long, val timestamp: Long?)

data class PollVoterPage(val voteCount: Long, val voters: List<PollVoter>, val nextMarker: Long?)

data class Poll(
    val pollId: Long,
    val title: String,
    val settings: Int = 0,
    val total: Int = 0,
    val answers: List<PollAnswer> = emptyList(),
) {
    val isMultiple: Boolean get() = settings and MULTIPLE != 0
    val isAnonymous: Boolean get() = settings and ANONYMOUS != 0

    fun votedBy(userId: Long): Boolean = answers.any { it.mine || userId in it.voters }

    fun voterQuery(chatId: Long, messageId: String, answerId: Long): PollVoterQuery? {
        if (isAnonymous || pollId == 0L || answerId == 0L || answerId.toInt().toLong() != answerId) return null
        val sourceId = messageId.toLongOrNull()?.takeIf { it > 0L } ?: return null
        return PollVoterQuery(chatId, sourceId, pollId, answerId.toInt())
    }

    /** The server's `settings` bits, as MAX reads them (checked live: 2 shows as several answers). */
    companion object {
        const val ANONYMOUS = 0x1
        const val MULTIPLE = 0x2
        const val REVOTE = 0x4
    }
}

/**
 * A port of the original's `Poll.fromServerMap`: the question and its answers, with the
 * results of `state` laid over them by answer id. A vote answers with a new `state` alone,
 * which [withState] lays over a poll already known.
 */
object PollParser {
    fun parse(map: JsonObject): Poll {
        val answers = (map["answers"] as? JsonArray).orEmpty().mapNotNull { raw ->
            val answer = raw as? JsonObject ?: return@mapNotNull null
            (answer["answerId"].long() ?: 0L) to answer["text"].text().orEmpty()
        }
        return build(
            pollId = map["pollId"].long() ?: 0L,
            title = map["title"].text().orEmpty(),
            settings = map["settings"].long()?.toInt() ?: 0,
            answers = answers,
            state = map["state"] as? JsonObject,
        )
    }

    fun withState(poll: Poll, state: JsonObject): Poll = build(
        pollId = poll.pollId,
        title = poll.title,
        settings = poll.settings,
        answers = poll.answers.map { it.answerId to it.text },
        state = state,
    )

    private fun build(
        pollId: Long,
        title: String,
        settings: Int,
        answers: List<Pair<Long, String>>,
        state: JsonObject?,
    ): Poll {
        val results = (state?.get("result") as? JsonArray).orEmpty()
            .mapNotNull { it as? JsonObject }
            .mapNotNull { result -> result["answerId"].long()?.let { it to result } }
            .toMap()
        return Poll(
            pollId = pollId,
            title = title,
            settings = settings,
            total = state?.get("total").long()?.toInt() ?: 0,
            answers = answers.map { (id, text) ->
                val result = results[id]
                PollAnswer(
                    answerId = id,
                    text = text,
                    voteCount = result?.get("voteCount").long()?.toInt() ?: 0,
                    rate = (result?.get("rate") as? JsonPrimitive)?.doubleOrNull ?: 0.0,
                    voters = voterIds(result?.get("votes")),
                    mine = (result?.get("options").long() ?: 0L) and 0x1L != 0L,
                )
            },
        )
    }

    private fun voterIds(votes: JsonElement?): List<Long> = (votes as? JsonArray).orEmpty().mapNotNull { vote ->
        when (vote) {
            is JsonPrimitive -> vote.longOrNull
            is JsonObject -> vote["userId"].long()
            else -> null
        }
    }

    private fun JsonElement?.long(): Long? = (this as? JsonPrimitive)?.let { it.longOrNull ?: it.contentOrNull?.toLongOrNull() }

    private fun JsonElement?.text(): String? = (this as? JsonPrimitive)?.contentOrNull
}
