package pw.komet.app.frontend.widgets

import android.view.HapticFeedbackConstants
import android.os.Build
import android.view.View
import kotlinx.coroutines.delay
import pw.komet.app.core.config.ChatPreferences

/**
 * The original's `Haptics` patterns, each impact mapped onto the constant Flutter's engine
 * sends for it on Android, so a gesture feels the way it does there. Every haptic of the app
 * goes through here, so the switch in the notification settings silences all of them.
 */
object Haptics {
    val enabled: Boolean get() = ChatPreferences[ChatPreferences.Flag.HAPTICS]

    /** Any platform constant, for a feel the named patterns do not cover. */
    fun perform(view: View, constant: Int) {
        if (enabled) view.performHapticFeedback(constant)
    }

    /** What Compose's `LongPress` sends: something was taken hold of. */
    fun longPress(view: View) = perform(view, HapticFeedbackConstants.LONG_PRESS)

    /** What Compose's `TextHandleMove` sends: a step of a drag or a slider. */
    fun handleMove(view: View) = perform(
        view,
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) HapticFeedbackConstants.TEXT_HANDLE_MOVE else HapticFeedbackConstants.CLOCK_TICK,
    )

    /** A light tick: a toggle — a mode switched, a camera flipped, a torch lit. */
    fun tap(view: View) {
        perform(view, HapticFeedbackConstants.VIRTUAL_KEY)
    }

    /** A quick tick: something went off — a message sent, a recording started or locked. */
    fun send(view: View) {
        perform(view, HapticFeedbackConstants.VIRTUAL_KEY)
    }

    /** A firmer tick: something was picked up — a sticker lifted for a closer look. */
    fun medium(view: View) {
        perform(view, HapticFeedbackConstants.KEYBOARD_TAP)
    }

    /** The faintest tick: the choice under the finger changed. */
    fun selection(view: View) {
        perform(view, HapticFeedbackConstants.CLOCK_TICK)
    }

    /** Two heavy beats 120 ms apart: something was refused or thrown away. */
    suspend fun error(view: View) {
        if (!enabled) return
        perform(view, HapticFeedbackConstants.CONTEXT_CLICK)
        delay(120)
        perform(view, HapticFeedbackConstants.CONTEXT_CLICK)
    }
}
