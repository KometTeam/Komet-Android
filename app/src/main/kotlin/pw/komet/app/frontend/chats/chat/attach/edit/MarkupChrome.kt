package pw.komet.app.frontend.chats.chat.attach.edit

import androidx.compose.foundation.layout.WindowInsetsSides
import pw.komet.app.frontend.widgets.safeBarsPadding
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pw.komet.app.R
import pw.komet.app.frontend.chats.chat.attach.EditorDrawPanel
import pw.komet.app.frontend.chats.chat.attach.PenWheel
import pw.komet.app.frontend.chats.chat.attach.clickableNoRipple
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols

@Composable
internal fun MarkupTopBar(hasMarks: Boolean, onUndo: () -> Unit, onClearAll: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .safeBarsPadding(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
            .padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(48.dp).clickableNoRipple { if (hasMarks) onUndo() },
            contentAlignment = Alignment.Center,
        ) {
            SymbolIcon(
                Symbols.undo,
                color = if (hasMarks) Color.White else Color.White.copy(alpha = 0.24f),
                size = 24.dp,
            )
        }
        Spacer(Modifier.weight(1f))
        Box(
            Modifier
                .clickableNoRipple { if (hasMarks) onClearAll() }
                .padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            Text(
                text = stringResource(R.string.photo_editor_clear_all),
                color = if (hasMarks) Color.White else Color.White.copy(alpha = 0.24f),
                fontSize = 15.sp,
                lineHeight = 18.sp,
            )
        }
    }
}

/** The width of a stroke, read off a slider standing on its end at the left edge, as the original's. */
@Composable
internal fun StrokeWidthSlider(width: Float, onChange: (Float) -> Unit, modifier: Modifier = Modifier) {
    Box(modifier.width(36.dp).height(220.dp), contentAlignment = Alignment.Center) {
        EditorSlider(
            value = width,
            minimum = MIN_STROKE_WIDTH,
            maximum = MAX_STROKE_WIDTH,
            onChange = onChange,
            trackHeight = 3.dp,
            thumbRadius = 9.dp,
            modifier = Modifier.requiredWidth(220.dp).rotate(-90f),
        )
    }
}

@Composable
internal fun MarkupBottomPanel(
    tab: EditTab,
    tool: DrawTool,
    color: Color,
    shape: ShapeKind?,
    paletteOpen: Boolean,
    shapesOpen: Boolean,
    onColor: (Color) -> Unit,
    onTogglePalette: () -> Unit,
    onToggleShapes: () -> Unit,
    onTool: (DrawTool) -> Unit,
    onShape: (ShapeKind) -> Unit,
    onAddText: () -> Unit,
    onTab: (EditTab) -> Unit,
    onClose: () -> Unit,
    onApply: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().background(EditorDrawPanel).safeBarsPadding(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)) {
        if (paletteOpen) ColorPickerPanel(color = color, onChanged = onColor)
        if (shapesOpen && tab == EditTab.Draw) ShapesRow(color = color, selected = shape, onShape = onShape)
        when (tab) {
            EditTab.Draw -> DrawToolbar(
                tool = tool,
                color = color,
                shape = shape,
                onTogglePalette = onTogglePalette,
                onToggleShapes = onToggleShapes,
                onTool = onTool,
            )
            EditTab.Text -> TextToolbar(color = color, onTogglePalette = onTogglePalette, onAddText = onAddText)
            EditTab.Stickers -> Spacer(Modifier.height(56.dp))
        }
        Spacer(Modifier.height(2.dp))
        MarkupTabs(tab = tab, onTab = onTab, onClose = onClose, onApply = onApply)
    }
}

@Composable
private fun DrawToolbar(
    tool: DrawTool,
    color: Color,
    shape: ShapeKind?,
    onTogglePalette: () -> Unit,
    onToggleShapes: () -> Unit,
    onTool: (DrawTool) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().height(56.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Spacer(Modifier.width(10.dp))
        ColorButton(color, onTogglePalette)
        Row(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ToolButton(Symbols.edit, tool == DrawTool.Pen && shape == null) { onTool(DrawTool.Pen) }
            ToolButton(Symbols.ink_highlighter, tool == DrawTool.Marker && shape == null) { onTool(DrawTool.Marker) }
            ToolButton(Symbols.auto_awesome, tool == DrawTool.Neon && shape == null) { onTool(DrawTool.Neon) }
            ToolButton(Symbols.ink_eraser, tool == DrawTool.Eraser && shape == null) { onTool(DrawTool.Eraser) }
        }
        Box(Modifier.size(48.dp).clickableNoRipple(onToggleShapes), contentAlignment = Alignment.Center) {
            SymbolIcon(Symbols.add, color = if (shape != null) color else Color.White, size = 24.dp)
        }
        Spacer(Modifier.width(8.dp))
    }
}

