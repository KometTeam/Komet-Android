package pw.komet.app.frontend.stories

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import pw.komet.app.R

@Composable
internal fun StoryStickerForm(
    initial: StorySticker?,
    onSave: (StorySticker) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    var url by rememberSaveable(initial) { mutableStateOf(initial?.url ?: "") }
    var title by rememberSaveable(initial) { mutableStateOf(initial?.title ?: "") }
    val address = url.trim()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.story_link_sticker)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(url, { url = it }, singleLine = true, label = { Text("https://") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                OutlinedTextField(title, { title = it.take(24).dropLastWhile(Char::isHighSurrogate) },
                    singleLine = true, label = { Text(stringResource(R.string.story_link_label)) })
                if (initial != null) TextButton(onClick = onDelete) { Text(stringResource(R.string.msg_actions_delete)) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(initial?.copy(url = address, title = title.trim()) ?: StorySticker(address, title.trim()))
            }, enabled = isStoryStickerUrl(address)) { Text(stringResource(R.string.login_done)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } },
    )
}

@Composable
internal fun StoryStickerOverlay(
    stickers: List<StorySticker>, painter: StoryStickerPainter, editable: Boolean,
    onChange: (Int, StorySticker) -> Unit, onEdit: (Int) -> Unit,
) {
    val current by rememberUpdatedState(stickers)
    val change by rememberUpdatedState(onChange)
    val edit by rememberUpdatedState(onEdit)
    val gestures = if (!editable) Modifier else Modifier
        .semantics { customActions = stickers.mapIndexed { index, sticker -> CustomAccessibilityAction(sticker.title.ifBlank { sticker.url }) { edit(index); true } } }
        .pointerInput(painter) {
            awaitEachGesture {
                val down = awaitFirstDown()
                val index = current.indexOfLast { painter.layer(it).contains(down.position.x, down.position.y, size.width, size.height) }
                if (index < 0) return@awaitEachGesture
                down.consume()
                var sticker = current[index]
                var transformed = false
                do {
                    val event = awaitPointerEvent()
                    if (event.changes.any { it.isConsumed }) return@awaitEachGesture
                    val pan = event.calculatePan()
                    val zoom = event.calculateZoom()
                    val turn = event.calculateRotation()
                    transformed = transformed || event.changes.size > 1 ||
                        (event.changes.first().position - down.position).getDistance() > viewConfiguration.touchSlop
                    if (transformed && event.changes.any { it.pressed } && (pan.x != 0f || pan.y != 0f || zoom != 1f || turn != 0f)) {
                        sticker = sticker.copy(
                            x = (sticker.x + pan.x / size.width).coerceIn(0f, 1f),
                            y = (sticker.y + pan.y / size.height).coerceIn(0f, 1f),
                            scale = (sticker.scale * zoom).coerceIn(0.25f, 2f),
                            rotation = ((sticker.rotation + turn) % 360f + 360f) % 360f,
                        )
                        change(index, sticker)
                    }
                    event.changes.forEach { it.consume() }
                } while (event.changes.any { it.pressed })
                if (!transformed) edit(index)
            }
        }
    Canvas(Modifier.fillMaxSize().then(gestures)) {
        painter.draw(drawContext.canvas.nativeCanvas, size.width, size.height, stickers)
    }
}
