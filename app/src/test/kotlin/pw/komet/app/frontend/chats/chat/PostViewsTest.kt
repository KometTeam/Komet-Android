package pw.komet.app.frontend.chats.chat

import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import pw.komet.app.backend.Api
import pw.komet.app.backend.protocol.ReactionInfoPayload

class PostViewsTest {
    @Before
    fun signIn() {
        Api.setAuthorized(true)
    }

    @After
    fun signOut() {
        Api.setAuthorized(false)
    }

    @Test
    fun thePostsShownAreAskedForTheirReactionsInOneRequest() = runTest {
        val asked = ArrayList<List<Long>>()
        val stored = LinkedHashMap<Long, ReactionInfoPayload>()
        val views = PostViews(
            this,
            chatId = -5,
            source = { _, ids -> ids.associateWith { 10L } },
            reactions = { _, ids ->
                asked += ids
                mapOf(ids.first() to ReactionInfoPayload(totalCount = JsonPrimitive(3)))
            },
            storeReactions = { id, info -> stored[id] = info },
        )

        listOf("11", "12", "12", "13", "0", "x").forEach(views::want)
        advanceUntilIdle()

        assertEquals(listOf(listOf(11L, 12L, 13L)), asked)
        assertEquals(mapOf(11L to ReactionInfoPayload(totalCount = JsonPrimitive(3))), stored)
        assertEquals(10L, views.of("13"))
    }
}
