package pw.komet.app.frontend.chats.chat

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import pw.komet.app.data.crypto.E2eePhoto
import pw.komet.app.data.crypto.EncryptedPhotoView
import pw.komet.app.data.crypto.EncryptedPhotos
import pw.komet.app.frontend.LocalAccountSession
import pw.komet.app.frontend.widgets.LocalShowNotification
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import pw.komet.app.R
import pw.komet.app.data.downloads.DownloadKind
import pw.komet.app.data.downloads.FileDownloads
import kotlin.math.roundToInt
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols
import pw.komet.app.frontend.widgets.UploadProgressOverlay
import pw.komet.app.ui.format.formatBytes

/**
 * The FILE attach, as the original's `file_bubble.dart` draws it: a rounded icon tile, the
 * name over "status · size", and a round button, with the time under the row. A tap anywhere
 * on it downloads the file into the app and opens it ([rememberFileOpener]); meanwhile the
 * status counts the percent and the button turns into a ring filling with it, and once the
 * file is here the status says "Open" and the button shows open-in-new. A long press is still
 * the message menu.
 *
 * In an encrypted chat a `.png` is a photo sealed under the chat's key (the original's
 * `DecryptedPhoto` over `FileBubble`): it is fetched and decrypted by itself
 * ([EncryptedPhotos]) and shown above the row, 240 × 160 with 10 dp corners, or as a lock with
 * "Wrong key" / "Tap to open"; a tap opens the decrypted picture ([DecryptedPhotoViewer]).
 *
 * Not ported: the image cover and the inline audio player some files get in the original.
 */
@Composable
internal fun FileContent(
    file: FileAttach,
    message: ChatMessage,
    chatId: Long,
    isMe: Boolean,
    showSenderName: Boolean,
    textColor: Color,
    dimColor: Color,
    otherReadTime: Long,
    uploadProgress: Float?,
    onCancelUpload: ((ChatMessage) -> Unit)?,
    onFailedTap: (ChatMessage) -> Unit,
    onSenderTap: (Long) -> Unit,
    onDownload: (ChatMessage, FileAttach) -> Unit,
    onLongPress: (Offset) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val accent = if (isMe) cs.onPrimaryContainer else cs.primary
    val tint = cs.onPrimaryContainer.copy(alpha = 0.12f)
    val revision = FileDownloads.revision
    val downloaded = remember(file.fileId, revision) { FileDownloads.isDownloaded(context, file.fileId) }
    val progress = FileDownloads.progress[file.fileId]
    val sending = uploadProgress != null || message.sending
    val available = file.fileId != 0L && !sending && !message.failed
    val status = when {
        progress != null -> stringResource(R.string.file_status_downloading, (progress * 100).roundToInt())
        downloaded -> stringResource(R.string.file_status_open)
        available -> stringResource(R.string.file_status_download)
        sending -> stringResource(R.string.file_status_sending)
        else -> stringResource(R.string.file_status_unavailable)
    }

    val account = LocalAccountSession.current
    val showNotification = LocalShowNotification.current
    val wrongKey = stringResource(R.string.file_bubble_wrong_key)
    val encryptedChats by account.crypto.passwordChats.collectAsState()
    val ticket = message.photoTicket?.takeIf { E2eePhoto.holds(file.name) }
    val sealedPhoto = available && (ticket != null || chatId in encryptedChats && EncryptedPhotos.holdsImage(file.name))
    val photoRequest = remember(account.accountId, chatId, message.id, message.time, file) {
        file.downloadRequest(account.accountId, chatId, message, sourceName = "")
    }
    val cryptoRevision by account.crypto.revision.collectAsState()
    if (sealedPhoto) {
        LaunchedEffect(photoRequest, cryptoRevision) {
            account.encryptedPhotos.request(context, chatId, photoRequest, ticket = ticket)
        }
    }
    val photo = if (sealedPhoto) account.encryptedPhotos.view(chatId, file.fileId) else null
    var viewing by remember { mutableStateOf<Bitmap?>(null) }
    viewing?.let { DecryptedPhotoViewer(it) { viewing = null } }

    Column(
        modifier = Modifier
            .width(IntrinsicSize.Max)
            .tapWithBounds(onLongPress) {
                when {
                    message.failed -> onFailedTap(message)
                    !sealedPhoto || photo == EncryptedPhotoView.Plain -> if (available && progress == null) onDownload(message, file)
                    photo is EncryptedPhotoView.Decrypted -> viewing = photo.bitmap
                    photo == EncryptedPhotoView.WrongKey -> showNotification(wrongKey)
                    photo == EncryptedPhotoView.Locked -> account.encryptedPhotos.request(context, chatId, photoRequest, force = true, ticket = ticket)
                    else -> Unit
                }
            }
            .padding(start = 14.dp, top = 10.dp, end = 14.dp, bottom = 4.dp),
    ) {
        if (showSenderName) {
            SenderName(
                message.senderId,
                Modifier.padding(bottom = 4.dp).clickable { onSenderTap(message.senderId) },
            )
        }
        if (sealedPhoto && photo != EncryptedPhotoView.Plain) {
            SealedPhotoPreview(photo, if (isMe) tint else cs.surfaceContainerHighest, dimColor)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (message.sending && onCancelUpload != null) {
                val fraction = uploadProgress ?: 0f
                UploadProgressOverlay(
                    fraction,
                    Modifier.size(48.dp).clip(CircleShape).clickable(
                        enabled = fraction < 1f,
                        onClickLabel = stringResource(R.string.chat_info_action_cancel),
                    ) { onCancelUpload(message) },
                    cancellable = true,
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (isMe) tint else cs.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    if (uploadProgress == null) {
                        SymbolIcon(if (DownloadKind.of(file.name) == DownloadKind.AUDIO) Symbols.audio_file else Symbols.description, color = accent, size = 20.dp)
                    } else {
                        FileUploadRing(uploadProgress, accent)
                    }
                }
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f, fill = false)) {
                Text(
                    text = file.name,
                    color = textColor,
                    fontSize = 14.sp,
                    lineHeight = 16.8.sp,
                    fontWeight = FontWeight.W500,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "$status · ${formatBytes(file.size)}",
                    color = dimColor,
                    fontSize = 12.sp,
                    lineHeight = 14.4.sp,
                )
            }
            if (available) {
                Spacer(Modifier.width(12.dp))
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(if (isMe) tint else cs.surfaceContainerHighest),
                    contentAlignment = Alignment.Center,
                ) {
                    if (progress != null) {
                        DownloadRing(progress, accent)
                    } else {
                        SymbolIcon(if (downloaded) Symbols.open_in_new else Symbols.download, color = accent, size = 18.dp)
                    }
                }
            }
        }
        if (message.text.isNotEmpty() && file.commentPostId != null) {
            Text(message.text, Modifier.padding(top = 6.dp), color = textColor, style = MaterialTheme.typography.bodyLarge)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TimeAndStatus(message, isMe, dimColor, otherReadTime)
        }
    }
}

