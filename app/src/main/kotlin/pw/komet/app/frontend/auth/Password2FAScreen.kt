package pw.komet.app.frontend.auth

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import pw.komet.app.R
import pw.komet.app.frontend.widgets.LocalShowNotification
import pw.komet.app.ui.theme.UnboundedFontFamily

@Composable
fun Password2FAScreen(
    hint: String?,
    onBack: () -> Unit,
    onSubmitPassword: suspend (String) -> String?,
) {
    val cs = MaterialTheme.colorScheme
    val showNotification = LocalShowNotification.current
    val scope = rememberCoroutineScope()

    var password by rememberSaveable { mutableStateOf("") }
    var isPasswordVisible by rememberSaveable { mutableStateOf(false) }
    var isLoading by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }

    BackHandler(onBack = onBack)

    LaunchedEffect(Unit) {
        delay(350)
        focusRequester.requestFocus()
    }

    fun checkPassword() {
        if (password.isEmpty() || isLoading) return
        isLoading = true
        scope.launch {
            val error = onSubmitPassword(password)
            isLoading = false
            if (error != null) showNotification(error)
        }
    }

    val imeInsets = WindowInsets.ime
    val navBarInsets = WindowInsets.navigationBars
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(cs.surface)
            .windowInsetsPadding(WindowInsets.safeDrawing.exclude(WindowInsets.ime)),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .padding(horizontal = 4.dp),
        ) {
            IconButton(onClick = onBack, modifier = Modifier.align(Alignment.CenterStart)) {
                Icon(
                    Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = null,
                    tint = cs.onSurfaceVariant,
                )
            }
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp, vertical = 20.dp),
        ) {
            Spacer(Modifier.height(16.dp))
            Text(
                text = stringResource(R.string.password_entry_2fa_subtitle),
                color = cs.onSurface,
                fontSize = 22.sp,
                fontWeight = FontWeight.W500,
                fontFamily = UnboundedFontFamily,
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = stringResource(R.string.password_entry_prompt),
                color = cs.outline,
                fontSize = 15.sp,
                fontWeight = FontWeight.W400,
                lineHeight = 21.sp,
            )
            if (hint != null) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.password_entry_hint_prefix, hint),
                    color = cs.tertiary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.W400,
                )
            }
            Spacer(Modifier.height(24.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .background(cs.surfaceContainerHigh, RoundedCornerShape(12.dp)),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Spacer(Modifier.width(16.dp))
                BasicTextField(
                    value = password,
                    onValueChange = { password = it },
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(focusRequester),
                    enabled = !isLoading,
                    textStyle = TextStyle(
                        color = cs.onSurface,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.W400,
                    ),
                    cursorBrush = SolidColor(cs.primary),
                    singleLine = true,
                    visualTransformation = if (isPasswordVisible) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(onDone = { checkPassword() }),
                    decorationBox = { innerTextField ->
                        Box(contentAlignment = Alignment.CenterStart) {
                            if (password.isEmpty()) {
                                Text(
                                    text = stringResource(R.string.password_entry_generic_password_hint),
                                    color = cs.onSurfaceVariant,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.W400,
                                )
                            }
                            innerTextField()
                        }
                    },
                )
                IconButton(onClick = { isPasswordVisible = !isPasswordVisible }) {
                    Icon(
                        if (isPasswordVisible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                        contentDescription = null,
                        tint = cs.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        val lift = imeInsets.getBottom(this) - navBarInsets.getBottom(this)
                        translationY = -lift.coerceAtLeast(0).toFloat()
                    },
                horizontalArrangement = Arrangement.End,
            ) {
                FloatingActionButton(
                    onClick = { if (!isLoading) checkPassword() },
                    containerColor = if (password.isNotEmpty()) cs.primaryContainer else cs.surfaceContainerHighest,
                    contentColor = if (password.isNotEmpty()) cs.onPrimaryContainer else cs.onSurfaceVariant,
                    shape = RoundedCornerShape(50),
                    elevation = FloatingActionButtonDefaults.elevation(0.dp, 0.dp, 0.dp, 0.dp),
                ) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowForward, contentDescription = null)
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}
