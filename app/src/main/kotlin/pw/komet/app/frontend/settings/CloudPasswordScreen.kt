package pw.komet.app.frontend.settings

import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import pw.komet.app.data.profile.EmailCodes
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CompletableDeferred
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch
import pw.komet.app.R
import pw.komet.app.backend.ApiError
import pw.komet.app.backend.asApiError
import pw.komet.app.backend.text
import pw.komet.app.data.profile.TwoFactorDetails
import pw.komet.app.data.profile.TwoFactorRepository
import pw.komet.app.frontend.LocalAccountSession
import pw.komet.app.frontend.widgets.KometTopBar
import pw.komet.app.frontend.widgets.LocalScreenNavigator
import pw.komet.app.frontend.widgets.LocalShowNotification
import pw.komet.app.frontend.widgets.SettingsCard
import pw.komet.app.frontend.widgets.SettingsDivider
import pw.komet.app.frontend.widgets.SettingsNavTile
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols
import pw.komet.app.ui.theme.UnboundedFontFamily
import kotlin.coroutines.cancellation.CancellationException

private const val MinPasswordLength = 6
private const val EmailCodeLength = 6

private fun passwordErrorText(error: Throwable, context: Context): String {
    val apiError = error.asApiError()
    return if (apiError == ApiError.PasswordRejected) {
        apiError.text(context)
    } else {
        context.getString(R.string.devices_generic_error, apiError.text(context))
    }
}

/**
 * Runs [block] with the button spinning and turns any failure into the inline error the
 * original's screens show above their button.
 */
private class StepRunner(private val context: Context) {
    var busy by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)

    suspend fun run(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = passwordErrorText(e, context)
        } finally {
            busy = false
        }
    }
}

/**
 * The code step of a running change: [ask] shows it and waits for [submit]. While the code is
 * checked [checking] spins the button; a refused code comes back through [ask] with its reason.
 */
private class EmailCodeStep(private val context: Context) : EmailCodes {
    var shown by mutableStateOf(false)
    var checking by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    private var reply: CompletableDeferred<String>? = null

    override suspend fun ask(rejected: ApiError?): String = withContext(Dispatchers.Main) {
        val waiting = CompletableDeferred<String>()
        reply = waiting
        shown = true
        checking = false
        error = rejected?.let { if (it is ApiError.Server) it.text(context) else context.getString(R.string.devices_generic_error, it.text(context)) }
        waiting.await()
    }

    fun submit(code: String) {
        val waiting = reply ?: return
        reply = null
        checking = true
        error = null
        waiting.complete(code)
    }

    /** The change ended without success: back to the step before the code. */
    fun reset() {
        reply = null
        shown = false
        checking = false
    }
}

/**
 * Port of `password_entry_screen.dart`: the cloud password. Not set → a card that starts the
 * set-up; set → the current password first (the original's gate), then the e-mail and hint it
 * carries and change password, change e-mail and remove, each asking the current password
 * again. Deviation: a finished step returns to this screen, which shows the new state — the
 * original pops back to the security screen. Not ported: the temporary password recovery the
 * original offers first, which belongs to its web sign-in.
 */
