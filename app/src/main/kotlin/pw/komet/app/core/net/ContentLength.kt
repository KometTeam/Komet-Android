package pw.komet.app.core.net

import java.net.URLConnection

/** The length the server declared, or -1; `contentLengthLong` exists only from Android 7. */
val URLConnection.declaredLength: Long
    get() = getHeaderField("Content-Length")?.trim()?.toLongOrNull() ?: -1L
