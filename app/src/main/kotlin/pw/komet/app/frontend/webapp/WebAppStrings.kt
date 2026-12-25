package pw.komet.app.frontend.webapp

import android.content.Context
import pw.komet.app.R

/** MAX's wording around a mini app, read once for the screen ([title] is the app's name). */
internal class WebAppStrings private constructor(private val context: Context, title: String) {
    val closeTitle = text(R.string.web_app_close_title)
    val closeSubtitle: String = context.getString(R.string.web_app_close_subtitle, title)
    val closeAccept = text(R.string.web_app_close_accept)
    val cancel = text(R.string.web_app_cancel)
    val refresh = text(R.string.web_app_refresh)
    val errorTitle = text(R.string.web_app_error_title)
    val errorSubtitle = text(R.string.web_app_error_subtitle)
    val errorRetry = text(R.string.web_app_error_retry)
    val unsupported = text(R.string.web_app_unsupported)
    val phoneTitle = text(R.string.web_app_phone_title)
    val phoneShare = text(R.string.web_app_phone_share)
    val phoneDecline = text(R.string.web_app_phone_decline)
    val biometryTitle = text(R.string.web_app_biometry_title)
    val biometryReason = text(R.string.web_app_biometry_default_reason)
    val biometryAccept = text(R.string.web_app_biometry_accept)
    val biometryDecline = text(R.string.web_app_biometry_decline)
    val biometrySettingsTitle = text(R.string.web_app_biometry_settings_title)
    val permissionsTitle = text(R.string.web_app_permissions_title)
    val goToSettings = text(R.string.web_app_go_to_settings)
    val downloadTitle = text(R.string.web_app_download_title)
    val downloadAccept = text(R.string.web_app_download_accept)

    fun permissionReason(camera: Boolean, mic: Boolean): String = text(
        when {
            camera && mic -> R.string.web_app_permissions_both_reason
            camera -> R.string.web_app_permissions_camera_reason
            else -> R.string.web_app_permissions_mic_reason
        },
    )

    fun permissionDenied(camera: Boolean, mic: Boolean): String = text(
        when {
            camera && mic -> R.string.web_app_permissions_both_denied
            camera -> R.string.web_app_permissions_camera_denied
            else -> R.string.web_app_permissions_mic_denied
        },
    )

    private fun text(id: Int): String = context.getString(id)

    companion object {
        fun of(context: Context, title: String) = WebAppStrings(context, title)
    }
}