@Composable
fun CloudPasswordScreen(onBack: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val account = LocalAccountSession.current
    val navigator = LocalScreenNavigator.current
    val showNotification = LocalShowNotification.current
    val scope = rememberCoroutineScope()
    val twoFactor = account.twoFactor
    var loading by remember { mutableStateOf(true) }
    var enabled by remember { mutableStateOf(false) }
    var details by remember { mutableStateOf<TwoFactorDetails?>(null) }
    var askingFor by remember { mutableStateOf<(@Composable (String) -> Unit)?>(null) }
    var generation by remember { mutableIntStateOf(0) }
    val gate = remember { StepRunner(context) }
    var gatePassword by remember { mutableStateOf("") }

    LaunchedEffect(generation) {
        try {
            enabled = twoFactor.details().enabled
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            showNotification(context.getString(R.string.contact_profile_load_error, e.asApiError().text(context)))
        }
        loading = false
    }

    fun reload() {
        details = null
        generation++
    }

    /** [current] is the password set now, which shows the e-mail and hint at once; null reloads. */
    fun finished(current: String?) {
        navigator?.pop()
        val password = current ?: return reload()
        scope.launch {
            runCatching { twoFactor.details(password) }
                .onSuccess { if (it.enabled) details = it else reload() }
                .onFailure { if (it is CancellationException) throw it else reload() }
        }
    }

    fun open(screen: @Composable (String) -> Unit) {
        askingFor = screen
    }

    Column(Modifier.fillMaxSize().background(cs.surface).statusBarsPadding()) {
        KometTopBar(title = stringResource(R.string.security_password_title), onBack = onBack)
        if (loading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(36.dp), color = cs.primary, strokeWidth = 3.dp)
            }
            return@Column
        }
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
        ) {
            val shown = details
            when {
                !enabled -> SettingsCard {
                    HeaderTile(
                        icon = Symbols.lock_open,
                        title = stringResource(R.string.password_entry_not_set_title),
                        subtitle = stringResource(R.string.password_entry_2fa_subtitle),
                    )
                    HorizontalDivider(thickness = 1.dp, color = cs.outlineVariant.copy(alpha = 0.3f))
                    SettingsNavTile(
                        icon = Symbols.settings,
                        label = stringResource(R.string.password_entry_setup_action),
                        isLast = true,
                        onTap = {
                            navigator?.push("TwoFactorSetup") {
                                TwoFactorSetupScreen(twoFactor, onBack = { navigator.pop() }) { finished(null) }
                            }
                        },
                    )
                }
                shown == null -> PanelCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconBadge(Symbols.lock)
                        Spacer(Modifier.width(16.dp))
                        Text(
                            stringResource(R.string.password_entry_gate_message),
                            color = cs.onSurface,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.W600,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Spacer(Modifier.height(20.dp))
                    ErrorBox(gate.error)
                    PasswordField(gatePassword, { gatePassword = it }, stringResource(R.string.password_entry_generic_password_hint))
                    Spacer(Modifier.height(16.dp))
                    LoadingButton(stringResource(R.string.password_entry_continue), gate.busy) {
                        if (gatePassword.isEmpty()) return@LoadingButton
                        scope.launch {
                            gate.run {
                                details = twoFactor.details(gatePassword)
                                gatePassword = ""
                            }
                        }
                    }
                }
                else -> {
                    PanelCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconBadge(Symbols.lock)
                            Spacer(Modifier.width(16.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    stringResource(R.string.password_entry_set_title),
                                    color = cs.onSurface,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.W600,
                                )
                                shown.email?.let {
                                    Spacer(Modifier.height(4.dp))
                                    Text(it, color = cs.onSurfaceVariant, fontSize = 13.sp)
                                }
                                shown.hint?.let {
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        stringResource(R.string.password_entry_hint_prefix, it),
                                        color = cs.onSurfaceVariant,
                                        fontSize = 13.sp,
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    SettingsCard {
                        SettingsNavTile(
                            icon = Symbols.password,
                            label = stringResource(R.string.password_entry_change_password_action),
                            onTap = {
                                open { password ->
                                    PasswordChangeScreen(twoFactor, password, onBack = { navigator?.pop() }) { finished(it) }
                                }
                            },
                        )
                        SettingsDivider()
                        SettingsNavTile(
                            icon = Symbols.mail,
                            label = stringResource(R.string.password_entry_change_email_action),
                            onTap = {
                                open { password ->
                                    EmailChangeScreen(twoFactor, password, onBack = { navigator?.pop() }) { finished(it) }
                                }
                            },
                        )
                        SettingsDivider()
                        SettingsNavTile(
                            icon = Symbols.delete,
                            label = stringResource(R.string.password_entry_delete_action),
                            tintColor = cs.error,
                            isLast = true,
                            onTap = {
                                open { password ->
                                    RemoveScreen(twoFactor, password, onBack = { navigator?.pop() }) { finished(null) }
                                }
                            },
                        )
                    }
                }
            }
        }
    }

    askingFor?.let { screen ->
        CurrentPasswordPrompt(
            onDismiss = { askingFor = null },
            onSubmit = { password ->
                askingFor = null
                navigator?.push("CloudPasswordSettings") { screen(password) }
            },
        )
    }
}

