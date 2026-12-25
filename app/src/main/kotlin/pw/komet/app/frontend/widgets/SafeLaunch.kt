package pw.komet.app.frontend.widgets

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.activity.result.ActivityResultLauncher

/**
 * Starts a system picker, or answers false when the device has none: a phone with the Files app
 * turned off, a work profile or a stripped ROM threw ActivityNotFoundException from the tap and
 * closed the app.
 */
fun <I> ActivityResultLauncher<I>.launchIfPossible(input: I): Boolean = try {
    launch(input)
    true
} catch (_: ActivityNotFoundException) {
    false
}

/** [Context.startActivity] for a screen of the system that may not exist on this device. */
fun Context.startIfPossible(intent: Intent): Boolean = try {
    startActivity(intent)
    true
} catch (_: ActivityNotFoundException) {
    false
} catch (_: SecurityException) {
    false
}
