package pw.komet.app.frontend.downloads

import androidx.core.content.ContextCompat
import android.content.pm.PackageManager
import android.os.Build
import android.Manifest
import pw.komet.app.frontend.widgets.launchIfPossible
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import pw.komet.app.R
import pw.komet.app.data.downloads.DownloadHistory
import pw.komet.app.data.downloads.DownloadKind
import pw.komet.app.data.downloads.DownloadRecord
import pw.komet.app.data.downloads.FileDownloadRequest
import pw.komet.app.data.downloads.FileDownloads
import pw.komet.app.data.downloads.OpenResult
import pw.komet.app.data.media.MediaExport
import pw.komet.app.frontend.LocalAccountSession
import pw.komet.app.frontend.widgets.ConfirmCard
import pw.komet.app.frontend.widgets.KometTopBar
import pw.komet.app.frontend.widgets.LocalShowNotification
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols
import pw.komet.app.ui.format.formatBytes

/**
 * What a tap on a file does everywhere — a bubble, the profile's files: download it into the
 * app if it is not here yet, then open it ([FileDownloads.open]); a failure is said in the
 * original's words.
 */
@Composable
fun rememberFileOpener(): (FileDownloadRequest) -> Unit {
    val context = LocalContext.current
    val showNotification = LocalShowNotification.current
    val downloadFailed = stringResource(R.string.file_bubble_download_failed)
    val openFailed = stringResource(R.string.downloads_open_failed)
    return remember(context, showNotification) {
        { request ->
            FileDownloads.open(context, request) { result ->
                when (result) {
                    OpenResult.DownloadFailed -> showNotification(downloadFailed)
                    OpenResult.Failed -> showNotification(openFailed)
                    OpenResult.Opened, OpenResult.Shared -> Unit
                }
            }
        }
    }
}

/**
 * The original's `DownloadsScreen`, reached from the chat list's download button: the files
 * this account downloaded, newest first, each opened by a tap, with a ⋮ to go to its message,
 * save it to the gallery (pictures and videos) or save it as a document; "Settings" offers to
 * clear the list (the files stay). Records whose file was cleared away in Storage drop out as
 * the screen opens. Deviation: no thumbnails — the files are kept encrypted, so every row wears
 * the coloured tile the original falls back to.
 */
