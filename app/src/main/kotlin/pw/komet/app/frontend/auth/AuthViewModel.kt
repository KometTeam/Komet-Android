package pw.komet.app.frontend.auth

import androidx.lifecycle.viewModelScope
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import pw.komet.app.backend.protocol.PresetAvatarPayload
import pw.komet.app.backend.sdk.SdkRuntime
import pw.komet.app.backend.sdk.SdkSignIn
import pw.komet.app.backend.protocol.PresetAvatarCategoryPayload
import android.content.Context
import android.os.SystemClock
import androidx.lifecycle.ViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import pw.komet.app.backend.Api
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import pw.komet.app.backend.ApiError
import pw.komet.app.backend.session.SessionManager
import pw.komet.app.core.config.Country

data class AuthUiState(
    val country: Country,
    val phoneDigits: String = "",
    val requestingCode: Boolean = false,
    val requestError: ApiError? = null,
    val pickingCountry: Boolean = false,
    val userPickedCountry: Boolean = false,
    val codePhone: String? = null,
    val twoFaHint: String? = null,
    val showing2fa: Boolean = false,
    /** The masked address a forgotten password can be recovered through; null when the server names none. */
    val recoveryEmail: String? = null,
    /** Which recovery screen is up over the password, if any. */
    val recovery: RecoveryStage? = null,
    /** The address the recovery code went to, masked. */
    val recoveryCodeEmail: String? = null,
    val registering: Boolean = false,
    val presetAvatars: List<PresetAvatarCategoryPayload> = emptyList(),
    /** The number being confirmed by an outgoing call, while that screen is up. */
    val callPhone: String? = null,
    /** Where to call; the server may hand out another one while the screen is up. */
    val callNumber: String? = null,
    /** When the call window closes, on the boot clock (`SystemClock.elapsedRealtime`); null when the SDK names none. */
    val callDeadline: Long? = null,
    /** Why the call did not sign in (a timeout is the call window running out). */
    val callError: ApiError? = null,
    /** Set once the account is signed in without a screen asking for it (after a call). */
    val signedIn: Boolean = false,
)

class AuthViewModel(private val defaultCountry: Country, private val appContext: Context) : ViewModel() {
    private val _state = MutableStateFlow(AuthUiState(country = defaultCountry))
    val state: StateFlow<AuthUiState> = _state.asStateFlow()

    /** The SDK's sign-in: one attempt asks each question in turn. */
    private val sdkSignIn: SdkSignIn by lazy {
        SdkSignIn(
            viewModelScope,
            run = { answer -> withContext(Dispatchers.IO) { SdkRuntime.client(appContext).signIn(answer) } },
            onServer = SdkRuntime::rememberServer,
        )
    }

    private var callJob: Job? = null

    /** The handshake without signing in, for the registration countries; stopped before a sign-in takes the client. */
    private var probeJob: Job? = null
    private var refreshJob: Job? = null
    private var completed = false

    fun enterLogin() {
        if (completed) {
            completed = false
            sdkSignIn.abandon()
            _state.value = AuthUiState(country = defaultCountry)
        }
        val ui = _state.value
        if (ui.requestingCode || ui.codePhone != null || ui.callPhone != null || probeJob?.isActive == true) return
        if (Api.server.value == null) probeJob = viewModelScope.launch { Api.probe(appContext) }
    }

    fun setPhoneDigits(digits: String) {
        _state.update { it.copy(phoneDigits = digits) }
    }

    fun openCountryPicker() {
        _state.update { it.copy(pickingCountry = true) }
    }

    fun closeCountryPicker() {
        _state.update { it.copy(pickingCountry = false) }
    }

    fun selectCountry(country: Country) {
        _state.update {
            val changed = country.code != it.country.code
            it.copy(
                country = country,
                phoneDigits = if (changed) "" else it.phoneDigits,
                userPickedCountry = true,
                pickingCountry = false,
            )
        }
    }

    fun suggestCountry(country: Country) {
        _state.update { if (it.userPickedCountry) it else it.copy(country = country) }
    }

    fun closeCodeScreen() {
        sdkSignIn.abandon()
        _state.update { it.copy(codePhone = null) }
    }

    fun close2fa() {
        sdkSignIn.abandon()
        stopCall()
        _state.update { it.copy(showing2fa = false, codePhone = null, recovery = null, recoveryEmail = null) }
    }

    /** The original has no recovery; MAX's: a code to the bound address, then a new password, then signed in. */
    suspend fun forgotPassword(): AuthStepResult = recoveryStep(sdkSignIn.forgotPassword(), ApiError.UnexpectedAuthResponse)

    suspend fun submitRecoveryCode(code: String): AuthStepResult = recoveryStep(sdkSignIn.code(code), ApiError.UnexpectedAuthResponse)

