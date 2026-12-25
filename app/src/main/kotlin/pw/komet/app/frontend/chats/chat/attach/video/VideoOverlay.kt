package pw.komet.app.frontend.chats.chat.attach.video

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import pw.komet.app.data.media.edit.vignettePaint
import pw.komet.app.data.media.video.VideoSize
import pw.komet.app.frontend.chats.chat.attach.edit.MarkupPainter
import pw.komet.app.frontend.chats.chat.attach.edit.measureMarkupText
import androidx.compose.ui.graphics.Canvas as ComposeCanvas

/**
 * What is laid over an exported video, the original's `bakeVideoOverlay`: the vignette and the
 * drawing, painted once at the output size. The export has no composition to lay text out in,
 * so it measures the text itself, at the same density of one the editor used.
 */
object VideoOverlay {
    fun bake(context: Context, edit: VideoEdit, output: VideoSize): Bitmap? {
        val vignette = vignettePaint(edit.adjust, output.width.toFloat(), output.height.toFloat())
        if (vignette == null && !edit.hasMarks) return null
        val bitmap = runCatching { Bitmap.createBitmap(output.width, output.height, Bitmap.Config.ARGB_8888) }
            .getOrNull() ?: return null
        vignette?.let {
            android.graphics.Canvas(bitmap).drawRect(0f, 0f, output.width.toFloat(), output.height.toFloat(), it)
        }
        if (edit.hasMarks) {
            val measurer = TextMeasurer(createFontFamilyResolver(context), Density(1f), LayoutDirection.Ltr)
            val painter = MarkupPainter { measureMarkupText(measurer, it) }
            val canvas = ComposeCanvas(bitmap.asImageBitmap())
            canvas.save()
            canvas.scale(output.width / edit.marksCanvas.width, output.height / edit.marksCanvas.height)
            painter.paint(canvas, edit.marksCanvas, edit.marks)
            canvas.restore()
        }
        return bitmap
    }
}
