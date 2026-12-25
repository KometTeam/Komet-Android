package pw.komet.app.frontend.chats.chat

import androidx.compose.runtime.Stable
import androidx.compose.ui.geometry.Offset

/**
 * What the composer needs from a recording held on its button — a voice or a round note:
 * the same gesture drives both, and the same indicator stands in for the text field.
 */
@Stable
interface ComposerRecording {
    val isRecording: Boolean
    val elapsedMs: Long

    /** How far the finger has gone towards cancelling, 0..1. */
    val cancelDrag: Float
    val locked: Boolean

    /** How far the finger has gone towards the lock, 0..1. */
    val lockDrag: Float

    fun start()

    /** [offsetDp] is from where the long press began, in dp — the thresholds are in dp. */
    fun handleDrag(offsetDp: Offset)

    fun handleEnd()

    fun stop(cancel: Boolean)
}
