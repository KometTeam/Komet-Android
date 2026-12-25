package pw.komet.app.frontend.stories

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.text.TextPaint
import android.text.TextUtils
import android.util.Patterns
import androidx.compose.ui.graphics.nativeCanvas
import androidx.core.content.res.ResourcesCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import pw.komet.app.R
import pw.komet.app.data.media.PickedMediaStore
import pw.komet.app.data.media.crop.PhotoCropBaker
import pw.komet.app.data.media.edit.PhotoMarkupBaker
import pw.komet.app.data.media.video.VideoExportSpec
import pw.komet.app.data.media.video.VideoExporter
import pw.komet.app.data.media.video.VideoProbe
import pw.komet.app.data.media.video.VideoSize
import pw.komet.app.data.media.video.VideoSizing
import pw.komet.app.data.stories.StoryLinkLayer
import pw.komet.app.frontend.widgets.Symbols
import java.io.File
import java.net.URI

@Serializable
internal data class StorySticker(
    val url: String,
    val title: String,
    val x: Float = 0.5f,
    val y: Float = 0.5f,
    val scale: Float = 0.8f,
    val rotation: Float = 0f,
)

internal fun isStoryStickerUrl(text: String): Boolean {
    val uri = runCatching { URI(text) }.getOrNull() ?: return false
    return uri.scheme.equals("https", true) && uri.rawUserInfo == null && Patterns.WEB_URL.matcher(text).matches()
}

/** One canvas for the sticker preview, the encoded media and its clickable coordinates. */
internal class StoryStickerPainter(context: Context) {
    private val label = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 28f
        color = 0xff007aff.toInt()
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val icon = Paint(label).apply { typeface = ResourcesCompat.getFont(context, R.font.material_symbols) }
    private val background = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val linkIcon = Symbols.link.toChar().toString()

    private fun stickerText(draft: StorySticker): String {
        val text = draft.title.ifBlank {
            val host = draft.url.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#')
            if (host.startsWith("www.", true)) host.drop(4) else host
        }
        return TextUtils.ellipsize(text, label, 260f, TextUtils.TruncateAt.END).toString()
    }

    fun layer(draft: StorySticker): StoryLinkLayer {
        val width = 76f + label.measureText(stickerText(draft))
        return StoryLinkLayer(draft.x, draft.y, width * draft.scale / WIDTH, 52f * draft.scale / HEIGHT,
            draft.rotation, draft.url, checkResult = 0)
    }

    fun draw(canvas: Canvas, width: Float, height: Float, drafts: List<StorySticker>) {
        drafts.forEach { draft ->
            val text = stickerText(draft)
            val stickerWidth = 76f + label.measureText(text)
            val save = canvas.save()
            canvas.translate(draft.x * width, draft.y * height)
            canvas.rotate(draft.rotation)
            val scale = width / WIDTH * draft.scale
            canvas.scale(scale, scale)
            canvas.translate(-stickerWidth / 2f, -26f)
            canvas.drawRoundRect(0f, 0f, stickerWidth, 52f, 16f, 16f, background)
            canvas.drawText(linkIcon, 16f, 26f - (icon.descent() + icon.ascent()) / 2f, icon)
            canvas.drawText(text, 52f, 26f - (label.descent() + label.ascent()) / 2f, label)
            canvas.restoreToCount(save)
        }
    }

    private companion object {
        const val WIDTH = 360f
        const val HEIGHT = 640f
    }
}

internal suspend fun bakeStoryStickers(context: Context, uri: Uri, video: Boolean, stickers: List<StorySticker>): File? {
    val painter = StoryStickerPainter(context)
    if (!video) {
        val source = withContext(Dispatchers.IO) { PhotoCropBaker.decodeOriented(context, uri, 2048) } ?: return null
        try {
            return PhotoMarkupBaker.story(context, Color.BLACK, 1080f) { canvas ->
                val scale = minOf(1080f / source.width, 1920f / source.height)
                val dx = (1080f - source.width * scale) / 2
                val dy = (1920f - source.height * scale) / 2
                val rect = RectF(dx, dy, 1080f - dx, 1920f - dy)
                canvas.nativeCanvas.drawBitmap(source, null, rect, Paint(Paint.FILTER_BITMAP_FLAG))
                painter.draw(canvas.nativeCanvas, 1080f, 1920f, stickers)
            }
        } finally {
            source.recycle()
        }
    }
    val info = VideoProbe.info(context, uri) ?: return null
    val size = VideoSize(720, 1280)
    val overlay = withContext(Dispatchers.Default) {
        Bitmap.createBitmap(size.width, size.height, Bitmap.Config.ARGB_8888).also {
            painter.draw(Canvas(it), size.width.toFloat(), size.height.toFloat(), stickers)
        }
    }
    try {
        val target = PickedMediaStore.newEditedVideo(context)
        val spec = VideoExportSpec(startMs = 0L, endMs = null, removeAudio = false, output = size,
            bitrate = VideoSizing.bitrate(size, info.fps), overlay = overlay, fitInsideOutput = true)
        return target.takeIf { VideoExporter(context).export(uri, it, spec) {} }
    } finally {
        overlay.recycle()
    }
}