@Composable
private fun TwoFactorSetupScreen(twoFactor: TwoFactorRepository, onBack: () -> Unit, onDone: () -> Unit) {
    val context = LocalContext.current
    val showNotification = LocalShowNotification.current
    val scope = rememberCoroutineScope()
    val runner = remember { StepRunner(context) }
    val codeStep = remember { EmailCodeStep(context) }
    var step by remember { mutableIntStateOf(0) }
    var password by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var hint by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    val minPassword = stringResource(R.string.password_entry_min_password_error)
    val mismatch = stringResource(R.string.password_entry_mismatch_error)
    val invalidEmail = stringResource(R.string.password_entry_invalid_email_error)
    val invalidCode = stringResource(R.string.password_entry_invalid_code_error)
    val setTitle = stringResource(R.string.password_entry_set_title)

    fun next() {
        if (codeStep.shown) {
            if (code.length != EmailCodeLength) codeStep.error = invalidCode else codeStep.submit(code)
            return
        }
        scope.launch {
            runner.run {
                when (step) {
                    0 -> if (password.length < MinPasswordLength) runner.error = minPassword else step = 1
                    1 -> if (confirm != password) {
                        runner.error = mismatch
                    } else {
                        twoFactor.validatePassword(password)
                        step = 2
                    }
                    2 -> {
                        if (hint.isNotEmpty()) twoFactor.validateHint(hint)
                        step = 3
                    }
                    else -> if (email.isNotEmpty() && '@' !in email) {
                        runner.error = invalidEmail
                    } else {
                        try {
                            twoFactor.setUp(password, hint.ifEmpty { null }, email.ifEmpty { null }, codeStep)
                        } finally {
                            codeStep.reset()
                        }
                        showNotification(setTitle)
                        onDone()
                    }
                }
            }
        }
    }

    val shownStep = if (codeStep.shown) 4 else step
    FlowScaffold(stringResource(R.string.password_entry_setup_title), onBack) {
        StepIndicator(shownStep)
        Spacer(Modifier.height(24.dp))
        ErrorBox(if (codeStep.shown) codeStep.error else runner.error, withIcon = true)
        when (shownStep) {
            0 -> {
                StepTitle(stringResource(R.string.password_entry_choose_password), stringResource(R.string.password_entry_min_chars_hint))
                PasswordField(password, { password = it }, stringResource(R.string.password_entry_enter_password_hint))
            }
            1 -> {
                StepTitle(stringResource(R.string.password_entry_confirm_title), stringResource(R.string.password_entry_enter_again))
                PasswordField(confirm, { confirm = it }, stringResource(R.string.password_entry_repeat_hint))
            }
            2 -> {
                StepTitle(stringResource(R.string.password_entry_hint_for_password), stringResource(R.string.password_entry_optional))
                PlainField(hint, { hint = it }, stringResource(R.string.password_entry_hint_field_hint))
            }
            3 -> {
                StepTitle(stringResource(R.string.password_entry_link_email), stringResource(R.string.password_entry_email_purpose))
                PlainField(email, { email = it }, stringResource(R.string.password_entry_email_hint_optional), KeyboardType.Email)
            }
            else -> {
                StepTitle(stringResource(R.string.password_entry_enter_code), stringResource(R.string.password_entry_code_sent_to, email))
                CodeField(code) { code = it }
            }
        }
        Spacer(Modifier.height(24.dp))
        LoadingButton(
            stringResource(if (shownStep == 4) R.string.password_entry_setup_action else R.string.password_entry_continue),
            if (codeStep.shown) codeStep.checking else runner.busy,
            onTap = ::next,
        )
    }
}