@Composable
private fun TextToolbar(color: Color, onTogglePalette: () -> Unit, onAddText: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().height(56.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Spacer(Modifier.width(10.dp))
        ColorButton(color, onTogglePalette)
        Spacer(Modifier.width(14.dp))
        Row(
            modifier = Modifier.clickableNoRipple(onAddText).padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SymbolIcon(Symbols.add, color = Color.White, size = 24.dp)
            Spacer(Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.photo_editor_add_text),
                color = Color.White,
                fontSize = 15.sp,
                lineHeight = 18.sp,
            )
        }
    }
}

@Composable
private fun ColorButton(color: Color, onTap: () -> Unit) {
    Box(
        modifier = Modifier
            .size(32.dp)
            .background(Brush.sweepGradient(PenWheel), CircleShape)
            .clickableNoRipple(onTap)
            .padding(4.dp),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(color, CircleShape)
                .border(1.5.dp, Color.White, CircleShape),
        )
    }
}

@Composable
private fun ToolButton(icon: Int, selected: Boolean, onTap: () -> Unit) {
    Box(
        modifier = Modifier
            .padding(horizontal = 3.dp)
            .size(40.dp)
            .background(
                if (selected) Color.White.copy(alpha = 0.18f) else Color.Transparent,
                CircleShape,
            )
            .clickableNoRipple(onTap),
        contentAlignment = Alignment.Center,
    ) {
        SymbolIcon(icon, color = if (selected) Color.White else Color.White.copy(alpha = 0.6f), size = 24.dp)
    }
}

@Composable
private fun ShapesRow(color: Color, selected: ShapeKind?, onShape: (ShapeKind) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().height(48.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Shapes.forEach { (kind, icon) ->
            Box(
                Modifier.size(48.dp).clickableNoRipple { onShape(kind) },
                contentAlignment = Alignment.Center,
            ) {
                SymbolIcon(icon, color = if (selected == kind) color else Color.White, size = 24.dp)
            }
        }
    }
}

@Composable
private fun MarkupTabs(tab: EditTab, onTab: (EditTab) -> Unit, onClose: () -> Unit, onApply: () -> Unit) {
    val closeLabel = stringResource(R.string.video_viewer_close)
    val applyLabel = stringResource(R.string.photo_editor_done)
    Row(
        modifier = Modifier.fillMaxWidth().height(48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(48.dp).clickableNoRipple(onClose), contentAlignment = Alignment.Center) {
            SymbolIcon(Symbols.close, color = Color.White, modifier = Modifier.clearAndSetSemantics { contentDescription = closeLabel }, size = 24.dp)
        }
        Row(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MarkupTab(stringResource(R.string.photo_editor_tab_draw), tab == EditTab.Draw) { onTab(EditTab.Draw) }
            MarkupTab(stringResource(R.string.photo_editor_tab_stickers), selected = false, enabled = false) {}
            MarkupTab(stringResource(R.string.photo_editor_tab_text), tab == EditTab.Text) { onTab(EditTab.Text) }
        }
        Box(Modifier.size(48.dp).clickableNoRipple(onApply), contentAlignment = Alignment.Center) {
            SymbolIcon(Symbols.check, color = Color.White, modifier = Modifier.clearAndSetSemantics { contentDescription = applyLabel }, size = 24.dp)
        }
    }
}

@Composable
private fun MarkupTab(label: String, selected: Boolean, enabled: Boolean = true, onTap: () -> Unit) {
    Text(
        text = label,
        color = when {
            !enabled -> Color.White.copy(alpha = 0.24f)
            selected -> Color.White
            else -> Color.White.copy(alpha = 0.6f)
        },
        fontSize = 14.sp,
        lineHeight = 16.8.sp,
        fontWeight = if (selected) FontWeight.W700 else FontWeight.W500,
        letterSpacing = 0.5.sp,
        modifier = Modifier.clickableNoRipple { if (enabled) onTap() }.padding(horizontal = 10.dp, vertical = 8.dp),
    )
}

private val Shapes = listOf(
    ShapeKind.Circle to Symbols.circle,
    ShapeKind.Rectangle to Symbols.rectangle,
    ShapeKind.Star to Symbols.star,
    ShapeKind.Cloud to Symbols.cloud,
    ShapeKind.Arrow to Symbols.north_east,
)
