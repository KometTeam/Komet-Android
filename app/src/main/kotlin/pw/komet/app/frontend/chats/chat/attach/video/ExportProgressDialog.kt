package pw.komet.app.frontend.chats.chat.attach.video

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import pw.komet.app.R

/**
 * What the sheet shows while edited videos are written, the original's `_ExportProgress`: an
 * indefinite ring until the encoder reports, then its share, and a way out.
 */
@Composable
internal fun ExportProgressDialog(progress: () -> Float, onCancel: () -> Unit) {
    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
        ),
    ) {
        val cs = MaterialTheme.colorScheme
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.54f)), contentAlignment = Alignment.Center) {
            Column(
                modifier = Modifier
                    .background(cs.surfaceContainerHigh, RoundedCornerShape(20.dp))
                    .padding(start = 24.dp, top = 22.dp, end = 24.dp, bottom = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val value = progress()
                if (value > 0f) {
                    CircularProgressIndicator(progress = { value }, modifier = Modifier.size(46.dp), strokeWidth = 3.dp)
                } else {
                    CircularProgressIndicator(modifier = Modifier.size(46.dp), strokeWidth = 3.dp)
                }
                Spacer(Modifier.height(16.dp))
                Text(
                    text = stringResource(R.string.video_editor_processing),
                    color = cs.onSurface,
                    fontSize = 15.sp,
                    lineHeight = 20.sp,
                )
                Spacer(Modifier.height(6.dp))
                TextButton(onClick = onCancel) { Text(stringResource(R.string.photo_editor_cancel)) }
            }
        }
    }
}