    suspend fun resendRecoveryCode(): ApiError? = when (val step = sdkSignIn.resendEmailCode()) {
        is SdkSignIn.Step.EmailCode -> step.rejection
        else -> errorOf(step)
    }

    suspend fun submitNewPassword(password: String, hint: String): AuthStepResult =
        recoveryStep(sdkSignIn.newPassword(password, hint), ApiError.UnexpectedAuthResponse)

    /** Back from the code to the password; from the new password the attempt starts over, as the SDK allows no way back there. */
    suspend fun leaveRecovery() {
        when (_state.value.recovery) {
            RecoveryStage.Code -> when (val step = sdkSignIn.back()) {
                is SdkSignIn.Step.Password -> _state.update { it.copy(recovery = null, recoveryEmail = step.recoveryEmail ?: it.recoveryEmail) }
                else -> close2fa()
            }
            RecoveryStage.NewPassword -> close2fa()
            null -> Unit
        }
    }

    private suspend fun recoveryStep(step: SdkSignIn.Step, refused: ApiError): AuthStepResult = when (step) {
        is SdkSignIn.Step.EmailCode -> if (_state.value.recovery == RecoveryStage.Code) {
            AuthStepResult.Failed(step.rejection ?: refused)
        } else {
            _state.update { it.copy(recovery = RecoveryStage.Code, recoveryCodeEmail = step.email ?: it.recoveryEmail) }
            AuthStepResult.Continue
        }
        is SdkSignIn.Step.NewPassword -> if (_state.value.recovery == RecoveryStage.NewPassword) {
            AuthStepResult.Failed(step.rejection ?: refused)
        } else {
            _state.update { it.copy(recovery = RecoveryStage.NewPassword) }
            AuthStepResult.Continue
        }
        is SdkSignIn.Step.Password -> AuthStepResult.Failed(step.rejection ?: refused)
        else -> sdkStep(step, refused)
    }

    fun closeCallScreen() {
        sdkSignIn.abandon()
        stopCall()
    }

    /** Starts over with the same number: a new number to call, or a code when the server prefers it. */
    fun refreshCall() {
        val phone = _state.value.callPhone ?: return
        if (refreshJob?.isActive == true) return
        callJob?.cancel()
        _state.update { it.copy(callNumber = null, callDeadline = null, callError = null) }
        refreshJob = viewModelScope.launch {
            sdkRequestCode(phone)?.let { error -> _state.update { it.copy(callError = error) } }
        }
    }

    private fun deadline(step: SdkSignIn.Step.CallNumber): Long? =
        step.expiresAfterMillis?.takeIf { it > 0 }?.let { SystemClock.elapsedRealtime() + it }

    private fun stopCall() {
        callJob?.cancel()
        refreshJob?.cancel()
        _state.update { it.copy(callPhone = null, callNumber = null, callDeadline = null, callError = null) }
    }

    /**
     * The SDK asks the server whether the call came through only after the number is shown, and
     * answers with the next step once it has: a new number, a password, a profile to create, the
     * account, or the call window running out.
     */
    private fun showCall(phone: String, first: SdkSignIn.Step.CallNumber) {
        callJob?.cancel()
        _state.update {
            it.copy(codePhone = null, callPhone = phone, callNumber = first.number, callDeadline = deadline(first), callError = null)
        }
        callJob = viewModelScope.launch {
            var step = sdkSignIn.callNumberShown()
            while (step is SdkSignIn.Step.CallNumber) {
                val next = step
                _state.update { it.copy(callNumber = next.number, callDeadline = deadline(next)) }
                step = sdkSignIn.callNumberShown()
            }
            when (step) {
                SdkSignIn.Step.Cancelled -> Unit
                is SdkSignIn.Step.Failed -> {
                    val error = step.error
                    _state.update { it.copy(callError = error) }
                }
                else -> when (val result = sdkStep(step, ApiError.UnexpectedAuthResponse)) {
                    AuthStepResult.SignedIn -> _state.update { it.copy(signedIn = true) }
                    is AuthStepResult.Failed -> _state.update { it.copy(callError = result.error) }
                    AuthStepResult.NeedsPassword, AuthStepResult.NeedsRegistration, AuthStepResult.Continue -> Unit
                }
            }
        }
    }

    fun requestCode(phone: String) {
        val ui = _state.value
        if (ui.requestingCode || ui.codePhone != null || ui.callPhone != null) return
        _state.update { it.copy(requestingCode = true, requestError = null) }
        viewModelScope.launch {
            try {
                val error = sdkRequestCode(phone)
                _state.update { it.copy(requestError = error) }
            } finally {
                _state.update { it.copy(requestingCode = false) }
            }
        }
    }

    fun consumeRequestError() {
        _state.update { it.copy(requestError = null) }
    }