@Composable
private fun PasswordChangeScreen(twoFactor: TwoFactorRepository, currentPassword: String, onBack: () -> Unit, onDone: (String) -> Unit) {
    val context = LocalContext.current
    val showNotification = LocalShowNotification.current
    val scope = rememberCoroutineScope()
    val runner = remember { StepRunner(context) }
    var newPassword by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var hint by remember { mutableStateOf("") }
    val minPassword = stringResource(R.string.password_entry_min_password_error)
    val mismatch = stringResource(R.string.password_entry_mismatch_error)
    val changed = stringResource(R.string.password_entry_changed_notif)

    FlowScaffold(stringResource(R.string.password_entry_change_password_action), onBack) {
        ErrorBox(runner.error)
        SectionTitle(stringResource(R.string.password_entry_new_password))
        PasswordField(newPassword, { newPassword = it }, stringResource(R.string.password_entry_new_password_hint))
        Spacer(Modifier.height(16.dp))
        PasswordField(confirm, { confirm = it }, stringResource(R.string.password_entry_repeat_new_password_hint))
        Spacer(Modifier.height(24.dp))
        SectionTitle(stringResource(R.string.password_entry_step_hint))
        PlainField(hint, { hint = it }, stringResource(R.string.password_entry_hint_field_hint))
        Spacer(Modifier.height(24.dp))
        LoadingButton(stringResource(R.string.edit_profile_save), runner.busy) {
            when {
                newPassword.length < MinPasswordLength -> runner.error = minPassword
                confirm != newPassword -> runner.error = mismatch
                else -> scope.launch {
                    runner.run {
                        twoFactor.changePassword(currentPassword, newPassword, hint.ifEmpty { null })
                        showNotification(changed)
                        onDone(newPassword)
                    }
                }
            }
        }
    }
}

@Composable
private fun EmailChangeScreen(twoFactor: TwoFactorRepository, currentPassword: String, onBack: () -> Unit, onDone: (String) -> Unit) {
    val context = LocalContext.current
    val showNotification = LocalShowNotification.current
    val scope = rememberCoroutineScope()
    val runner = remember { StepRunner(context) }
    val codeStep = remember { EmailCodeStep(context) }
    var email by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    val invalidEmail = stringResource(R.string.password_entry_invalid_email_error)
    val invalidCode = stringResource(R.string.password_entry_invalid_code_error)
    val changed = stringResource(R.string.password_entry_email_changed_notif)

    fun next() {
        if (codeStep.shown) {
            if (code.length != EmailCodeLength) codeStep.error = invalidCode else codeStep.submit(code)
            return
        }
        if ('@' !in email) {
            runner.error = invalidEmail
            return
        }
        scope.launch {
            runner.run {
                try {
                    twoFactor.setEmail(currentPassword, email, codeStep)
                } finally {
                    codeStep.reset()
                }
                showNotification(changed)
                onDone(currentPassword)
            }
        }
    }

    FlowScaffold(stringResource(R.string.password_entry_change_email_action), onBack) {
        ErrorBox(if (codeStep.shown) codeStep.error else runner.error)
        if (!codeStep.shown) {
            SectionTitle(stringResource(R.string.password_entry_new_email))
            PlainField(email, { email = it }, stringResource(R.string.password_entry_email_hint), KeyboardType.Email)
        } else {
            StepTitle(stringResource(R.string.password_entry_enter_code), stringResource(R.string.password_entry_code_sent_to, email))
            CodeField(code) { code = it }
        }
        Spacer(Modifier.height(24.dp))
        LoadingButton(
            stringResource(if (codeStep.shown) R.string.edit_profile_save else R.string.password_entry_continue),
            if (codeStep.shown) codeStep.checking else runner.busy,
            onTap = ::next,
        )
    }
}

