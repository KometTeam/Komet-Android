package pw.komet.app.data.chats

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import pw.komet.app.backend.Api
import java.util.concurrent.ConcurrentHashMap
import java.util.Collections

/**
 * The polls messages carry, the original's `PollsModule`: a message holds only the poll's id,
 * so the question, answers and results are asked for with GET_POLL_UPDATES (306) the first
 * time the bubble shows and kept for the account's lifetime; SEND_VOTE (304) answers with the
 * new results. Nothing is stored — the server pushes no poll changes, and a poll seen again
 * after a restart should be asked for afresh.
 */
class PollRepository(private val source: PollSource) {
    private val _polls = MutableStateFlow<Map<Long, Poll>>(emptyMap())
    val polls: StateFlow<Map<Long, Poll>> = _polls.asStateFlow()
    private val inFlight = Collections.newSetFromMap(ConcurrentHashMap<Long, Boolean>())

    suspend fun fetch(chatId: Long, messageId: String, pollId: Long, force: Boolean = false) {
        if (pollId == 0L) return
        if (!force && pollId in _polls.value) return
        if (!inFlight.add(pollId)) return
        try {
            Api.authorized.first { it }
            val parsed = source.polls(chatId, messageId.toLongOrNull() ?: 0L, pollId).map(PollParser::parse).filter { it.pollId != 0L }
            if (parsed.isNotEmpty()) _polls.update { known -> known + parsed.associateBy { it.pollId } }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        } finally {
            inFlight.remove(pollId)
        }
    }

    suspend fun voters(query: PollVoterQuery, marker: Long): PollVoterPage = source.voters(query, marker)

    suspend fun vote(chatId: Long, messageId: String, pollId: Long, answerIds: List<Long>): Boolean {
        val state = try {
            source.vote(chatId, messageId.toLongOrNull() ?: 0L, pollId, answerIds)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return false
        }
        val known = _polls.value[pollId]
        if (state != null && known != null) {
            _polls.update { it + (pollId to PollParser.withState(known, state)) }
        } else {
            fetch(chatId, messageId, pollId, force = true)
        }
        return true
    }
}