@Composable
fun DownloadsScreen(onBack: () -> Unit, onGoToMessage: (DownloadRecord) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val account = LocalAccountSession.current
    val showNotification = LocalShowNotification.current
    val scope = rememberCoroutineScope()
    val records = DownloadHistory.records.filter { it.accountId == account.accountId }
    var settings by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    var savingAs by remember { mutableStateOf<DownloadRecord?>(null) }
    val openFailed = stringResource(R.string.downloads_open_failed)
    val savedToGallery = stringResource(R.string.photo_viewer_saved_to_gallery)
    val fileSaved = stringResource(R.string.photo_viewer_file_saved)
    val saveFailed = stringResource(R.string.photo_viewer_save_file_failed)
    val cleared = stringResource(R.string.downloads_history_cleared)

    LaunchedEffect(Unit) { DownloadHistory.refresh(context) }

    /**
     * Below Android 10 the gallery is a public folder written as a file, which needs the storage
     * permission — this screen never asked for it, so every save there failed. The viewer asks.
     */
    var storageAnswer by remember { mutableStateOf<Boolean?>(null) }
    val storagePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        storageAnswer = granted
    }
    val saveAs = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        val record = savingAs ?: return@rememberLauncherForActivityResult
        savingAs = null
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val copy = FileDownloads.plainCopy(context, record.fileId, record.name)
            showNotification(if (copy != null && MediaExport.copyTo(context, copy, uri)) fileSaved else saveFailed)
        }
    }

    fun open(record: DownloadRecord) {
        scope.launch {
            if (!FileDownloads.isDownloaded(context, record.fileId)) {
                DownloadHistory.remove(record.fileId)
                showNotification(openFailed)
                return@launch
            }
            if (FileDownloads.openStored(context, record.fileId, record.name) == OpenResult.Failed) showNotification(openFailed)
        }
    }

    var waitingForStorage by remember { mutableStateOf<DownloadRecord?>(null) }

    fun saveToGallery(record: DownloadRecord) {
        val needsStorage = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        if (needsStorage) {
            waitingForStorage = record
            storagePermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            return
        }
        scope.launch {
            val copy = FileDownloads.plainCopy(context, record.fileId, record.name)
            val saved = copy != null && MediaExport.saveToGallery(context, copy, record.name, video = record.kind == DownloadKind.VIDEO)
            showNotification(if (saved) savedToGallery else saveFailed)
        }
    }

    LaunchedEffect(storageAnswer) {
        val granted = storageAnswer ?: return@LaunchedEffect
        storageAnswer = null
        val record = waitingForStorage ?: return@LaunchedEffect
        waitingForStorage = null
        if (granted) saveToGallery(record) else showNotification(saveFailed)
    }

    Column(Modifier.fillMaxSize().background(cs.surface).statusBarsPadding()) {
        KometTopBar(title = stringResource(R.string.downloads_title), onBack = onBack) {
            TextButton(onClick = { settings = true }) { Text(stringResource(R.string.downloads_settings)) }
        }
        if (records.isEmpty()) {
            DownloadsEmpty(Modifier.weight(1f))
        } else {
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 32.dp)) {
                itemsIndexed(records, key = { _, record -> record.fileId }) { index, record ->
                    if (index > 0) HorizontalDivider(Modifier.padding(start = 92.dp), color = cs.outlineVariant.copy(alpha = 0.4f))
                    DownloadRow(
                        record = record,
                        onTap = { open(record) },
                        onGoToMessage = if (record.messageId.isNotEmpty()) { { onGoToMessage(record) } } else null,
                        onSaveToGallery = if (record.kind in GalleryKinds) { { saveToGallery(record) } } else null,
                        onSaveAs = {
                            savingAs = record
                            if (!saveAs.launchIfPossible(record.name)) showNotification(context.getString(R.string.no_app_for_action))
                        },
                    )
                }
            }
        }
    }

    if (settings) {
        DownloadsSettingsSheet(
            onClear = {
                settings = false
                confirmClear = true
            },
            onDismiss = { settings = false },
        )
    }
    if (confirmClear) {
        ConfirmCard(
            title = stringResource(R.string.downloads_clear_title),
            message = stringResource(R.string.downloads_clear_body),
            confirmLabel = stringResource(R.string.downloads_clear_confirm),
            cancelLabel = stringResource(android.R.string.cancel),
            destructive = true,
            onConfirm = {
                confirmClear = false
                DownloadHistory.clear(account.accountId)
                showNotification(cleared)
            },
            onDismiss = { confirmClear = false },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DownloadsSettingsSheet(onClear: () -> Unit, onDismiss: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = cs.surfaceContainerHigh) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onClear)
                .padding(horizontal = 24.dp, vertical = 16.dp)
                .navigationBarsPadding(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SymbolIcon(Symbols.delete_sweep, color = cs.error, size = 24.dp)
            Spacer(Modifier.width(16.dp))
            Text(stringResource(R.string.downloads_clear_history), color = cs.onSurface, fontSize = 16.sp)
        }
    }
}

@Composable
private fun DownloadsEmpty(modifier: Modifier) {
    val cs = MaterialTheme.colorScheme
    Column(
        modifier.fillMaxWidth().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        SymbolIcon(Symbols.download, color = cs.onSurfaceVariant.copy(alpha = 0.35f), size = 52.dp)
        Spacer(Modifier.height(12.dp))
        Text(stringResource(R.string.downloads_empty), color = cs.onSurfaceVariant, fontSize = 15.sp, textAlign = TextAlign.Center)
    }
}

