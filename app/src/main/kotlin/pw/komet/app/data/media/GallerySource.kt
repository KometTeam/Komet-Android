package pw.komet.app.data.media

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * One row of the device gallery. [id] is the MediaStore id and identifies the item
 * everywhere — selection, tile keys, thumbnail cache.
 *
 * [width] and [height] are whatever the row carries and are often 0 on real devices; the
 * real size is measured from the staged copy when the file is actually sent, so nothing
 * downstream depends on them being right here.
 *
 * [editedFrom] is the picked item's own address once an editor has replaced [uri]: a photo
 * sent as a file keeps the name it has in the gallery.
 */
data class GalleryItem(
    val id: Long,
    val uri: Uri,
    val isVideo: Boolean,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val editedFrom: Uri? = null,
)

data class GalleryPage(val items: List<GalleryItem>, val hasMore: Boolean) {
    companion object {
        val Empty = GalleryPage(emptyList(), hasMore = false)
    }
}

/**
 * The device gallery, read straight from MediaStore.
 *
 * Photos and videos come from ONE query over the files collection: two queries merged in
 * Kotlin would not interleave the same way under paging, and the original reads them
 * together for exactly that reason.
 *
 * Paging is offset-based over a lazily windowed cursor rather than SQL LIMIT/OFFSET, which
 * MediaProvider rejects from Android 10 and which the Bundle form cannot replace below 26.
 * Reading one cursor and seeking into it works on every supported release.
 */
class GallerySource(private val context: Context) {
    suspend fun page(offset: Int, limit: Int = PAGE_SIZE): GalleryPage =
        withContext(Dispatchers.IO) { query(offset, limit) }

    private fun query(offset: Int, limit: Int): GalleryPage {
        val cursor = context.contentResolver.query(
            COLLECTION,
            PROJECTION,
            SELECTION,
            null,
            SORT_ORDER,
        ) ?: return GalleryPage.Empty

        return cursor.use {
            val total = it.count
            if (offset >= total || !it.moveToPosition(offset)) {
                return@use GalleryPage(emptyList(), hasMore = false)
            }
            val idColumn = it.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
            val typeColumn = it.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MEDIA_TYPE)
            val durationColumn = it.getColumnIndex(DURATION)
            val widthColumn = it.getColumnIndex(MediaStore.MediaColumns.WIDTH)
            val heightColumn = it.getColumnIndex(MediaStore.MediaColumns.HEIGHT)

            val items = ArrayList<GalleryItem>(minOf(limit, total - offset))
            do {
                val id = it.getLong(idColumn)
                val isVideo = it.getInt(typeColumn) == MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO
                items += GalleryItem(
                    id = id,
                    uri = ContentUris.withAppendedId(collectionOf(isVideo), id),
                    isVideo = isVideo,
                    durationMs = if (isVideo && durationColumn >= 0) it.getLong(durationColumn) else 0L,
                    width = if (widthColumn >= 0) it.getInt(widthColumn) else 0,
                    height = if (heightColumn >= 0) it.getInt(heightColumn) else 0,
                )
            } while (items.size < limit && it.moveToNext())

            GalleryPage(items, hasMore = offset + items.size < total)
        }
    }

    /**
     * The per-row address must come from the typed collection: a video id appended to the
     * files collection is not accepted by the thumbnail loaders or by the metadata reader.
     */
    private fun collectionOf(isVideo: Boolean): Uri =
        if (isVideo) MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        else MediaStore.Images.Media.EXTERNAL_CONTENT_URI

    companion object {
        const val PAGE_SIZE = 120

        @Suppress("InlinedApi")
        private const val DURATION = MediaStore.MediaColumns.DURATION

        private val COLLECTION: Uri = MediaStore.Files.getContentUri("external")

        @Suppress("InlinedApi")
        private val PROJECTION = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.Files.FileColumns.MEDIA_TYPE,
            MediaStore.MediaColumns.DURATION,
            MediaStore.MediaColumns.WIDTH,
            MediaStore.MediaColumns.HEIGHT,
        )

        private const val SELECTION =
            "${MediaStore.Files.FileColumns.MEDIA_TYPE} IN (" +
                "${MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE}, " +
                "${MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO})"

        /**
         * The original sorts on DATE_ADDED alone. That column counts whole seconds, so a
         * burst of photos shares one value and offset paging over it can repeat or skip a
         * row — the id breaks the tie. A deliberate deviation.
         */
        private const val SORT_ORDER =
            "${MediaStore.MediaColumns.DATE_ADDED} DESC, ${MediaStore.MediaColumns._ID} DESC"
    }
}
