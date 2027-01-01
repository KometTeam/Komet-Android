package pw.komet.app.data.stickers

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StickerParserTest {
    private fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    @Test
    fun aSectionGivesItsIdsAndWhereItGoesOn() {
        val answer = json(
            """{"sections":[
                {"id":"FAVORITE_STICKER_SETS","stickerSets":[3,"x",4],"marker":17},
                {"id":"FAVORITE_STICKERS","stickers":[9]}
            ]}""",
        )
        assertEquals(AssetPage(listOf(3L, 4L), 17L), StickerParser.section(answer, StickerParser.FAVORITE_SETS, "stickerSets"))
        assertEquals(AssetPage(listOf(9L), 0L), StickerParser.section(answer, StickerParser.FAVORITE_STICKERS, "stickers"))
        assertNull(StickerParser.section(answer, StickerParser.NEW_SETS, "stickerSets"))
    }

    @Test
    fun recentsKeepOnlyStickersInTheirOrder() {
        val answer = json(
            """{"sections":[{"type":"RECENTS","recentsList":[
                {"type":"GIF","id":4},{"type":"STICKER","id":50,"stickerId":5},
                {"type":"ANIMOJI","id":6},{"type":"STICKER","id":7},{"type":"EMOJI","id":8}
            ]}]}""",
        )
        assertEquals(listOf(5L, 7L), StickerParser.recents(answer))
    }

    @Test
    fun removingOtherRecentAssetsDoesNotRemoveStickersWithTheSameIds() {
        val removal = json(
            """{"updateType":"REMOVED","recentsList":[
                {"type":"GIF","id":5},{"type":"STICKER","stickerId":6},{"type":"EMOJI","id":7}
            ]}""",
        )
        assertEquals(listOf(5L, 7L), StickerParser.applyRecentsUpdate(listOf(5L, 6L, 7L), removal))
    }

    @Test
    fun theRecentStickerShelfIsEmptyWhenOnlyGifsAndEmojiRemain() {
        val afterClear = json(
            """{"updateType":"LIST_UPDATED","recentsList":[{"type":"GIF","id":4},{"type":"EMOJI","id":8}]}""",
        )
        assertEquals(emptyList<Long>(), StickerParser.applyRecentsUpdate(listOf(5L, 7L), afterClear))
    }

    @Test
    fun setsAndStickersReadTheirFields() {
        val set = StickerParser.sets(
            json("""{"stickerSets":[{"id":1,"name":"Креведко","iconUrl":"","stickers":[10,11],"link":"https://max.ru/s/1"}]}"""),
        ).single()
        assertEquals(StickerSet(1, "Креведко", null, listOf(10L, 11L), "https://max.ru/s/1"), set)
        val sticker = StickerParser.stickers(
            json("""{"stickers":[{"id":10,"url":"u","lottieUrl":"l","setId":1,"width":512,"height":512,"tags":["😀",""]}]}"""),
        ).single()
        assertEquals(Sticker(10, "u", "l", 1, 512, 512, listOf("😀")), sticker)
    }

    @Test
    fun aListPushAddsRemovesAndMoves() {
        val current = listOf(1L, 2L, 3L)
        assertEquals(listOf(4L, 1L, 2L, 3L), StickerParser.applyListUpdate(current, json("""{"updateType":"ADDED","id":4}""")))
        assertEquals(listOf(2L, 1L, 3L), StickerParser.applyListUpdate(current, json("""{"updateType":"ADDED","ids":[2]}""")))
        assertEquals(listOf(1L, 3L), StickerParser.applyListUpdate(current, json("""{"updateType":"REMOVED","ids":[2]}""")))
        assertEquals(listOf(2L, 3L, 1L), StickerParser.applyListUpdate(current, json("""{"updateType":"MOVED","id":1,"position":2}""")))
        assertEquals(current, StickerParser.applyListUpdate(current, json("""{"updateType":"MOVED","id":1}""")))
    }

    @Test
    fun aRecentsPushReplacesOrEdits() {
        val current = listOf(1L, 2L)
        assertEquals(
            listOf(9L),
            StickerParser.applyRecentsUpdate(current, json("""{"updateType":"LIST_UPDATED","recentsList":[{"type":"STICKER","stickerId":9}]}""")),
        )
        assertEquals(
            listOf(2L, 1L),
            StickerParser.applyRecentsUpdate(current, json("""{"updateType":"ADDED","recentsList":[{"type":"STICKER","stickerId":2}]}""")),
        )
        assertEquals(current, StickerParser.applyRecentsUpdate(current, json("""{"updateType":"ADDED"}""")))
    }
}