@Composable
private fun DownloadRow(
    record: DownloadRecord,
    onTap: () -> Unit,
    onGoToMessage: (() -> Unit)?,
    onSaveToGallery: (() -> Unit)?,
    onSaveAs: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    var menu by remember { mutableStateOf(false) }
    val source = record.sourceName.trim().ifEmpty { stringResource(R.string.downloads_unknown_source) }
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onTap)
            .padding(start = 18.dp, top = 10.dp, end = 16.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        KindTile(record)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = record.name.trim().ifEmpty { stringResource(kindLabel(record.kind)) },
                color = cs.onSurface,
                fontSize = 17.sp,
                lineHeight = 19.5.sp,
                fontWeight = FontWeight.W700,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(5.dp))
            Text(
                text = "${formatBytes(record.size)} · $source",
                color = cs.onSurfaceVariant,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Box {
            IconButton(onClick = { menu = true }) {
                SymbolIcon(Symbols.more_vert, color = cs.onSurfaceVariant)
            }
            DropdownMenu(
                expanded = menu,
                onDismissRequest = { menu = false },
                containerColor = cs.surfaceContainerHigh,
                shape = RoundedCornerShape(16.dp),
            ) {
                fun pick(action: () -> Unit) {
                    menu = false
                    action()
                }
                onGoToMessage?.let { MenuRow(Symbols.visibility, stringResource(R.string.shared_go_to_message)) { pick(it) } }
                onSaveToGallery?.let { MenuRow(Symbols.photo_library, stringResource(R.string.photo_viewer_save_to_gallery)) { pick(it) } }
                MenuRow(Symbols.download, stringResource(R.string.photo_viewer_save_as)) { pick(onSaveAs) }
            }
        }
    }
}

@Composable
private fun MenuRow(icon: Int, title: String, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    DropdownMenuItem(
        text = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SymbolIcon(icon, color = cs.onSurface, size = 20.dp)
                Spacer(Modifier.width(12.dp))
                Text(title, color = cs.onSurface, fontSize = 14.sp, fontWeight = FontWeight.W500)
            }
        },
        onClick = onClick,
    )
}

/** The original's fallback preview: a 58 dp tile in the kind's colour, its icon, and a file's extension. */
@Composable
private fun KindTile(record: DownloadRecord) {
    val (color, icon) = when (record.kind) {
        DownloadKind.PHOTO -> Color(0xFF3CA95E) to Symbols.image
        DownloadKind.VIDEO -> Color(0xFF4A8FE7) to Symbols.movie
        DownloadKind.GIF -> Color(0xFFE684AE) to Symbols.gif_box
        DownloadKind.AUDIO -> Color(0xFF8C68D8) to Symbols.audio_file
        DownloadKind.FILE -> Color(0xFFF2B735) to Symbols.description
    }
    val extension = record.name.substringAfterLast('.', "").uppercase().take(5)
    Box(Modifier.size(58.dp).clip(RoundedCornerShape(8.dp)).background(color), contentAlignment = Alignment.Center) {
        SymbolIcon(icon, color = Color.White, size = 30.dp)
        if (extension.isNotEmpty() && record.kind == DownloadKind.FILE) {
            Text(
                text = extension,
                color = Color.White,
                fontSize = 9.sp,
                fontWeight = FontWeight.W800,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp),
            )
        }
    }
}

private fun kindLabel(kind: DownloadKind): Int = when (kind) {
    DownloadKind.PHOTO -> R.string.downloads_photo
    DownloadKind.VIDEO -> R.string.downloads_video
    DownloadKind.GIF -> R.string.downloads_gif
    DownloadKind.AUDIO -> R.string.downloads_audio
    DownloadKind.FILE -> R.string.downloads_file
}

private val GalleryKinds = setOf(DownloadKind.PHOTO, DownloadKind.VIDEO, DownloadKind.GIF)
