package pw.komet.app.data.animoji

import kolibri.sdk.ReactionCatalog
import kolibri.sdk.ReactionCatalogReactionsItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pw.komet.app.data.chats.ChatReactionSettings

class ReactionCatalogTest {
    @Test
    fun popularOrderUsesTheFirstResolvedArtworkAndKeepsTheExactReactionId() {
        val catalog = ReactionCatalog(
            reactions = listOf(
                ReactionCatalogReactionsItem("91", "❤️", "heart.webp", "loop.json", "play.json"),
                ReactionCatalogReactionsItem("7", "🔥"),
                ReactionCatalogReactionsItem("91", "👍"),
                ReactionCatalogReactionsItem("3", "❤"),
                ReactionCatalogReactionsItem("bad", "👏"),
                ReactionCatalogReactionsItem("0", "🤣"),
                ReactionCatalogReactionsItem("14", ""),
            ),
            missingAssetIds = listOf("5"),
        )
        val choices = ReactionChoices(reactionAssets(catalog))
        assertEquals(listOf("❤️", "🔥"), choices.emojis)
        assertEquals(Animoji(91, "❤️", "heart.webp", "loop.json", "play.json"), choices.find("❤"))
        assertEquals(7L, choices.find("🔥")?.id)
        assertNull(choices.find("👍"))
    }

    @Test
    fun restrictionsAreAppliedBeforeTakingSixWithoutTruncatingThePicker() {
        val emojis = listOf("🔥", "❤️", "🎉", "💯", "🤣", "😭", "🤔", "👏", "👍")
        val choices = ReactionChoices(emojis.mapIndexed { i, emoji -> Animoji(i + 1L, emoji) })
        val settings = ChatReactionSettings.DEFAULT.copy(reactionIds = listOf("❤", "💯"))
        val (quick, all) = choices.offered { settings.allowsOn(it, emptyList()) }
        assertEquals(listOf("🔥", "🎉", "🤣", "😭", "🤔", "👏"), quick)
        assertEquals(quick + "👍", all)
        assertTrue(choices.offered { false }.first.isEmpty())
    }

    @Test
    fun authorizationAndSuccessfulSnapshotsAreSharedButTheEmojiPanelLoadsSeparately() = runTest {
        val authorized = MutableStateFlow(false)
        val source = Source()
        val repository = AnimojiRepository(source = source, authorized = authorized)
        val requests = List(2) { launch(start = CoroutineStart.UNDISPATCHED) { repository.ensureReactionsLoaded() } }
        assertEquals(0, source.reactionReads)
        authorized.value = true
        requests.forEach { it.join() }
        assertEquals(1, source.reactionReads)
        assertEquals(0, source.emojiReads)
        repository.ensureLoaded()
        assertEquals(source.emoji, repository.animojis.value)
        assertEquals(source.popular, repository.reactions.value.items)
    }

    @Test
    fun failedOrEmptyReactionReadsUseTheEmojiCatalogAndPermitAnotherAttempt() = runTest {
        val source = Source()
        val repository = AnimojiRepository(source = source, authorized = MutableStateFlow(true))
        source.read = { error("offline") }
        repository.ensureReactionsLoaded()
        assertEquals(source.emoji, repository.reactions.value.items)
        source.read = { emptyList() }
        repository.ensureReactionsLoaded()
        assertEquals(source.emoji, repository.reactions.value.items)
        source.read = { source.popular }
        repository.ensureReactionsLoaded()
        assertEquals(3, source.reactionReads)
        assertEquals(1, source.emojiReads)
        assertEquals(source.popular, repository.reactions.value.items)
        assertEquals(source.emoji, repository.animojis.value)
    }

    @Test
    fun cancellingAReactionReadDoesNotLaunchAnEmojiRequest() = runTest {
        val source = Source().apply { read = { throw CancellationException() } }
        val repository = AnimojiRepository(source = source, authorized = MutableStateFlow(true))
        val request = launch { repository.ensureReactionsLoaded() }
        request.join()
        assertTrue(request.isCancelled)
        assertEquals(0, source.emojiReads)
    }

    private class Source : AnimojiSource {
        val emoji = listOf(Animoji(1, "👍"), Animoji(2, "🔥"))
        val popular = listOf(Animoji(17, "🔥"))
        var read: () -> List<Animoji> = { popular }
        var emojiReads = 0
        var reactionReads = 0

        override suspend fun catalog(): List<Animoji> {
            emojiReads++
            return emoji
        }

        override suspend fun reactions(): List<Animoji> {
            reactionReads++
            return read()
        }
    }
}
