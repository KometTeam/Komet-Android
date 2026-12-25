package pw.komet.app.frontend.settings

import pw.komet.app.frontend.widgets.launchIfPossible
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.cancellation.CancellationException
import pw.komet.app.data.media.AvatarImage
import pw.komet.app.R
import pw.komet.app.backend.asApiError
import pw.komet.app.backend.text
import pw.komet.app.frontend.LocalAccountSession
import pw.komet.app.frontend.contacts.ContactAvatar
import pw.komet.app.frontend.widgets.KometTopBar
import pw.komet.app.frontend.widgets.LocalShowNotification
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols

/** Port of `edit_profile_screen.dart`. */
@Composable
fun EditProfileScreen(onBack: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val account = LocalAccountSession.current
    val showNotification = LocalShowNotification.current
    val scope = rememberCoroutineScope()
    val profile by account.profile.profile.collectAsStateWithLifecycle()

    var firstName by rememberSaveable { mutableStateOf("") }
    var lastName by rememberSaveable { mutableStateOf("") }
    var bio by rememberSaveable { mutableStateOf("") }
    var filled by rememberSaveable { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var uploading by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (profile?.isEditable != true) account.profile.load()
    }
    LaunchedEffect(profile, filled) {
        val current = profile
        if (filled || current == null || !current.isEditable) return@LaunchedEffect
        firstName = current.firstName.orEmpty()
        lastName = current.lastName.orEmpty()
        bio = current.description.orEmpty()
        filled = true
    }

    val nameEmpty = stringResource(R.string.edit_profile_name_empty)
    val saved = stringResource(R.string.edit_profile_saved)
    val photoDeleted = stringResource(R.string.edit_profile_photo_deleted)
    val failed: (Throwable) -> Unit = { error ->
        showNotification(context.getString(R.string.devices_generic_error, error.asApiError().text(context)))
    }

    fun save() {
        if (saving) return
        val first = firstName.trim()
        if (first.isEmpty()) {
            showNotification(nameEmpty)
            return
        }
        val last = lastName.trim()
        /**
         * A last name emptied is sent empty: left out, as when there never was one, the server
         * kept the old one while the field showed none.
         */
        saving = true
        scope.launch {
            val hadLast = !profile?.lastName.isNullOrBlank()
            runCatching { account.profile.update(first, last.ifEmpty { if (hadLast) "" else null }, bio.trim()) }
                .onSuccess { updated ->
                    firstName = updated.firstName.orEmpty()
                    lastName = updated.lastName.orEmpty()
                    bio = updated.description.orEmpty()
                    showNotification(saved)
                }
                .onFailure(failed)
            saving = false
        }
    }

    val avatarUpdated = stringResource(R.string.edit_profile_avatar_updated)
    val uploadFailed = stringResource(R.string.edit_profile_avatar_upload_failed)
    val tooLarge = stringResource(R.string.group_settings_photo_too_large)
    val processFailed = stringResource(R.string.contact_local_photo_failed)
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null || saving) return@rememberLauncherForActivityResult
        saving = true
        uploading = true
        scope.launch {
            when (val prepared = withContext(Dispatchers.IO) { AvatarImage.prepare(context, uri) }) {
                is AvatarImage.Result.Ready -> try {
                    account.profile.setPhoto(prepared.file)
                    showNotification(avatarUpdated)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    showNotification(uploadFailed)
                } finally {
                    prepared.file.delete()
                }
                AvatarImage.Result.TooLarge -> showNotification(tooLarge)
                AvatarImage.Result.Failed -> showNotification(processFailed)
            }
            uploading = false
            saving = false
        }
    }

    fun removePhoto() {
        val photoId = profile?.photoId ?: return
        if (saving) return
        saving = true
        scope.launch {
            runCatching { account.profile.removePhoto(photoId) }
                .onSuccess { showNotification(photoDeleted) }
                .onFailure(failed)
            saving = false
        }
    }

    Column(Modifier.fillMaxSize().background(cs.surface).statusBarsPadding()) {
        KometTopBar(
            title = stringResource(R.string.edit_profile_title),
            onBack = onBack,
            actions = {
                TextButton(onClick = ::save, enabled = filled && !saving) {
                    if (saving) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = cs.primary,
                        )
                    } else {
                        Text(
                            text = stringResource(R.string.edit_profile_save),
                            color = cs.primary,
                            fontWeight = FontWeight.W600,
                        )
                    }
                }
            },
        )
        if (!filled) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(modifier = Modifier.size(36.dp), color = cs.primary)
            }
            return@Column
        }
        Column(
            Modifier
                .fillMaxSize()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
        ) {
            Box(Modifier.align(Alignment.CenterHorizontally)) {
                ContactAvatar(
                    name = firstName,
                    size = 88.dp,
                    avatarUrl = profile?.avatarUrl,
                    modifier = Modifier.border(2.5.dp, cs.primary.copy(alpha = 0.5f), CircleShape),
                )
                if (uploading) {
                    Box(
                        modifier = Modifier.size(88.dp).background(cs.scrim.copy(alpha = 0.4f), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(32.dp), strokeWidth = 3.dp, color = Color.White)
                    }
                }
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .size(40.dp)
                        .background(cs.primary, CircleShape)
                        .clickable(enabled = !saving) {
                            if (!pick.launchIfPossible(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))) showNotification(context.getString(R.string.no_app_for_action))
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    SymbolIcon(codepoint = Symbols.photo_camera, color = cs.onPrimary, size = 20.dp)
                }
            }
            if (profile?.photoId != null) {
                Spacer(Modifier.height(8.dp))
                TextButton(
                    onClick = ::removePhoto,
                    enabled = !saving,
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                ) {
                    Text(stringResource(R.string.edit_profile_remove_photo), color = cs.error)
                }
            }
            Spacer(Modifier.height(24.dp))
            ProfileField(stringResource(R.string.edit_profile_first_name), firstName, { firstName = it }, !saving)
            Spacer(Modifier.height(12.dp))
            ProfileField(stringResource(R.string.edit_profile_last_name), lastName, { lastName = it }, !saving)
            Spacer(Modifier.height(12.dp))
            ProfileField(
                label = stringResource(R.string.edit_profile_bio),
                value = bio,
                onValueChange = { bio = it },
                enabled = !saving,
                minLines = 2,
                maxLines = 5,
            )
            Spacer(Modifier.height(120.dp))
        }
    }
}

@Composable
private fun ProfileField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    enabled: Boolean,
    minLines: Int = 1,
    maxLines: Int = 1,
) {
    val cs = MaterialTheme.colorScheme
    Column {
        Text(
            text = label,
            color = cs.onSurfaceVariant,
            fontSize = 13.sp,
            lineHeight = 15.sp,
            modifier = Modifier.padding(start = 4.dp, bottom = 6.dp),
        )
        TextField(
            value = value,
            onValueChange = onValueChange,
            enabled = enabled,
            minLines = minLines,
            maxLines = maxLines,
            singleLine = maxLines == 1,
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Sentences,
                keyboardType = KeyboardType.Text,
            ),
            textStyle = TextStyle(fontSize = 16.sp, lineHeight = 20.sp, color = cs.onSurface),
            shape = RoundedCornerShape(12.dp),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = cs.surfaceContainerHigh,
                unfocusedContainerColor = cs.surfaceContainerHigh,
                disabledContainerColor = cs.surfaceContainerHigh,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
                disabledIndicatorColor = Color.Transparent,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
