package pw.komet.app.frontend.stories

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.isActive
import pw.komet.app.R
import pw.komet.app.data.stories.Story
import pw.komet.app.data.stories.saveStoryToGallery
import pw.komet.app.frontend.LocalAccountSession
import pw.komet.app.frontend.widgets.LocalShowNotification
import pw.komet.app.frontend.widgets.launchIfPossible
import pw.komet.app.ui.theme.UnboundedFontFamily

@Composable
internal fun StorySaveDialog(story: Story, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val repository = LocalAccountSession.current.stories
    val notify = LocalShowNotification.current
    val saved = stringResource(R.string.story_saved)
    val failed = stringResource(R.string.story_save_failed)
    val permission = Manifest.permission.WRITE_EXTERNAL_STORAGE
    var allowed by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ||
                ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED,
        )
    }
    if (!allowed) {
        fun denied() {
            onDismiss()
            notify(failed)
        }
        val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) allowed = true else denied()
        }
        LaunchedEffect(launcher) {
            if (!launcher.launchIfPossible(permission)) denied()
        }
        return
    }
    LaunchedEffect(repository, story) {
        val success = try {
            repository.saveStoryToGallery(context, story)
        } catch (cancelled: CancellationException) {
            if (isActive) onDismiss()
            throw cancelled
        } catch (_: Exception) {
            false
        }
        onDismiss()
        notify(if (success) saved else failed)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { CircularProgressIndicator() },
        title = { Text(stringResource(R.string.story_saving), fontFamily = UnboundedFontFamily) },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) }
        },
    )
}
