package pw.komet.app.frontend.auth

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import pw.komet.app.R
import pw.komet.app.frontend.widgets.LocalShowNotification
import pw.komet.app.ui.theme.UnboundedFontFamily

@Composable
fun Password2FAScreen(
    hint: String?,
    recoveryEmail: String?,
    onBack: () -> Unit,
    onSubmitPassword: suspend (String) -> String?,
    onForgot: suspend () -> String?,
) {
    var password by rememberSaveable { mutableStateOf("") }
    val step = rememberAuthStep()
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(350)
        focusRequester.requestFocus()
    }
    val submit = { if (password.isNotEmpty()) step.run { onSubmitPassword(password) } }
    AuthStepScaffold(
        title = stringResource(R.string.password_entry_2fa_subtitle),
        prompt = stringResource(R.string.password_entry_prompt),
        note = hint?.let { stringResource(R.string.password_entry_hint_prefix, it) },
        canSubmit = password.isNotEmpty(),
        onBack = onBack,
        onSubmit = submit,
    ) {
        SecretField(
            value = password,
            onChange = { password = it },
            hint = stringResource(R.string.password_entry_generic_password_hint),
            enabled = !step.busy,
            onDone = submit,
            modifier = Modifier.focusRequester(focusRequester),
        )
        if (recoveryEmail != null) {
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = { step.run(onForgot) }, enabled = !step.busy) {
                Text(stringResource(R.string.password_recovery_forgot))
            }
        }
    }
}

@Composable
fun PasswordRecoveryCodeScreen(
    email: String?,
    onBack: () -> Unit,
    onSubmitCode: suspend (String) -> String?,
    onResend: suspend () -> String?,
) {
    var code by rememberSaveable { mutableStateOf("") }
    val step = rememberAuthStep()
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(350)
        focusRequester.requestFocus()
    }
    val submit = { if (code.isNotBlank()) step.run { onSubmitCode(code.trim()) } }
    AuthStepScaffold(
        title = stringResource(R.string.password_recovery_title),
        prompt = email?.let { stringResource(R.string.password_entry_code_sent_to, it) }
            ?: stringResource(R.string.password_recovery_code_prompt),
        note = null,
        canSubmit = code.isNotBlank(),
        onBack = onBack,
        onSubmit = submit,
    ) {
        SecretField(
            value = code,
            onChange = { value -> code = value.filter(Char::isLetterOrDigit).take(12) },
            hint = stringResource(R.string.password_entry_enter_code),
            enabled = !step.busy,
            onDone = submit,
            secret = false,
            keyboardType = KeyboardType.Number,
            modifier = Modifier.focusRequester(focusRequester),
        )
        Spacer(Modifier.height(8.dp))
        TextButton(onClick = { step.run(onResend) }, enabled = !step.busy) {
            Text(stringResource(R.string.password_recovery_resend))
        }
    }
}

@Composable
fun PasswordRecoveryNewScreen(
    onBack: () -> Unit,
    onSubmit: suspend (password: String, hint: String) -> String?,
) {
    var password by rememberSaveable { mutableStateOf("") }
    var repeat by rememberSaveable { mutableStateOf("") }
    var hint by rememberSaveable { mutableStateOf("") }
    val step = rememberAuthStep()
    val showNotification = LocalShowNotification.current
    val mismatch = stringResource(R.string.password_entry_mismatch_error)
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(350)
        focusRequester.requestFocus()
    }
    val ready = password.isNotEmpty() && repeat.isNotEmpty()
    val submit = {
        when {
            !ready -> Unit
            password != repeat -> showNotification(mismatch)
            else -> step.run { onSubmit(password, hint) }
        }
    }
    AuthStepScaffold(
        title = stringResource(R.string.password_entry_new_password),
        prompt = stringResource(R.string.password_recovery_new_prompt),
        note = null,
        canSubmit = ready,
        onBack = onBack,
        onSubmit = submit,
    ) {
        SecretField(
            value = password,
            onChange = { password = it },
            hint = stringResource(R.string.password_entry_new_password_hint),
            enabled = !step.busy,
            imeAction = ImeAction.Next,
            modifier = Modifier.focusRequester(focusRequester),
        )
        Spacer(Modifier.height(12.dp))
        SecretField(
            value = repeat,
            onChange = { repeat = it },
            hint = stringResource(R.string.password_entry_repeat_new_password_hint),
            enabled = !step.busy,
            imeAction = ImeAction.Next,
        )
        Spacer(Modifier.height(12.dp))
        SecretField(
            value = hint,
            onChange = { hint = it },
            hint = stringResource(R.string.password_entry_hint_field_hint),
            enabled = !step.busy,
            secret = false,
            onDone = submit,
        )
    }
}

