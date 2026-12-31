package pw.komet.app.core.calls

import kolibri.sdk.VideoFrameInfoHolder

internal fun VideoFrameInfoHolder.fillFrame(
    byteCount: Int,
    width: Int,
    height: Int,
    author: String? = null,
): Boolean {
    fun set(name: String, value: Any?) {
        javaClass.getDeclaredField(name).apply { isAccessible = true }.set(this, value)
    }
    set("byteCount", byteCount)
    set("width", width)
    set("height", height)
    set("author", author)
    return true
}
