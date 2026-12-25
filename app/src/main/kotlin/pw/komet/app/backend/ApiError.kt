package pw.komet.app.backend

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import pw.komet.app.R

/** [Server] carries text the server already localized; the rest map to resources. */
sealed interface ApiError {
    data object NotConnected : ApiError

    data object Timeout : ApiError

    data object ConnectFailed : ApiError

    data object MalformedResponse : ApiError

    data object MissingToken : ApiError

    data object MissingAccountId : ApiError

    data object UnexpectedAuthResponse : ApiError

    data object PasswordRejected : ApiError

    data object PasswordCheckUnavailable : ApiError

    /**
     * [serverMessage] is what the server already localized; [key] is its machine name, which
     * some answers are only distinguishable by — `not.ready` means "ask again", not "failed".
     */
    data class Server(val serverMessage: String, val key: String? = null) : ApiError

    /** The server or the SDK refused; [code] is the SDK's kind of failure, without the server's text. */
    data class Rejected(val code: String) : ApiError
}

/** The server is still processing what was just uploaded and wants the send repeated. */
val ApiError.isNotReady: Boolean
    get() = (this is ApiError.Server && key?.contains("not.ready") == true) ||
        (this is ApiError.Rejected && code == "attachment_not_ready")

/**
 * [unknownDelivery]: the request may have reached the server (the SDK cannot say it did not), so
 * a send that failed so must not be repeated by itself.
 */
class ApiException(val error: ApiError, val unknownDelivery: Boolean = false) : Exception(error.diagnosticText())

private fun ApiError.messageResource(): Int = when (this) {
    ApiError.NotConnected -> R.string.error_not_connected
    ApiError.Timeout -> R.string.error_timeout
    ApiError.ConnectFailed -> R.string.server_reconnect_failed
    ApiError.MalformedResponse -> R.string.error_malformed_response
    ApiError.MissingToken -> R.string.error_missing_token
    ApiError.MissingAccountId -> R.string.error_missing_account_id
    ApiError.UnexpectedAuthResponse -> R.string.error_unexpected_auth_response
    ApiError.PasswordRejected -> R.string.password_entry_wrong_password
    ApiError.PasswordCheckUnavailable -> R.string.error_password_check_unavailable
    is ApiError.Server -> R.string.error_generic
    is ApiError.Rejected -> R.string.error_generic
}

fun ApiError.text(context: Context): String =
    if (this is ApiError.Server && serverMessage.isNotBlank()) serverMessage else context.getString(messageResource())

@Composable
fun ApiError.text(): String =
    if (this is ApiError.Server && serverMessage.isNotBlank()) serverMessage else stringResource(messageResource())

private fun ApiError.diagnosticText(): String =
    if (this is ApiError.Server) serverMessage.ifBlank { key.orEmpty() } else this::class.simpleName.orEmpty()

fun Throwable.asApiError(): ApiError = (this as? ApiException)?.error ?: ApiError.Server(
    message?.takeIf { it.isNotBlank() } ?: ApiError.MalformedResponse.diagnosticText(),
)
