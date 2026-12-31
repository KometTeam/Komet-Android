package pw.komet.app.frontend.stories

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Brush
import androidx.compose.material.icons.outlined.Crop
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VideoSettings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import pw.komet.app.R
import pw.komet.app.core.config.AppearanceConfig
import pw.komet.app.frontend.widgets.NavEaseOutQuint

@Composable
internal fun StoryEditorPage(
    canGoBack: Boolean,
    canContinue: Boolean,
    notice: String?,
    onBack: () -> Unit,
    onReplace: (() -> Unit)?,
    onNext: () -> Unit,
    onDraw: (() -> Unit)?,
    onText: (() -> Unit)?,
    onLink: (() -> Unit)?,
    onCrop: (() -> Unit)?,
    onAdjust: (() -> Unit)?,
    onVideoEdit: (() -> Unit)?,
    preview: @Composable () -> Unit,
) {
    val tools = buildList {
        onDraw?.let { add(StoryTool(Icons.Outlined.Brush, R.string.story_publish_draw, it)) }
        onLink?.let { add(StoryTool(Icons.Outlined.Link, R.string.story_link_sticker, it)) }
        onText?.let { add(StoryTool(Icons.Outlined.TextFields, R.string.photo_editor_add_text, it)) }
        onCrop?.let { add(StoryTool(Icons.Outlined.Crop, R.string.story_publish_crop, it)) }
        onAdjust?.let { add(StoryTool(Icons.Outlined.Tune, R.string.story_publish_adjust, it)) }
        onVideoEdit?.let { add(StoryTool(Icons.Outlined.VideoSettings, R.string.story_editor_video, it)) }
    }

    Column(
        Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.TopCenter) {
            Box(Modifier.aspectRatio(9f / 16f).clip(RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                preview()
                Row(
                    Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    EditorOverlayButton(Icons.AutoMirrored.Outlined.ArrowBack, R.string.tab_bar_back, canGoBack, onBack)
                    if (onReplace != null) {
                        EditorOverlayButton(Icons.Outlined.PhotoLibrary, R.string.story_publish_choose_media, true, onReplace)
                    }
                }
            }
        }
        if (notice != null) {
            Text(
                text = notice,
                modifier = Modifier.widthIn(max = 640.dp).fillMaxWidth().heightIn(max = 96.dp)
                    .verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White,
            )
        }
        EditorToolbar(tools, canContinue, onNext, Modifier.widthIn(max = 640.dp).fillMaxWidth())
    }
}

private data class StoryTool(val icon: ImageVector, val label: Int, val select: () -> Unit)

@Composable
private fun EditorOverlayButton(icon: ImageVector, label: Int, enabled: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(48.dp)) {
        Box(Modifier.size(40.dp).background(Color.Black.copy(alpha = 0.62f), CircleShape), contentAlignment = Alignment.Center) {
            Icon(icon, stringResource(label), tint = Color.White.copy(alpha = if (enabled) 1f else 0.4f))
        }
    }
}

@Composable
private fun EditorToolbar(tools: List<StoryTool>, canContinue: Boolean, onNext: () -> Unit, modifier: Modifier) {
    val motion = AppearanceConfig.motion && !LocalInspectionMode.current
    var entered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { entered = true }
    val appearance = animateFloatAsState(
        targetValue = if (entered || !motion) 1f else 0f,
        animationSpec = tween(if (motion) 450 else 0, easing = LinearEasing),
        label = "Story editor tools",
    )
    Row(
        modifier.heightIn(min = 56.dp).padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
            tools.forEachIndexed { index, tool ->
                IconButton(onClick = tool.select, modifier = Modifier.size(48.dp).toolEntrance(appearance, index, tools.size)) {
                    Icon(tool.icon, stringResource(tool.label), tint = Color.White)
                }
            }
        }
        Spacer(Modifier.width(6.dp))
        Button(
            onClick = onNext,
            enabled = canContinue,
            modifier = Modifier.toolEntrance(appearance, tools.size, tools.size),
            shape = CircleShape,
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            colors = ButtonDefaults.buttonColors(disabledContainerColor = Color.DarkGray, disabledContentColor = Color.LightGray),
        ) {
            Text(stringResource(R.string.create_group_next), style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.width(4.dp))
            Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, modifier = Modifier.size(16.dp))
        }
    }
}

/** Telegram's preview buttons rise 24 dp, staggered across one 450 ms entrance. */
private fun Modifier.toolEntrance(appearance: State<Float>, index: Int, lastIndex: Int): Modifier = graphicsLayer {
    val start = if (lastIndex == 0) 0f else 0.35f * index / lastIndex
    val progress = NavEaseOutQuint.transform(((appearance.value - start) / (1f - 0.35f)).coerceIn(0f, 1f))
    alpha = progress
    translationY = (1f - progress) * 24.dp.toPx()
}

@Preview(name = "Story editor", widthDp = 360, heightDp = 720, locale = "ru")
@Composable
private fun StoryEditorPreview() {
    MaterialTheme {
        StoryEditorPage(true, true, null, {}, {}, {}, {}, {}, {}, {}, {}, null) {
            Box(Modifier.fillMaxSize().background(Color(0xff3f5366)))
        }
    }
}