@Composable
private fun RemoveScreen(twoFactor: TwoFactorRepository, currentPassword: String, onBack: () -> Unit, onDone: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val showNotification = LocalShowNotification.current
    val scope = rememberCoroutineScope()
    val runner = remember { StepRunner(context) }
    val removed = stringResource(R.string.password_entry_removed_notif)

    FlowScaffold(stringResource(R.string.password_entry_remove_title), onBack) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(cs.errorContainer.copy(alpha = 0.5f))
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SymbolIcon(Symbols.warning, color = cs.error, size = 24.dp)
            Spacer(Modifier.width(12.dp))
            Text(stringResource(R.string.password_entry_remove_warning), color = cs.onSurface, fontSize = 14.sp, modifier = Modifier.weight(1f))
        }
        Spacer(Modifier.height(24.dp))
        ErrorBox(runner.error)
        LoadingButton(stringResource(R.string.password_entry_delete_action), runner.busy, destructive = true) {
            scope.launch {
                runner.run {
                    twoFactor.remove(currentPassword)
                    showNotification(removed)
                    onDone()
                }
            }
        }
    }
}

@Composable
private fun FlowScaffold(title: String, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().background(cs.surface).statusBarsPadding()) {
        KometTopBar(title = title, onBack = onBack)
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 32.dp),
            content = content,
        )
    }
}

@Composable
private fun PanelCard(content: @Composable ColumnScope.() -> Unit) {
    SettingsCard { Column(Modifier.fillMaxWidth().padding(20.dp), content = content) }
}

@Composable
private fun IconBadge(icon: Int) {
    val cs = MaterialTheme.colorScheme
    Box(
        Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)).background(cs.primaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        SymbolIcon(icon, color = cs.primary, size = 24.dp)
    }
}

@Composable
private fun HeaderTile(icon: Int, title: String, subtitle: String) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
        IconBadge(icon)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = cs.onSurface, fontSize = 16.sp, fontWeight = FontWeight.W600)
            Spacer(Modifier.height(4.dp))
            Text(subtitle, color = cs.onSurfaceVariant, fontSize = 13.sp)
        }
    }
}