/** The button's ring while the file comes: spinning until the first percent, then filling. */
@Composable
private fun DownloadRing(fraction: Float, color: Color) {
    val modifier = Modifier.padding(8.dp).size(18.dp)
    if (fraction <= 0f) {
        CircularProgressIndicator(modifier = modifier, color = color, strokeWidth = 2.dp)
    } else {
        val shown by animateFloatAsState(fraction.coerceIn(0f, 1f), tween(200), label = "download")
        CircularProgressIndicator(progress = { shown }, modifier = modifier, color = color, trackColor = color.copy(alpha = 0.25f), strokeWidth = 2.dp)
    }
}

/**
 * The ring the icon tile turns into while the file goes up. It spins before the uploader
 * has sized the file and after the last byte, while the send itself is still unanswered.
 */
@Composable
private fun FileUploadRing(fraction: Float, color: Color) {
    val indeterminate = fraction <= 0f || fraction >= 1f
    val shown by animateFloatAsState(fraction.coerceIn(0f, 1f), tween(220), label = "file")
    val modifier = Modifier.padding(4.dp).size(30.dp)
    if (indeterminate) {
        CircularProgressIndicator(modifier = modifier, color = color, strokeWidth = 2.4.dp)
    } else {
        CircularProgressIndicator(
            progress = { shown },
            modifier = modifier,
            color = color,
            trackColor = color.copy(alpha = 0.25f),
            strokeWidth = 2.4.dp,
        )
    }
}

/** The original's `_encryptedPreview`: the decrypted picture, or a placeholder of the same size. */
@Composable
private fun SealedPhotoPreview(view: EncryptedPhotoView?, background: Color, dim: Color) {
    Box(
        Modifier
            .padding(bottom = 8.dp)
            .size(240.dp, 160.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(background),
        contentAlignment = Alignment.Center,
    ) {
        when (view) {
            is EncryptedPhotoView.Decrypted -> Image(
                bitmap = remember(view.bitmap) { view.bitmap.asImageBitmap() },
                contentDescription = null,
                modifier = Modifier.matchParentSize(),
                contentScale = ContentScale.Crop,
            )
            null -> CircularProgressIndicator(Modifier.size(22.dp), color = dim, strokeWidth = 2.dp)
            else -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                SymbolIcon(Symbols.lock, color = dim, size = 26.dp)
                Spacer(Modifier.height(6.dp))
                Text(
                    stringResource(if (view == EncryptedPhotoView.WrongKey) R.string.file_bubble_wrong_key else R.string.file_bubble_tap_to_open),
                    color = dim,
                    fontSize = 12.sp,
                )
            }
        }
    }
}
