package pw.komet.app.frontend.auth

import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.launch
import pw.komet.app.R
import pw.komet.app.backend.protocol.PresetAvatarCategoryPayload
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols
import pw.komet.app.ui.theme.UnboundedFontFamily

/**
 * The name a new account is created with. The preset avatars arrive inside the AUTH answer,
 * so there is nothing to fetch here.
 */
@Composable
internal fun RegistrationScreen(
    avatars: List<PresetAvatarCategoryPayload>,
    onBack: () -> Unit,
    onSubmit: suspend (firstName: String, lastName: String, photoId: Long?) -> String?,
) {
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var firstName by remember { mutableStateOf("") }
    var lastName by remember { mutableStateOf("") }
    var photoId by remember { mutableStateOf<Long?>(null) }
    var avatarUrl by remember { mutableStateOf<String?>(null) }
    var submitting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val canSubmit = !submitting && firstName.isNotBlank()

    Box(Modifier.fillMaxSize().background(cs.surface).windowInsetsPadding(WindowInsets.safeDrawing)) {
        LazyColumn(
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 96.dp),
        ) {
            item {
                Box(
                    Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable(enabled = !submitting, onClick = onBack),
                    contentAlignment = Alignment.Center,
                ) {
                    SymbolIcon(Symbols.arrow_back, color = cs.onSurfaceVariant, size = 24.dp)
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.registration_title),
                    color = cs.onSurface,
                    fontSize = 26.sp,
                    lineHeight = 31.sp,
                    fontWeight = FontWeight.W600,
                    fontFamily = UnboundedFontFamily,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.registration_subtitle),
                    color = cs.onSurfaceVariant,
                    fontSize = 15.sp,
                    lineHeight = 21.sp,
                )
                Spacer(Modifier.height(28.dp))
                AvatarPreview(firstName, avatarUrl)
                Spacer(Modifier.height(28.dp))
                NameField(
                    label = stringResource(R.string.edit_profile_first_name),
                    value = firstName,
                    enabled = !submitting,
                    onChange = { firstName = it },
                )
                Spacer(Modifier.height(14.dp))
                NameField(
                    label = stringResource(R.string.edit_profile_last_name),
                    value = lastName,
                    enabled = !submitting,
                    onChange = { lastName = it },
                )
                error?.let {
                    Spacer(Modifier.height(14.dp))
                    Text(text = it, color = cs.error, fontSize = 14.sp, lineHeight = 18.sp)
                }
                if (avatars.isNotEmpty()) {
                    Spacer(Modifier.height(28.dp))
                    Text(
                        text = stringResource(R.string.registration_choose_avatar),
                        color = cs.onSurface,
                        fontSize = 16.sp,
                        lineHeight = 20.sp,
                        fontWeight = FontWeight.W600,
                    )
                }
            }
            items(avatars) { category ->
                AvatarCategory(
                    category = category,
                    selected = photoId,
                    onPick = { id, url ->
                        photoId = id
                        avatarUrl = url
                    },
                )
            }
        }

        Box(
            Modifier
                .align(Alignment.BottomEnd)
                .padding(20.dp)
                .size(56.dp)
                .clip(CircleShape)
                .background(if (canSubmit) cs.primaryContainer else cs.surfaceContainerHighest)
                .clickable(enabled = canSubmit) {
                    submitting = true
                    error = null
                    scope.launch {
                        val failure = onSubmit(firstName, lastName, photoId)
                        if (failure != null) {
                            error = failure
                            submitting = false
                        }
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            if (submitting) {
                CircularProgressIndicator(
                    color = cs.onSurfaceVariant,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(22.dp),
                )
            } else {
                SymbolIcon(
                    Symbols.arrow_forward,
                    color = if (canSubmit) cs.onPrimaryContainer else cs.onSurfaceVariant,
                    size = 24.dp,
                )
            }
        }
    }
}

@Composable
private fun AvatarPreview(firstName: String, avatarUrl: String?) {
    val cs = MaterialTheme.colorScheme
    Box(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 0.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(96.dp)
                .border(2.5.dp, cs.primary.copy(alpha = 0.5f), CircleShape)
                .padding(2.5.dp)
                .clip(CircleShape)
                .background(cs.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            if (avatarUrl != null) {
                AsyncImage(
                    model = avatarUrl,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Text(
                    text = firstName.trim().take(1).uppercase().ifEmpty { "?" },
                    color = cs.onPrimaryContainer,
                    fontSize = 36.sp,
                    lineHeight = 42.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

@Composable
private fun NameField(
    label: String,
    value: String,
    enabled: Boolean,
    onChange: (String) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Column {
        Text(
            text = label,
            color = cs.onSurfaceVariant,
            fontSize = 13.sp,
            lineHeight = 16.sp,
            modifier = Modifier.padding(start = 4.dp, bottom = 6.dp),
        )
        TextField(
            value = value,
            onValueChange = onChange,
            enabled = enabled,
            singleLine = true,
            textStyle = TextStyle(color = cs.onSurface, fontSize = 15.sp),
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

@Composable
private fun AvatarCategory(
    category: PresetAvatarCategoryPayload,
    selected: Long?,
    onPick: (Long, String) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val name = category.name?.takeIf { it.isNotEmpty() }
    Column(Modifier.padding(top = 16.dp)) {
        name?.let {
            Text(
                text = it,
                color = cs.onSurfaceVariant,
                fontSize = 13.sp,
                lineHeight = 16.sp,
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(category.avatars) { avatar ->
                val id = avatar.resolvedId
                val url = avatar.url
                if (id == null || url.isNullOrEmpty()) return@items
                val picked = id == selected
                AsyncImage(
                    model = url,
                    contentDescription = null,
                    modifier = Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(cs.surfaceContainerHigh)
                        .border(
                            width = if (picked) 2.5.dp else 0.dp,
                            color = if (picked) cs.primary else Color.Transparent,
                            shape = CircleShape,
                        )
                        .clickable { onPick(id, url) },
                )
            }
        }
        Spacer(Modifier.width(0.dp))
    }
}
