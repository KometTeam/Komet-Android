package pw.komet.app.frontend.chats.chat.attach.edit

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.neverEqualPolicy
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.Color

/**
 * What the draw editor holds, the state of the original's `_MarkupEditorState`.
 *
 * Points are the original's logical pixels — dp — measured from the picture's top-left, so
 * every width, reach and padding below reads exactly as the Dart source writes it. The gesture
 * handler asks this object instead of capturing composition values, which would go stale the
 * moment a tool or a selection changes.
 *
 * A stroke being drawn grows in place and is re-assigned to [live] under a never-equal policy,
 * rather than being copied on every point: a long scribble would otherwise be rebuilt hundreds
 * of times, and an equal value would not tell the canvas to draw again.
 */
@Stable
internal class MarkupEditorState(
    initialMarks: List<EditMark> = emptyList(),
    private val boxOf: (TextMark) -> Size,
) {
    var marks by mutableStateOf(initialMarks)
        private set
    var live by mutableStateOf<EditMark?>(null, neverEqualPolicy())
        private set
    var tool by mutableStateOf(DrawTool.Pen)
        private set
    var shape by mutableStateOf<ShapeKind?>(null)
        private set
    var color by mutableStateOf(Color.White)
        private set
    var strokeWidth by mutableFloatStateOf(DEFAULT_STROKE_WIDTH)
    var tab by mutableStateOf(EditTab.Draw)
        private set
    var paletteOpen by mutableStateOf(false)
        private set
    var shapesOpen by mutableStateOf(false)
        private set
    private var selectedId by mutableStateOf<Long?>(null)

    /** The box the picture is shown in, in dp; new text is centred on it and the bake scales from it. */
    var canvasSize: Size = Size.Zero

    private var nextTextId = initialMarks.filterIsInstance<TextMark>().maxOfOrNull { it.id + 1 } ?: 1L
    private var draggingId: Long? = null
    private var resize: TextResize? = null
    private var liveStroke: MutableList<Offset>? = null

    /** The selection is only shown, and only acted on, while the text tab is open. */
    val selectedText: TextMark?
        get() = if (tab == EditTab.Text) textById(selectedId) else null

    fun press(point: Offset) {
        if (tab == EditTab.Text) {
            pressText(point)
            return
        }
        val kind = shape
        if (kind != null) {
            live = ShapeMark(kind, point, point, color, strokeWidth)
        } else {
            val points = mutableListOf(point)
            liveStroke = points
            live = StrokeMark(points, color, strokeWidth, tool)
        }
    }

    fun move(point: Offset) {
        if (tab == EditTab.Text) {
            moveText(point)
            return
        }
        val current = live
        if (current is ShapeMark) {
            live = current.copy(end = point)
            return
        }
        val points = liveStroke ?: return
        if (points.isEmpty() || (point - points.last()).getDistance() >= MIN_POINT_STEP) {
            points += point
            live = current
        }
    }

    fun lift() {
        if (tab == EditTab.Text) {
            resize = null
            draggingId = null
            return
        }
        when (val current = live) {
            is ShapeMark -> {
                if ((current.end - current.start).getDistance() > MIN_SHAPE_SIZE) marks = marks + current
                shape = null
            }
            is StrokeMark -> {
                val points = liveStroke.orEmpty()
                if (points.isNotEmpty()) marks = marks + current.copy(points = points.toList())
            }
            else -> Unit
        }
        live = null
        liveStroke = null
    }

    fun undo() {
        val last = marks.lastOrNull() ?: return
        if (last is TextMark && last.id == selectedId) selectedId = null
        marks = marks.dropLast(1)
    }

    fun clearAll() {
        if (marks.isEmpty()) return
        selectedId = null
        marks = emptyList()
    }

    fun addText(text: String, center: Offset = canvasSize.center) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        val mark = TextMark(
            id = nextTextId++,
            text = trimmed,
            position = center,
            color = color,
            fontSize = DEFAULT_TEXT_SIZE,
        )
        marks = marks + mark
        selectedId = mark.id
    }

    /** A colour picked on the text tab also repaints the selected text, as the original does. */
    fun pickColor(picked: Color) {
        color = picked
        if (tab != EditTab.Text) return
        val id = selectedId ?: return
        marks = marks.map { if (it is TextMark && it.id == id) it.copy(color = picked) else it }
    }

    fun pickTool(picked: DrawTool) {
        tool = picked
        shape = null
        shapesOpen = false
    }

    fun pickShape(picked: ShapeKind) {
        shape = picked
        shapesOpen = false
    }

    fun openTab(picked: EditTab) {
        tab = picked
        paletteOpen = false
        shapesOpen = false
        if (picked != EditTab.Draw) shape = null
    }

    fun togglePalette() {
        paletteOpen = !paletteOpen
        shapesOpen = false
    }

    fun toggleShapes() {
        shapesOpen = !shapesOpen
        paletteOpen = false
    }

    private fun pressText(point: Offset) {
        val selected = textById(selectedId)
        if (selected != null && textMarkNearHandle(selected, boxOf(selected), point)) {
            resize = TextResize.grab(selected, point)
            return
        }
        val hit = marks.asReversed().firstOrNull { it is TextMark && textMarkContains(it, boxOf(it), point) }
            as TextMark?
        draggingId = hit?.id
        if (hit != null) selectedId = hit.id
    }

    private fun moveText(point: Offset) {
        val grip = resize
        if (grip != null) {
            val id = selectedId ?: return
            replaceText(id) { grip.applyTo(it, point) }
            return
        }
        val id = draggingId ?: return
        replaceText(id) { it.copy(position = point) }
    }

    private fun replaceText(id: Long, change: (TextMark) -> TextMark) {
        marks = marks.map { if (it is TextMark && it.id == id) change(it) else it }
    }

    private fun textById(id: Long?): TextMark? =
        id?.let { wanted -> marks.firstOrNull { it is TextMark && it.id == wanted } as TextMark? }

    private companion object {
        const val MIN_POINT_STEP = 2f
        const val MIN_SHAPE_SIZE = 4f
    }
}
