package pw.komet.app.frontend.calls.call

import pw.komet.app.core.calls.CallDevice
import pw.komet.app.core.calls.GroupParticipant

internal fun galleryCapacity(width: Int, height: Int): Int =
    if (maxOf(width, height) * 100L >= minOf(width, height) * 233L) 4 else 6

internal data class GalleryRect(val x: Int, val y: Int, val width: Int, val height: Int)

internal fun galleryRects(
    width: Int,
    height: Int,
    count: Int,
    landscape: Boolean,
    firstPage: Boolean,
    capacity: Int,
    gap: Int,
): List<GalleryRect> {
    if (count <= 0) return emptyList()
    val columns = when {
        !landscape -> if (firstPage && count <= 2) 1 else 2
        count == 4 -> 2
        else -> minOf(count, 3)
    }
    val rows = if (!landscape && !firstPage) capacity / 2 else (count + columns - 1) / columns
    val heightSlots = if (!landscape && firstPage && count in 3..4) 3 else rows
    val spacing = gap.coerceIn(0, minOf(width / (columns + 1), height / (heightSlots + 1)))
    val cellWidth = (width - spacing * (columns + 1)) / columns
    val cellHeight = (height - spacing * (heightSlots + 1)) / heightSlots
    val tileHeight = if (landscape) minOf(cellHeight, cellWidth) else cellHeight
    val tileWidth = if (landscape) minOf(cellWidth, tileHeight * 4 / 3) else cellWidth
    val top = (height - rows * tileHeight - (rows - 1) * spacing) / 2
    return List(count) { index ->
        val row = index / columns
        val rowColumns = if (landscape) minOf(columns, count - row * columns) else columns
        val left = (width - rowColumns * tileWidth - (rowColumns - 1) * spacing) / 2
        GalleryRect(
            x = left + index % columns * (tileWidth + spacing),
            y = top + row * (tileHeight + spacing),
            width = tileWidth,
            height = tileHeight,
        )
    }
}

internal data class GroupPages(val participants: List<GroupParticipant>, val capacity: Int) {
    val speaker = participants.any { !it.self }
    val firstGallery = if (speaker) 1 else 0
    val count = firstGallery + maxOf(1, (participants.size + capacity - 1) / capacity)

    fun gallery(page: Int): List<GroupParticipant> {
        if (page !in firstGallery until count) return emptyList()
        val start = (page - firstGallery) * capacity
        return participants.subList(start, minOf(start + capacity, participants.size))
    }
}

internal fun orderedParticipants(
    previous: List<GroupParticipant>,
    participants: List<GroupParticipant>,
    pinned: CallDevice?,
): List<GroupParticipant> {
    val remaining = participants.associateByTo(linkedMapOf()) { it.device }
    return buildList(remaining.size) {
        participants.firstOrNull { it.self }?.let {
            add(it)
            remaining.remove(it.device)
        }
        pinned?.let { remaining.remove(it) }?.let { add(it) }
        for (member in previous) remaining.remove(member.device)?.let { add(it) }
        addAll(remaining.values)
    }
}

internal data class SpeakerSelection(
    val pinned: CallDevice? = null,
    val autoPin: CallDevice? = null,
    private val selected: CallDevice? = null,
    private val lastDominant: CallDevice? = null,
    private val sharing: Set<CallDevice> = emptySet(),
    private val savedPin: CallDevice? = null,
) {
    fun togglePin(device: CallDevice): SpeakerSelection =
        copy(pinned = device.takeUnless { it == pinned }, autoPin = null, selected = null, savedPin = null)

    fun select(device: CallDevice): SpeakerSelection =
        if (device == pinned) this else copy(pinned = null, autoPin = null, selected = device, savedPin = null)

    fun update(participants: List<GroupParticipant>, dominant: CallDevice?): SpeakerSelection {
        val screens = participants.mapNotNullTo(linkedSetOf()) { if (!it.self && it.screenSharing) it.device else null }
        val explicit = (if (autoPin == null) pinned else savedPin)?.takeIf { participants.hasDevice(it) }
        val automatic = screens.firstOrNull { it !in sharing } ?: autoPin?.takeIf { it in screens }
        val current = participants.remote(dominant)?.device ?: lastDominant?.takeIf { participants.hasDevice(it) }
        return copy(
            pinned = automatic ?: explicit,
            autoPin = automatic,
            selected = selected?.takeIf { automatic == null && current == lastDominant && participants.hasDevice(it) },
            lastDominant = current,
            sharing = screens,
            savedPin = explicit?.takeIf { automatic != null },
        )
    }

    fun large(participants: List<GroupParticipant>, dominant: CallDevice?): GroupParticipant? =
        participants.firstOrNull { it.device == (pinned ?: selected) }
            ?: participants.remote(dominant)
            ?: participants.remote(lastDominant)
            ?: participants.firstOrNull { !it.self }

    private fun List<GroupParticipant>.remote(device: CallDevice?) = firstOrNull { !it.self && it.device == device }

    private fun List<GroupParticipant>.hasDevice(device: CallDevice) = any { it.device == device }
}
