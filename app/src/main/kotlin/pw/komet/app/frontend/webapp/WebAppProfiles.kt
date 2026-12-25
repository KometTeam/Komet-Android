package pw.komet.app.frontend.webapp

import android.webkit.WebView
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

/**
 * One WebView profile per account for its mini apps: cookies and
 * storage the pages leave stay with the account, and go with it at sign-out. Where the WebView
 * has no profiles, the default one is used, as before.
 */
object WebAppProfiles {
    private fun name(accountId: Long) = "webapp_$accountId"

    private val supported: Boolean get() = WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)

    fun apply(webView: WebView, accountId: Long) {
        if (supported) runCatching { WebViewCompat.setProfile(webView, name(accountId)) }
    }

    /** Main thread only; a profile a live WebView still uses cannot go and is left. */
    fun delete(accountId: Long) {
        if (supported) runCatching { ProfileStore.getInstance().deleteProfile(name(accountId)) }
    }
}
