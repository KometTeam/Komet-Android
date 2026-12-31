package pw.komet.app.frontend.auth

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.os.ConfigurationCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch
import pw.komet.app.R
import pw.komet.app.backend.Api
import pw.komet.app.backend.ApiError
import pw.komet.app.backend.text
import pw.komet.app.core.config.Countries
import pw.komet.app.core.storage.Settings
import pw.komet.app.frontend.widgets.LocalShowNotification

@Composable
fun AuthFlow(onSignedIn: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val showNotification = LocalShowNotification.current
    val configuration = LocalConfiguration.current
    val languageCode = remember(configuration) {
        ConfigurationCompat.getLocales(configuration)[0]?.language ?: "en"
    }

    val viewModel = viewModel { AuthViewModel(Countries.default(context), context.applicationContext) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(viewModel) { viewModel.enterLogin() }

    val server by Api.server.collectAsStateWithLifecycle()
    val countries = remember(server) { Countries.registration(context, server?.regCountryCodes, server?.location) }
    LaunchedEffect(server?.location) {
        server?.location?.let { Countries.byCode(context, it) }?.let(viewModel::suggestCountry)
    }

    fun report(error: ApiError) = showNotification(error.text(context))

    LaunchedEffect(state.requestError) {
        state.requestError?.let {
            report(it)
            viewModel.consumeRequestError()
        }
    }

    fun stepError(result: AuthStepResult): String? = when (result) {
        AuthStepResult.SignedIn -> {
            onSignedIn()
            null
        }
        is AuthStepResult.Failed -> result.error.text(context)
        else -> null
    }

    LaunchedEffect(state.signedIn) {
        if (viewModel.state.value.signedIn) onSignedIn()
    }

    Box(Modifier.fillMaxSize()) {
        LoginScreen(
            country = state.country,
            phoneDigits = state.phoneDigits,
            requesting = state.requestingCode,
            languageCode = languageCode,
            onPhoneChange = viewModel::setPhoneDigits,
            onPickCountry = viewModel::openCountryPicker,
            onPickLocale = { tag -> scope.launch { Settings.setLocaleTag(context, tag) } },
            onCodeRequested = viewModel::requestCode,
        )
        AnimatedVisibility(
            visible = state.codePhone != null,
            enter = slideInHorizontally(tween(300)) { it },
            exit = slideOutHorizontally(tween(300)) { it },
        ) {
            val phone = rememberLastNonNull(state.codePhone)
            CodeConfirmationScreen(
                phoneNumber = phone,
                onBack = viewModel::closeCodeScreen,
                onSubmitCode = { code ->
                    when (val result = viewModel.submitCode(code)) {
                        AuthStepResult.SignedIn -> {
                            onSignedIn()
                            null
                        }
                        AuthStepResult.NeedsPassword -> null
                        AuthStepResult.NeedsRegistration -> null
                        AuthStepResult.Continue -> null
                        is AuthStepResult.Failed -> result.error.text(context)
                    }
                },
                onResend = { viewModel.resendCode(phone)?.text(context) },
            )
        }
        AnimatedVisibility(
            visible = state.callPhone != null,
            enter = slideInHorizontally(tween(300)) { it },
            exit = slideOutHorizontally(tween(300)) { it },
        ) {
            CallOutScreen(
                phoneNumber = rememberLastNonNull(state.callPhone),
                callNumber = state.callNumber,
                deadline = state.callDeadline,
                error = state.callError,
                onBack = viewModel::closeCallScreen,
                onRefresh = viewModel::refreshCall,
            )
        }
        AnimatedVisibility(
            visible = state.showing2fa,
            enter = slideInHorizontally(tween(300)) { it },
            exit = slideOutHorizontally(tween(300)) { it },
        ) {
            Password2FAScreen(
                hint = state.twoFaHint,
                recoveryEmail = state.recoveryEmail,
                onBack = viewModel::close2fa,
                onForgot = { stepError(viewModel.forgotPassword()) },
                onSubmitPassword = { password ->
                    when (val result = viewModel.submitPassword(password)) {
                        AuthStepResult.SignedIn -> {
                            onSignedIn()
                            null
                        }
                        is AuthStepResult.Failed -> result.error.text(context)
                        else -> null
                    }
                },
            )
        }
        AnimatedVisibility(
            visible = state.showing2fa && state.recovery == RecoveryStage.Code,
            enter = slideInHorizontally(tween(300)) { it },
            exit = slideOutHorizontally(tween(300)) { it },
        ) {
            PasswordRecoveryCodeScreen(
                email = state.recoveryCodeEmail,
                onBack = { scope.launch { viewModel.leaveRecovery() } },
                onSubmitCode = { code -> stepError(viewModel.submitRecoveryCode(code)) },
                onResend = { viewModel.resendRecoveryCode()?.text(context) },
            )
        }
        AnimatedVisibility(
            visible = state.showing2fa && state.recovery == RecoveryStage.NewPassword,
            enter = slideInHorizontally(tween(300)) { it },
            exit = slideOutHorizontally(tween(300)) { it },
        ) {
            PasswordRecoveryNewScreen(
                onBack = { scope.launch { viewModel.leaveRecovery() } },
                onSubmit = { password, hint -> stepError(viewModel.submitNewPassword(password, hint)) },
            )
        }
        AnimatedVisibility(
            visible = state.registering,
            enter = slideInHorizontally(tween(300)) { it },
            exit = slideOutHorizontally(tween(300)) { it },
        ) {
            RegistrationScreen(
                avatars = state.presetAvatars,
                onBack = viewModel::cancelRegistration,
                onSubmit = { firstName, lastName, photoId ->
                    when (
                        val result =
                            viewModel.submitRegistration(firstName, lastName, photoId)
                    ) {
                        AuthStepResult.SignedIn -> {
                            onSignedIn()
                            null
                        }
                        is AuthStepResult.Failed -> result.error.text(context)
                        else -> null
                    }
                },
            )
        }
        AnimatedVisibility(
            visible = state.pickingCountry,
            enter = slideInHorizontally(tween(300)) { it },
            exit = slideOutHorizontally(tween(300)) { it },
        ) {
            SelectCountryScreen(
                countries = countries,
                selectedCountry = state.country,
                languageCode = languageCode,
                onSelect = viewModel::selectCountry,
                onClose = viewModel::closeCountryPicker,
            )
        }
    }
}

/** Keeps the last value so a screen animating out still renders its content. */
@Composable
private fun rememberLastNonNull(value: String?): String {
    val holder = remember { arrayOf("") }
    if (value != null) holder[0] = value
    return holder[0]
}
