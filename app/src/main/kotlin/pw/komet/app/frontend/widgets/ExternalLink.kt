package pw.komet.app.frontend.widgets

import android.content.Context
import android.content.Intent
import android.net.Uri
import pw.komet.app.ui.format.MessageLinks

private val OPENABLE_SCHEMES = setOf("http", "https", "mailto", "tel")

/**
 * False when the link is not opened; the caller says so. Only a web address, a mail address or a
 * phone number goes out: the address comes from a message, a bot's button or the server, and
 * `intent:`, `file:`, `content:` or another app's own scheme would start whatever it names.
 */
fun openExternalUrl(context: Context, rawUrl: String?): Boolean {
    if (rawUrl.isNullOrBlank()) return false
    return runCatching {
        val address = Uri.parse(MessageLinks.target(rawUrl.trim()))
        if (address.scheme?.lowercase() !in OPENABLE_SCHEMES) return false
        context.startActivity(Intent(Intent.ACTION_VIEW, address).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    }.getOrDefault(false)
}