    suspend fun resendCode(phone: String): ApiError? = sdkResend()

    suspend fun submitCode(code: String): AuthStepResult = sdkStep(sdkSignIn.code(code), ApiError.UnexpectedAuthResponse)

    suspend fun submitPassword(password: String): AuthStepResult = sdkStep(sdkSignIn.password(password), ApiError.PasswordRejected)

    suspend fun submitRegistration(firstName: String, lastName: String, photoId: Long?): AuthStepResult =
        sdkStep(sdkSignIn.register(firstName, lastName, photoId), ApiError.UnexpectedAuthResponse)

    fun cancelRegistration() {
        sdkSignIn.abandon()
        stopCall()
        _state.update { it.copy(registering = false, presetAvatars = emptyList()) }
    }

    private suspend fun sdkRequestCode(phone: String): ApiError? {
        val probe = probeJob
        probeJob = null
        if (probe != null && withTimeoutOrNull(2_000L) { probe.cancelAndJoin() } == null) return ApiError.Timeout
        sdkSignIn.restart().let { first -> if (first !is SdkSignIn.Step.Phone) return errorOf(first) }
        return when (val step = sdkSignIn.phone(phone)) {
            is SdkSignIn.Step.Code -> {
                _state.update { it.copy(codePhone = phone, callPhone = null, callNumber = null, callError = null) }
                null
            }
            is SdkSignIn.Step.CallNumber -> {
                showCall(phone, step)
                null
            }
            else -> errorOf(step)
        }
    }

    private suspend fun sdkResend(): ApiError? = when (val step = sdkSignIn.resendCode()) {
        is SdkSignIn.Step.Code -> step.rejection
        else -> errorOf(step)
    }

    /**
     * What the screens do with the SDK's next question. A question asked again after an answer
     * means the answer was refused ([refused] when the SDK names no reason).
     */
    private suspend fun sdkStep(step: SdkSignIn.Step, refused: ApiError): AuthStepResult = when (step) {
        is SdkSignIn.Step.SignedIn -> {
            val accountId = step.session.userId?.toLongOrNull() ?: return AuthStepResult.Failed(ApiError.MalformedResponse)
            SessionManager.signIn(appContext, accountId)
            completed = true
            AuthStepResult.SignedIn
        }
        is SdkSignIn.Step.Code -> AuthStepResult.Failed(step.rejection ?: refused)
        is SdkSignIn.Step.Password -> if (_state.value.showing2fa) {
            AuthStepResult.Failed(step.rejection ?: refused)
        } else {
            _state.update { it.copy(twoFaHint = step.hint, showing2fa = true, recoveryEmail = step.recoveryEmail, recovery = null) }
            AuthStepResult.NeedsPassword
        }
        is SdkSignIn.Step.Registration -> if (step.avatars.isEmpty() && step.canRequestAvatars && !_state.value.registering) {
            sdkStep(sdkSignIn.requestAvatars(), refused)
        } else if (_state.value.registering) {
            AuthStepResult.Failed(refused)
        } else {
            _state.update { it.copy(registering = true, presetAvatars = presetAvatars(step.avatars)) }
            AuthStepResult.NeedsRegistration
        }
        else -> AuthStepResult.Failed(errorOf(step))
    }

    private fun errorOf(step: SdkSignIn.Step): ApiError = when (step) {
        is SdkSignIn.Step.Failed -> step.error
        SdkSignIn.Step.Cancelled -> ApiError.NotConnected
        is SdkSignIn.Step.Code -> step.rejection ?: ApiError.UnexpectedAuthResponse
        is SdkSignIn.Step.Password -> step.rejection ?: ApiError.UnexpectedAuthResponse
        else -> ApiError.UnexpectedAuthResponse
    }

}

sealed interface AuthStepResult {
    data object SignedIn : AuthStepResult

    data object NeedsPassword : AuthStepResult

    data object NeedsRegistration : AuthStepResult

    /** The next screen of the same flow is up. */
    data object Continue : AuthStepResult

    data class Failed(val error: ApiError) : AuthStepResult
}

enum class RecoveryStage { Code, NewPassword }

/** The SDK's groups `{name, avatars: [{photo_id, url}]}` as the registration screen reads them. */
internal fun presetAvatars(groups: List<JsonObject>): List<PresetAvatarCategoryPayload> = groups.map { group ->
    PresetAvatarCategoryPayload(
        name = (group["name"] as? JsonPrimitive)?.contentOrNull,
        avatars = (group["avatars"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.map { avatar ->
            PresetAvatarPayload(
                id = (avatar["photo_id"] as? JsonPrimitive)?.contentOrNull?.toLongOrNull()?.let(::JsonPrimitive),
                url = (avatar["url"] as? JsonPrimitive)?.contentOrNull,
            )
        },
    )
}
