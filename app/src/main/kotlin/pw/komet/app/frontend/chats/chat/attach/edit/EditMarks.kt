package pw.komet.app.frontend.chats.chat.attach.edit

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

enum class DrawTool { Pen, Marker, Neon, Eraser }

enum class ShapeKind { Circle, Rectangle, Star, Cloud, Arrow }

enum class EditTab { Draw, Stickers, Text }

/** What the draw editor has put on the picture, the original's `EditMark` family. */
sealed interface EditMark

data class StrokeMark(
    val points: List<Offset>,
    val color: Color,
    val width: Float,
    val tool: DrawTool,
) : EditMark

data class ShapeMark(
    val kind: ShapeKind,
    val start: Offset,
    val end: Offset,
    val color: Color,
    val width: Float,
) : EditMark

/**
 * A line of text on the picture. The original drags a mutable object around and tells marks
 * apart by identity; here a mark is a value and carries an [id], so a move is an ordinary
 * state change and the selection survives it.
 */
data class TextMark(
    val id: Long,
    val text: String,
    val position: Offset,
    val color: Color,
    val fontSize: Float,
    val rotation: Float = 0f,
) : EditMark

/** The box a text mark takes, its laid-out size plus the original's padding. */
fun textMarkBox(layout: Size): Size = Size(layout.width + TEXT_PADDING_X, layout.height + TEXT_PADDING_Y)

/** The point in the mark's own upright space: what a hit test compares against its box. */
fun textMarkLocal(mark: TextMark, point: Offset): Offset {
    val v = point - mark.position
    val c = cos(-mark.rotation)
    val s = sin(-mark.rotation)
    return Offset(v.x * c - v.y * s, v.x * s + v.y * c)
}

fun textMarkContains(mark: TextMark, box: Size, point: Offset): Boolean {
    val local = textMarkLocal(mark, point)
    return kotlin.math.abs(local.x) <= box.width / 2f && kotlin.math.abs(local.y) <= box.height / 2f
}

/** The two grips on the sides of a selected text, which resize and turn it at once. */
fun textMarkHandles(mark: TextMark, box: Size): Pair<Offset, Offset> {
    val half = box.width / 2f
    val c = cos(mark.rotation)
    val s = sin(mark.rotation)
    return mark.position + Offset(-half * c, -half * s) to mark.position + Offset(half * c, half * s)
}

fun textMarkNearHandle(mark: TextMark, box: Size, point: Offset): Boolean {
    val (left, right) = textMarkHandles(mark, box)
    return (point - left).getDistance() < HANDLE_REACH || (point - right).getDistance() < HANDLE_REACH
}

/**
 * What the finger held when a grip was grabbed: the size and turn are read back from how far
 * and how much the finger has moved since, so the text follows it without jumping.
 */
data class TextResize(
    val baseSize: Float,
    val baseDistance: Float,
    val baseRotation: Float,
    val baseAngle: Float,
) {
    fun applyTo(mark: TextMark, point: Offset): TextMark {
        val v = point - mark.position
        val angle = atan2(v.y, v.x)
        return mark.copy(
            fontSize = (baseSize * v.getDistance() / baseDistance).coerceIn(MIN_FONT_SIZE, MAX_FONT_SIZE),
            rotation = baseRotation + (angle - baseAngle),
        )
    }

    companion object {
        fun grab(mark: TextMark, point: Offset): TextResize {
            val v = point - mark.position
            return TextResize(
                baseSize = mark.fontSize,
                baseDistance = max(MIN_GRAB_DISTANCE, v.getDistance()),
                baseRotation = mark.rotation,
                baseAngle = atan2(v.y, v.x),
            )
        }
    }
}

const val DEFAULT_TEXT_SIZE = 34f
const val MIN_STROKE_WIDTH = 2f
const val MAX_STROKE_WIDTH = 40f
const val DEFAULT_STROKE_WIDTH = 8f

private const val TEXT_PADDING_X = 32f
private const val TEXT_PADDING_Y = 24f
private const val HANDLE_REACH = 26f
private const val MIN_FONT_SIZE = 10f
private const val MAX_FONT_SIZE = 200f
private const val MIN_GRAB_DISTANCE = 8f
