package pw.komet.app.core.push

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The switch for the original's FKM: notifications through the app's own connection, kept
 * open by [ConnectionService]. Kept in plain preferences because a reboot or an alarm has to
 * read it at once, before anything else of the app is up.
 *
 * Deviation from the original, where FKM starts switched off: this build has no FCM to fall
 * back on, so without it there would be no notifications at all.
 */
object BackgroundConnection {
    private const val PREFS = "komet_push"
    private const val KEY_ENABLED = "background_connection"
    private const val KEY_PERMISSION_ASKED = "notification_permission_asked"
    private const val KEY_SIGNED_IN = "signed_in"

    private val _enabled = MutableStateFlow<Boolean?>(null)

    fun enabled(context: Context): StateFlow<Boolean?> {
        if (_enabled.value == null) _enabled.value = isEnabled(context)
        return _enabled.asStateFlow()
    }

    fun isEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_ENABLED, true)

    fun setEnabled(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_ENABLED, value).apply()
        _enabled.value = value
        if (value) {
            ConnectionService.start(context)
            if (!AppVisibility.visible.value) Heartbeat.schedule(context)
        } else {
            ConnectionService.stop(context)
            Heartbeat.cancel(context)
        }
    }

    /** Called on every change of [AppVisibility]; a visible app has its own keepalive. */
    fun onVisibilityChanged(context: Context, visible: Boolean, signedIn: Boolean) {
        if (!signedIn || !isEnabled(context)) {
            Heartbeat.cancel(context)
            return
        }
        if (visible) {
            ConnectionService.start(context)
            Heartbeat.cancel(context)
        } else {
            Heartbeat.schedule(context)
        }
    }

    /** The next account is asked for the notification permission again, right after it signs in. */
    fun signedOut(context: Context) {
        ConnectionService.stop(context)
        Heartbeat.cancel(context)
        val prefs = prefs(context)
        prefs.edit().apply {
            remove(KEY_PERMISSION_ASKED)
            putBoolean(KEY_SIGNED_IN, false)
            prefs.all.keys.filter { it.startsWith("notified_until_") }.forEach(::remove)
        }.apply()
    }

    /**
     * The start found nobody signed in. Without this mark an install that never signed in read as
     * "an account from before the mark existed", and after a reboot the alarm woke the device
     * every half minute for it.
     */
    fun noAccount(context: Context) {
        if (!hasAccount(context)) return
        Heartbeat.cancel(context)
        prefs(context).edit().putBoolean(KEY_SIGNED_IN, false).apply()
    }

    fun signedIn(context: Context) {
        prefs(context).edit().putBoolean(KEY_SIGNED_IN, true).apply()
    }

    /**
     * Whether an account is signed in, readable at once by a reboot or an alarm: with none, the
     * heartbeat woke the device every 30 s after a reboot to connect for nobody. Missing (an
     * install from before this) reads as signed in, as it then was.
     */
    fun hasAccount(context: Context): Boolean = prefs(context).getBoolean(KEY_SIGNED_IN, true)

    /** The background connection should run: switched on and someone to run it for. */
    fun shouldRun(context: Context): Boolean = isEnabled(context) && hasAccount(context)

    /** True the first time it is called after a sign-in. */
    fun claimPermissionAsk(context: Context): Boolean {
        val prefs = prefs(context)
        if (prefs.getBoolean(KEY_PERMISSION_ASKED, false)) return false
        prefs.edit().putBoolean(KEY_PERMISSION_ASKED, true).apply()
        return true
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
