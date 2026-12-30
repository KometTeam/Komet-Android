package pw.komet.app.frontend.calls.call

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pw.komet.app.core.calls.CallDevice
import pw.komet.app.core.calls.GroupParticipant

class GroupGalleryTest {
    private fun member(index: Int, sharing: Boolean = false) = GroupParticipant(
        device = CallDevice("USER", index.toString(), 0),
        userId = index.toLong(),
        self = index == 0,
        muted = false,
        state = "ACTIVE",
        screenKey = if (sharing) "screen-$index" else null,
        screenSharing = sharing,
    )

    private val self = member(0)
    private val alice = member(1)
    private val bob = member(2)
    private val roster = listOf(self, alice, bob)

    @Test
    fun capacityChangesAtTheSameRatioInEitherOrientation() {
        assertEquals(6, galleryCapacity(100, 232))
        assertEquals(6, galleryCapacity(232, 100))
        assertEquals(4, galleryCapacity(100, 233))
        assertEquals(4, galleryCapacity(233, 100))
    }

    @Test
    fun speakerPagePrecedesWholeGalleriesAndEveryDeviceGetsExactlyOneSlot() {
        for (longSide in listOf(735, 1024)) {
            for (landscape in listOf(false, true)) {
                val width = if (landscape) longSide else 418
                val height = if (landscape) 418 else longSide
                val capacity = galleryCapacity(width, height)
                for (size in 1..9) {
                    val people = List(size) { member(it) }
                    val pages = GroupPages(people, capacity)
                    val first = if (size == 1) 0 else 1
                    assertEquals(size > 1, pages.speaker)
                    assertEquals(first, pages.firstGallery)
                    val chunks = people.chunked(capacity)
                    assertEquals(first + chunks.size, pages.count)
                    assertTrue(pages.gallery(first - 1).isEmpty())
                    assertTrue(pages.gallery(pages.count).isEmpty())
                    for ((index, chunk) in chunks.withIndex()) {
                        assertEquals(chunk, pages.gallery(index + first))
                        val rects = galleryRects(width, height, chunk.size, landscape, index == 0, capacity, 6)
                        assertEquals(chunk.size, rects.size)
                        val rows = rects.groupingBy { it.y }.eachCount().values.toList()
                        assertEquals(expectedRows(chunk.size, landscape, index == 0), rows)
                        for ((i, rect) in rects.withIndex()) {
                            assertTrue(rect.width > 0 && rect.height > 0)
                            assertTrue(rect.x >= 6 && rect.x + rect.width <= width - 6)
                            assertTrue(rect.y >= 6 && rect.y + rect.height <= height - 6)
                            if (landscape) assertTrue(rect.width in rect.height..rect.height * 4 / 3)
                            for (previous in rects.take(i)) {
                                assertTrue(
                                    previous.x + previous.width + 6 <= rect.x ||
                                        previous.y + previous.height + 6 <= rect.y,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    private fun expectedRows(count: Int, landscape: Boolean, first: Boolean): List<Int> = when {
        !landscape && first && count == 2 -> listOf(1, 1)
        !landscape -> List(count / 2) { 2 } + List(count % 2) { 1 }
        count <= 3 -> listOf(count)
        count == 4 -> listOf(2, 2)
        else -> listOf(3, count - 3)
    }

    @Test
    fun portraitFirstPageFillsThenCentersTwoRowsWithoutMovingTheOddTileRight() {
        fun page(count: Int) = galleryRects(418, 624, count, false, true, 6, 6)
        assertEquals(listOf(GalleryRect(6, 6, 406, 612)), page(1))
        assertEquals(listOf(GalleryRect(6, 6, 406, 303), GalleryRect(6, 315, 406, 303)), page(2))
        assertEquals(GalleryRect(6, 109, 200, 200), page(3).first())
        assertEquals(GalleryRect(6, 315, 200, 200), page(3).last())
        assertEquals(page(3), page(4).take(3))
        assertEquals(GalleryRect(6, 418, 200, 200), page(5).last())
        assertEquals(page(5), page(6).take(5))
    }

    @Test
    fun laterPortraitPagesStartAtTheUpperLeftAndKeepEmptySlots() {
        for (capacity in listOf(4, 6)) {
            fun page(count: Int) = galleryRects(418, 1024, count, false, false, capacity, 6)
            val full = page(capacity)
            assertEquals(GalleryRect(6, 6, 200, if (capacity == 4) 503 else 333), full.first())
            for (count in 1 until capacity) assertEquals(full.take(count), page(count))
        }
    }

    @Test
    fun landscapeCentersEachRowAndFitsTheSameWayOnEveryPage() {
        fun page(count: Int, first: Boolean) = galleryRects(1024, 418, count, true, first, 6, 6)
        for (count in 1..6) assertEquals(page(count, true), page(count, false))
        assertEquals(GalleryRect(241, 6, 541, 406), page(1, false).single())
        assertEquals(GalleryRect(6, 42, 333, 333), page(3, true).first())
        val five = page(5, true)
        assertEquals(GalleryRect(107, 6, 266, 200), five.first())
        assertEquals(GalleryRect(243, 212, 266, 200), five[3])
        assertEquals(page(4, true).takeLast(2), five.takeLast(2))
    }

    @Test
    fun orderingUsesFreshRowsKeepsDevicesOfOneUserSeparateAndAppendsNewcomersInSourceOrder() {
        val second = alice.copy(device = alice.device.copy(index = 1))
        val muted = alice.copy(muted = true)
        val previous = roster + member(5)
        val next = listOf(member(4), bob, second, self, muted, member(3))
        assertEquals(
            listOf(self, muted, bob, member(4), second, member(3)),
            orderedParticipants(previous, next, null),
        )
        assertEquals(
            listOf(self, second, muted, bob, member(4), member(3)),
            orderedParticipants(previous, next, second.device),
        )
        assertEquals(roster, orderedParticipants(roster, roster.reversed(), self.device))
    }

    @Test
    fun speakerFollowsRemoteDominanceAndManualChoiceLastsUntilAnotherSpeakerTakesOver() {
        val state = SpeakerSelection().update(roster, bob.device)
        assertNull(state.large(listOf(self), self.device))
        assertEquals(bob, state.large(roster, bob.device))
        val manual = state.select(alice.device).update(roster.reversed(), bob.device)
        assertEquals(alice, manual.large(roster, bob.device))
        val next = roster + member(3)
        val changed = manual.update(next, member(3).device)
        assertEquals(member(3), changed.large(next, member(3).device))
        assertEquals(member(3), changed.update(next, null).large(next, null))
        assertEquals(alice, changed.update(roster, self.device).large(roster, self.device))
    }

    @Test
    fun screenStartPinsOnceAndEndReleasesOnlyTheAutomaticPin() {
        val sharing = listOf(self, member(1, sharing = true), bob)
        val state = SpeakerSelection().update(sharing, bob.device)
        assertEquals(alice.device, state.autoPin)
        assertEquals(alice.device, state.pinned)
        assertEquals(sharing[1], state.large(sharing, bob.device))
        val ended = state.update(roster, bob.device)
        assertNull(ended.autoPin)
        assertNull(ended.pinned)
        assertEquals(bob, ended.large(roster, bob.device))
        val restarted = ended.update(sharing, bob.device)
        assertEquals(alice.device, restarted.autoPin)
        val unpinned = restarted.togglePin(alice.device).update(sharing.reversed(), bob.device)
        assertNull(unpinned.autoPin)
        assertNull(unpinned.pinned)
        assertEquals(bob, unpinned.large(sharing, bob.device))
        val explicit = unpinned.togglePin(alice.device).update(roster, bob.device)
        assertEquals(alice.device, explicit.pinned)
        assertNull(explicit.autoPin)
    }

    @Test
    fun newestShareTakesOverAndAnOlderShareEndingDoesNotClearIt() {
        val first = listOf(self, member(1, sharing = true), bob)
        val both = listOf(self, member(1, sharing = true), member(2, sharing = true))
        val last = listOf(self, alice, member(2, sharing = true))
        val state = SpeakerSelection().update(first, null).update(both, null)
        assertEquals(bob.device, state.autoPin)
        assertEquals(bob.device, state.update(last, alice.device).pinned)
        val chosen = state.select(alice.device).update(last, null)
        assertNull(chosen.autoPin)
        assertEquals(alice, chosen.large(last, null))
    }

    @Test
    fun shareTemporarilyReplacesAPinButDoesNotRestoreItAfterAManualChangeOrDeparture() {
        val pinned = SpeakerSelection().togglePin(bob.device)
        val screen = listOf(self, member(1, sharing = true), bob)
        val during = pinned.update(screen, alice.device)
        assertEquals(screen[1], during.large(screen, alice.device))
        assertEquals(alice.device, during.autoPin)
        assertEquals(self.device, during.togglePin(self.device).update(roster, null).pinned)
        assertNull(during.update(listOf(self, screen[1]), null).update(roster, null).pinned)
        val after = during.update(roster, null)
        assertEquals(bob.device, after.pinned)
        val left = after.update(listOf(self, alice), alice.device)
        assertNull(left.pinned)
        assertEquals(alice, left.large(roster, alice.device))
    }
}
