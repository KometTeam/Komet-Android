package pw.komet.app.frontend.chats.chat.attach.edit

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import pw.komet.app.R
import pw.komet.app.frontend.chats.chat.attach.EditorBar

/** The dark prompt the text tab asks with, the original's `_addText` dialog. */
@Composable
internal fun TextMarkDialog(onDismiss: () -> Unit, onConfirm: (String) -> Unit, multiline: Boolean = false) {
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = EditorBar,
        shape = RoundedCornerShape(24.dp),
        title = { Text(stringResource(R.string.photo_editor_text_dialog_title), color = Color.White) },
        text = {
            val focus = remember { FocusRequester() }
            TextField(
                value = text,
                onValueChange = { text = it },
                placeholder = {
                    Text(
                        stringResource(R.string.photo_editor_text_dialog_hint),
                        color = Color.White.copy(alpha = 0.38f),
                    )
                },
                singleLine = !multiline,
                maxLines = if (multiline) 8 else 1,
                keyboardOptions = KeyboardOptions(imeAction = if (multiline) ImeAction.Default else ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { onConfirm(text) }),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    cursorColor = Color.White,
                    focusedIndicatorColor = MaterialTheme.colorScheme.primary,
                    unfocusedIndicatorColor = Color.White.copy(alpha = 0.38f),
                ),
                modifier = Modifier.focusRequester(focus),
            )
            LaunchedEffect(focus) { focus.requestFocus() }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.spoof_dialog_cancel)) }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(text) }) { Text(stringResource(R.string.photo_editor_ok)) }
        },
    )
}
