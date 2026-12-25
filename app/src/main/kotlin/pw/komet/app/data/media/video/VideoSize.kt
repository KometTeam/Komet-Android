package pw.komet.app.data.media.video

/** A frame size in pixels; an encoder only takes even sides. */
data class VideoSize(val width: Int, val height: Int) {
    val shortSide: Int get() = minOf(width, height)
}