/** One request at a time from a sign-in screen; its error, if any, goes to the notification pill. */
@Stable
internal class AuthStep(private val scope: CoroutineScope, private val show: (String) -> Unit) {
    var busy by mutableStateOf(false)
        private set

    fun run(action: suspend () -> String?) {
        if (busy) return
        busy = true
        scope.launch {
            val error = try {
                action()
            } finally {
                busy = false
            }
            if (error != null) show(error)
        }
    }
}

@Composable
internal fun rememberAuthStep(): AuthStep {
    val scope = rememberCoroutineScope()
    val show = LocalShowNotification.current
    return remember(scope, show) { AuthStep(scope, show) }
}

@Composable
private fun AuthStepScaffold(
    title: String,
    prompt: String,
    note: String?,
    canSubmit: Boolean,
    onBack: () -> Unit,
    onSubmit: () -> Unit,
    fields: @Composable ColumnScope.() -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    BackHandler(onBack = onBack)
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
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
            ) {
                Spacer(Modifier.height(16.dp))
                Text(
                    text = title,
                    color = cs.onSurface,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.W500,
                    fontFamily = UnboundedFontFamily,
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    text = prompt,
                    color = cs.outline,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.W400,
                    lineHeight = 21.sp,
                )
                if (note != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = note,
                        color = cs.tertiary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.W400,
                    )
                }
                Spacer(Modifier.height(24.dp))
                fields()
            }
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
                    onClick = onSubmit,
                    containerColor = if (canSubmit) cs.primaryContainer else cs.surfaceContainerHighest,
                    contentColor = if (canSubmit) cs.onPrimaryContainer else cs.onSurfaceVariant,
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

@Composable
private fun SecretField(
    value: String,
    onChange: (String) -> Unit,
    hint: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    secret: Boolean = true,
    keyboardType: KeyboardType = if (secret) KeyboardType.Password else KeyboardType.Text,
    imeAction: ImeAction = ImeAction.Done,
    onDone: () -> Unit = {},
) {
    val cs = MaterialTheme.colorScheme
    var visible by rememberSaveable { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
            .background(cs.surfaceContainerHigh, RoundedCornerShape(12.dp)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Spacer(Modifier.width(16.dp))
        BasicTextField(
            value = value,
            onValueChange = onChange,
            modifier = modifier.weight(1f),
            enabled = enabled,
            textStyle = TextStyle(
                color = cs.onSurface,
                fontSize = 16.sp,
                fontWeight = FontWeight.W400,
            ),
            cursorBrush = SolidColor(cs.primary),
            singleLine = true,
            visualTransformation = if (!secret || visible) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = imeAction),
            keyboardActions = KeyboardActions(onDone = { onDone() }),
            decorationBox = { innerTextField ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) {
                        Text(
                            text = hint,
                            color = cs.onSurfaceVariant,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.W400,
                        )
                    }
                    innerTextField()
                }
            },
        )
        if (secret) {
            IconButton(onClick = { visible = !visible }) {
                Icon(
                    if (visible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                    contentDescription = null,
                    tint = cs.onSurfaceVariant,
                )
            }
        } else {
            Spacer(Modifier.width(16.dp))
        }
    }
}
