package pw.komet.app.frontend.chats.chat.attach

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import pw.komet.app.data.media.GalleryAccess
import pw.komet.app.data.media.GalleryItem
import pw.komet.app.data.media.GalleryPermissions
import pw.komet.app.data.media.GallerySource
import pw.komet.app.data.media.PickedMediaStore
import pw.komet.app.data.media.crop.CropState
import pw.komet.app.frontend.chats.chat.attach.video.DeviceVideoTranscoding
import pw.komet.app.frontend.chats.chat.attach.video.SheetVideoEdits
import java.io.File

/**
 * What the sheet knows: how much of the gallery it may read, what it has read so far, and
 * what the user picked.
 *
 * Selection is insertion-ordered — the number drawn on a tile is its place in that order —
 * but what is SENT follows gallery order, so an album arrives the way it looks on screen.
 * There is no cap; the original has none either.
 *
 * Camera shots live beside the gallery rows, newest first, for as long as the sheet is open:
 * the camera app writes into the app's own cache, not into the gallery, so no query would
 * ever return them. Whatever is not sent is deleted by [close].
 */
class AttachmentSheetState(
    private val source: GallerySource,
    private val scope: CoroutineScope,
    val videos: SheetVideoEdits,
) {
    var access by mutableStateOf(GalleryAccess.Denied)
        private set
    var items by mutableStateOf<List<GalleryItem>>(emptyList())
        private set
    var shots by mutableStateOf<List<GalleryItem>>(emptyList())
        private set
    var hasMore by mutableStateOf(false)
        private set
    var loading by mutableStateOf(true)
        private set
    var selected by mutableStateOf<List<Long>>(emptyList())
        private set

    /**
     * What an edited photo carries, the original's `PhotoEditState`: the file that is now sent,
     * the file a crop is baked from, and how it was cropped. A drawing bakes onto what is
     * shown and becomes the new crop source, so a later crop keeps the drawing and still never
     * crops a crop; [cropSource] is null while that source is the picked photo itself.
     */
    data class PhotoEdit(val working: Uri, val cropSource: Uri?, val crop: CropState?)

    var edits by mutableStateOf<Map<Long, PhotoEdit>>(emptyMap())
        private set

    /** What the grid shows: the shots taken here, then the gallery, each as it was edited. */
    val visible: List<GalleryItem> by derivedStateOf {
        val gallery = if (shots.isEmpty()) items else shots + items
        if (edits.isEmpty()) gallery else gallery.map(::edited)
    }

    /** An edit replaces the address everywhere — grid tile, preview and what is sent. */
    fun edited(item: GalleryItem): GalleryItem =
        edits[item.id]?.let { item.copy(uri = it.working, editedFrom = item.uri) } ?: item

    private var loadingMore = false
    private var pendingShot: File? = null
    private val handedOver = HashSet<Long>()

    /** Re-read on every open: a cursor is cheap, and a cache outliving an account is a bug. */
    fun refresh(context: Context) {
        access = GalleryPermissions.current(context)
        if (access == GalleryAccess.Denied) {
            items = emptyList()
            hasMore = false
            loading = false
            return
        }
        scope.launch {
            val page = source.page(0, maxOf(items.size, GallerySource.PAGE_SIZE))
            items = page.items
            hasMore = page.hasMore
            val kept = page.items.mapTo(HashSet()) { it.id } + shots.map { it.id }
            selected = selected.filter { it in kept }
            loading = false
        }
    }

    fun loadMore() {
        if (loadingMore || !hasMore) return
        loadingMore = true
        scope.launch {
            val page = source.page(items.size)
            /**
             * MediaStore is live: one photo saved while the sheet is open shifts every row,
             * and the next page repeats the one at the boundary. A repeated id is not a
             * cosmetic duplicate — the grid keys on it and throws.
             */
            val known = items.mapTo(HashSet()) { it.id }
            items = items + page.items.filterNot { it.id in known }
            hasMore = page.hasMore && page.items.isNotEmpty()
            loadingMore = false
        }
    }

    fun toggle(item: GalleryItem) {
        selected = if (item.id in selected) selected - item.id else selected + item.id
    }

    /**
     * The crop replaces what this photo sends; the copy it replaces is deleted at once,
     * since only the last one can still be sent — unless it is the file crops are baked
     * from. The crop is always baked from that source, so the state is kept beside the file
     * and handed back when the editor reopens.
     */
    fun applyCrop(item: GalleryItem, working: File, crop: CropState) {
        val previous = edits[item.id]
        val edit = PhotoEdit(Uri.fromFile(working), previous?.cropSource, crop)
        edits = edits + (item.id to edit)
        previous?.working?.takeIf { it != edit.cropSource }?.let(PickedMediaStore::discard)
    }

    /**
     * A drawing or an adjustment is baked onto what is shown, and from then on it is what a
     * crop starts from: the crop that was there is already inside the picture.
     */
    fun applyBaked(item: GalleryItem, working: File) {
        val previous = edits[item.id]
        val uri = Uri.fromFile(working)
        edits = edits + (item.id to PhotoEdit(uri, uri, null))
        previous?.let(::discardEdit)
    }

    fun cropOf(item: GalleryItem): CropState? = edits[item.id]?.crop

    /** What a crop is baked FROM: cropping a crop would grind the picture down. */
    fun cropSource(item: GalleryItem): Uri =
        edits[item.id]?.cropSource ?: original(item).uri

    /** The file the camera app is to write the next shot to. */
    fun beginShot(context: Context): File {
        pendingShot?.delete()
        return PickedMediaStore.newShot(context).also { pendingShot = it }
    }

    /**
     * A shot joins the grid at its head and is handed back so the sheet can open it in the
     * preview, as the original does.
     */
    fun finishShot(taken: Boolean): GalleryItem? {
        val file = pendingShot ?: return null
        pendingShot = null
        if (!taken || file.length() == 0L) {
            file.delete()
            return null
        }
        val shot = GalleryItem(
            id = -(shots.size + 1L),
            uri = Uri.fromFile(file),
            isVideo = false,
            durationMs = 0L,
            width = 0,
            height = 0,
        )
        shots = listOf(shot) + shots
        return shot
    }

    /**
     * Gallery order, not selection order; with nothing picked, [fallback] is what the preview
     * was opened on, as the original's `_sendSelection(fallback:)` sends it — and it leaves
     * here EDITED, since the preview may have cropped it since it was opened. What leaves
     * here is no longer the sheet's to delete.
     */
    fun handOver(fallback: GalleryItem? = null): List<GalleryItem> {
        val picked = picks(fallback).map(videos::sent)
        picked.forEach { handedOver += it.id }
        return picked
    }

    /** What a send would take, before anything is handed over — the videos are exported first. */
    fun picks(fallback: GalleryItem? = null): List<GalleryItem> =
        visible.filter { it.id in selected }.ifEmpty { listOfNotNull(fallback?.let(::edited)) }

    /**
     * An edited photo leaves as its edit, so neither its original shot nor the source its crop
     * was baked from is sent; only the working file of a handed-over edit belongs to the queue.
     */
    fun close() {
        videos.close(handedOver)
        pendingShot?.delete()
        pendingShot = null
        shots.filter { it.id !in handedOver || it.id in edits }.forEach { PickedMediaStore.discard(it.uri) }
        edits.forEach { (id, edit) ->
            if (id in handedOver) {
                edit.cropSource?.takeIf { it != edit.working }?.let(PickedMediaStore::discard)
            } else {
                discardEdit(edit)
            }
        }
    }

    private fun original(item: GalleryItem): GalleryItem =
        (shots + items).firstOrNull { it.id == item.id } ?: item

    private fun discardEdit(edit: PhotoEdit) {
        PickedMediaStore.discard(edit.working)
        edit.cropSource?.takeIf { it != edit.working }?.let(PickedMediaStore::discard)
    }
}

@Composable
fun rememberAttachmentSheetState(scope: CoroutineScope): AttachmentSheetState {
    val context = LocalContext.current
    return remember(scope) {
        AttachmentSheetState(GallerySource(context), scope, SheetVideoEdits(DeviceVideoTranscoding(context)))
    }
}