@Composable
private fun StepIndicator(step: Int) {
    val cs = MaterialTheme.colorScheme
    val labels = listOf(
        stringResource(R.string.password_entry_step_password),
        stringResource(R.string.password_entry_step_hint),
        stringResource(R.string.password_entry_step_email),
        stringResource(R.string.password_entry_step_code),
        stringResource(R.string.login_done),
    )
    Row(Modifier.fillMaxWidth()) {
        labels.forEachIndexed { index, label ->
            val active = index <= step
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    Modifier.size(28.dp).clip(CircleShape).background(if (active) cs.primary else cs.surfaceContainerHighest),
                    contentAlignment = Alignment.Center,
                ) {
                    if (active) {
                        SymbolIcon(Symbols.check, color = cs.onPrimary, size = 16.dp)
                    } else {
                        Text("${index + 1}", color = cs.onSurfaceVariant, fontSize = 12.sp)
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    label,
                    color = if (index == step) cs.primary else cs.onSurfaceVariant,
                    fontSize = 11.sp,
                    fontWeight = if (index == step) FontWeight.W600 else FontWeight.Normal,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun StepTitle(title: String, subtitle: String) {
    val cs = MaterialTheme.colorScheme
    Text(title, color = cs.onSurface, fontSize = 17.sp, fontWeight = FontWeight.W600, fontFamily = UnboundedFontFamily)
    Spacer(Modifier.height(8.dp))
    Text(subtitle, color = cs.onSurfaceVariant, fontSize = 14.sp)
    Spacer(Modifier.height(16.dp))
}

@Composable
private fun SectionTitle(title: String) {
    val cs = MaterialTheme.colorScheme
    Text(title, color = cs.onSurface, fontSize = 17.sp, fontWeight = FontWeight.W600, fontFamily = UnboundedFontFamily)
    Spacer(Modifier.height(16.dp))
}

@Composable
private fun ErrorBox(message: String?, withIcon: Boolean = false) {
    val cs = MaterialTheme.colorScheme
    message ?: return
    Row(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 16.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(cs.errorContainer)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (withIcon) {
            SymbolIcon(Symbols.error, color = cs.error, size = 20.dp)
            Spacer(Modifier.width(8.dp))
        }
        Text(message, color = cs.onErrorContainer, fontSize = 14.sp, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun FieldBox(
    value: String,
    onChange: (String) -> Unit,
    hint: String,
    keyboardType: KeyboardType,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    trailing: (@Composable () -> Unit)? = null,
) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .height(56.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(cs.surfaceContainerHighest)
            .padding(start = 16.dp, end = if (trailing == null) 16.dp else 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicTextField(
            value = value,
            onValueChange = onChange,
            singleLine = true,
            textStyle = TextStyle(color = cs.onSurface, fontSize = 16.sp),
            cursorBrush = SolidColor(cs.primary),
            visualTransformation = visualTransformation,
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
            modifier = Modifier.weight(1f),
            decorationBox = { inner ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) Text(hint, color = cs.onSurfaceVariant, fontSize = 16.sp)
                    inner()
                }
            },
        )
        trailing?.invoke()
    }
}

@Composable
private fun PlainField(value: String, onChange: (String) -> Unit, hint: String, keyboardType: KeyboardType = KeyboardType.Text) {
    FieldBox(value, onChange, hint, keyboardType)
}

@Composable
private fun CodeField(value: String, onChange: (String) -> Unit) {
    FieldBox(value, { text -> onChange(text.filter(Char::isDigit).take(EmailCodeLength)) }, "000000", KeyboardType.Number)
}

@Composable
private fun PasswordField(value: String, onChange: (String) -> Unit, hint: String) {
    val cs = MaterialTheme.colorScheme
    var visible by remember { mutableStateOf(false) }
    FieldBox(
        value,
        onChange,
        hint,
        KeyboardType.Password,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
    ) {
        Box(
            Modifier.size(48.dp).clip(CircleShape).clickable { visible = !visible },
            contentAlignment = Alignment.Center,
        ) {
            SymbolIcon(if (visible) Symbols.visibility_off else Symbols.visibility, color = cs.onSurfaceVariant, size = 22.dp)
        }
    }
}

@Composable
private fun LoadingButton(label: String, busy: Boolean, destructive: Boolean = false, onTap: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val background = if (destructive) cs.error else cs.primary
    val foreground = if (destructive) cs.onError else cs.onPrimary
    Box(
        Modifier
            .fillMaxWidth()
            .height(52.dp)
            .clip(RoundedCornerShape(26.dp))
            .background(background)
            .clickable(enabled = !busy, onClick = onTap),
        contentAlignment = Alignment.Center,
    ) {
        if (busy) {
            CircularProgressIndicator(Modifier.size(22.dp), color = foreground, strokeWidth = 2.5.dp)
        } else {
            Text(label, color = foreground, fontSize = 15.sp, fontWeight = FontWeight.W600)
        }
    }
}

/** The original's `_promptPassword`: the current password, asked before every change. */
@Composable
private fun CurrentPasswordPrompt(onDismiss: () -> Unit, onSubmit: (String) -> Unit) {
    val cs = MaterialTheme.colorScheme
    var password by remember { mutableStateOf("") }
    fun submit() {
        if (password.isNotEmpty()) onSubmit(password)
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier
                .padding(horizontal = 24.dp)
                .widthIn(max = 380.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(cs.surfaceContainerHigh)
                .padding(start = 20.dp, top = 18.dp, end = 20.dp, bottom = 16.dp),
        ) {
            Text(
                stringResource(R.string.password_entry_confirm_title),
                color = cs.onSurface,
                fontSize = 18.sp,
                fontWeight = FontWeight.W700,
                fontFamily = UnboundedFontFamily,
            )
            Spacer(Modifier.height(16.dp))
            PasswordField(password, { password = it }, stringResource(R.string.password_entry_current_password_hint))
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.spoof_dialog_cancel), color = cs.onSurfaceVariant) }
                Spacer(Modifier.width(8.dp))
                FilledTonalButton(onClick = ::submit, colors = ButtonDefaults.filledTonalButtonColors()) {
                    Text(stringResource(R.string.password_entry_continue))
                }
            }
        }
    }
}
