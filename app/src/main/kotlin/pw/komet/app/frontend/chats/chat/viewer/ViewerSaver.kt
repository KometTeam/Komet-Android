package pw.komet.app.frontend.chats.chat.viewer

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import pw.komet.app.R
import pw.komet.app.data.media.MediaExport
import pw.komet.app.data.media.VideoSources
import pw.komet.app.frontend.chats.chat.imageCacheKey
import pw.komet.app.frontend.widgets.LocalShowNotification
import java.io.File

/**
 * The viewer's two ways out for a media, as the original's `_save` and `_saveAs`: the
 * download button puts a photo into the gallery, "Save as…" writes a photo or a video where
 * the user picks. [saving] drives the spinner on the button and keeps a second save from
 * starting while one runs.
 *
 * Deviation: "Save as…" asks for a document (`CreateDocument`) rather than a directory — a
 * directory grant on Android would outlive the one save it was asked for.
 */
@Stable
class ViewerSaver internal constructor(
    private val context: Context,
    private val scope: CoroutineScope,
    private val state: MediaViewerState,
    private val player: ViewerVideoPlayer,
    private val texts: Texts,
    private val notify: (String) -> Unit,
) {
    internal class Texts(val savedToGallery: String, val fileSaved: String, val saveFailed: String, val loadFailed: String)

    var saving by mutableStateOf(false)
        private set

    internal var pendingFile: File? = null
    internal lateinit var photoTarget: ActivityResultLauncher<String>
    internal lateinit var videoTarget: ActivityResultLauncher<String>
    internal lateinit var storagePermission: ActivityResultLauncher<String>
    private var waitingForPermission: ViewerMedia? = null

    fun save(item: ViewerMedia) {
        if (saving || item.isVideo) return
        if (needsStoragePermission()) {
            waitingForPermission = item
            storagePermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            return
        }
        whileSaving {
            val file = photoFile(item) ?: return@whileSaving notify(texts.loadFailed)
            val saved = MediaExport.saveToGallery(context, file, "IMG_${System.currentTimeMillis()}.jpg", video = false)
            file.delete()
            notify(if (saved) texts.savedToGallery else texts.saveFailed)
        }
    }

    fun saveAs(item: ViewerMedia) {
        if (saving) return
        whileSaving {
            val file = if (item.isVideo) videoFile(item) else photoFile(item)
            if (file == null) return@whileSaving notify(texts.loadFailed)
            pendingFile = file
            val stamp = System.currentTimeMillis()
            if (item.isVideo) videoTarget.launch("VID_$stamp.mp4") else photoTarget.launch("IMG_$stamp.jpg")
        }
    }

    internal fun onTargetPicked(target: Uri?) {
        val file = pendingFile ?: return
        pendingFile = null
        if (target == null) {
            file.delete()
            return
        }
        whileSaving {
            val copied = MediaExport.copyTo(context, file, target)
            file.delete()
            notify(if (copied) texts.fileSaved else texts.saveFailed)
        }
    }

    internal fun onPermission(granted: Boolean) {
        val item = waitingForPermission ?: return
        waitingForPermission = null
        if (granted) save(item) else notify(texts.saveFailed)
    }

    /** A disk that is full or a cache that cannot be read is a failed save, never a crash. */
    private fun whileSaving(block: suspend () -> Unit) {
        saving = true
        scope.launch {
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failed: Exception) {
                notify(texts.saveFailed)
            } finally {
                saving = false
            }
        }
    }

    private suspend fun photoFile(item: ViewerMedia): File? {
        val url = item.media.url ?: return null
        return MediaExport.photoFile(context, url, item.media.imageCacheKey())
    }

    private suspend fun videoFile(item: ViewerMedia): File? {
        val (quality, url) = player.playingSource(item.id)
            ?: state.videoSources(item).entries
                .firstOrNull { it.key != VideoSources.AUTO }
                ?.let { it.key to it.value }
            ?: return null
        return MediaExport.videoFile(context, url, item.videoKey, quality)
    }

    private fun needsStoragePermission(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
            PackageManager.PERMISSION_GRANTED
}

@Composable
internal fun rememberViewerSaver(state: MediaViewerState, player: ViewerVideoPlayer): ViewerSaver {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val notify = LocalShowNotification.current
    val texts = ViewerSaver.Texts(
        savedToGallery = stringResource(R.string.photo_viewer_saved_to_gallery),
        fileSaved = stringResource(R.string.photo_viewer_file_saved),
        saveFailed = stringResource(R.string.photo_viewer_save_file_failed),
        loadFailed = stringResource(R.string.photo_viewer_media_load_failed),
    )
    val saver = remember(state, player) { ViewerSaver(context, scope, state, player, texts, notify) }
    saver.photoTarget = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/jpeg")) {
        saver.onTargetPicked(it)
    }
    saver.videoTarget = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("video/mp4")) {
        saver.onTargetPicked(it)
    }
    saver.storagePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        saver.onPermission(it)
    }
    return saver
}
