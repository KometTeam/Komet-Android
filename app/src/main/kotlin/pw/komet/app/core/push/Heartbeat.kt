package pw.komet.app.core.push

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import pw.komet.app.backend.Api
import pw.komet.app.backend.session.SessionManager
import pw.komet.app.core.coroutines.AppScope

/**
 * The background keepalive. The server drops a connection that has been silent for about
 * 40 s, and a timer inside the app does not run while the CPU sleeps, so the ping every 30 s
 * is driven by an alarm that wakes the device for one ping and its answer — a fraction of a
 * second awake — and reconnects if the answer does not come.
 *
 * The alarm is exact when the app may set exact alarms; otherwise the system may deliver it
 * late, the server drops the connection meanwhile, and its close wakes the device to
 * reconnect — slower and costlier, but nothing is lost: the LOGIN snapshot after the
 * reconnect brings what arrived in between. In Doze the system decides how often any of this
 * may happen.
 *
 * Between the alarms nothing of the app runs: the socket blocks in a read, and a message the
 * server sends wakes the device by itself.
 */
object Heartbeat {
    const val INTERVAL_MILLIS = 30_000L
    private const val PING_TIMEOUT_MILLIS = 10_000L
    private const val RECONNECT_WAIT_MILLIS = 20_000L
    private const val WAKE_LOCK_MILLIS = 35_000L
    private const val REQUEST_CODE = 0x6b62

    fun schedule(context: Context, delayMillis: Long = INTERVAL_MILLIS) {
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        val at = SystemClock.elapsedRealtime() + delayMillis
        val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()
        if (exact) {
            alarms.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pendingIntent(context))
        } else {
            alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pendingIntent(context))
        }
    }

    fun cancel(context: Context) {
        context.getSystemService(AlarmManager::class.java)?.cancel(pendingIntent(context))
    }

    internal fun beat(context: Context, done: () -> Unit) {
        val app = context.applicationContext
        val wakeLock = app.getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "komet:heartbeat")
            .apply {
                setReferenceCounted(false)
                acquire(WAKE_LOCK_MILLIS)
            }
        AppScope.launch {
            try {
                SessionManager.start(app)
                val alive = withContext(Dispatchers.IO) { Api.heartbeat(PING_TIMEOUT_MILLIS) }
                if (!alive) withTimeoutOrNull(RECONNECT_WAIT_MILLIS) { Api.authorized.first { it } }
            } finally {
                try {
                    if (!AppVisibility.visible.value && BackgroundConnection.shouldRun(app)) runCatching { schedule(app) }
                } finally {
                    runCatching { wakeLock.release() }
                    done()
                }
            }
        }
    }

    private fun pendingIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context.applicationContext,
        REQUEST_CODE,
        Intent(context.applicationContext, HeartbeatReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
}

class HeartbeatReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (AppVisibility.visible.value || !BackgroundConnection.shouldRun(context)) return
        val result = goAsync()
        Heartbeat.beat(context) { result.finish() }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED &&
            intent.action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            return
        }
        if (!BackgroundConnection.shouldRun(context)) return
        ConnectionService.start(context)
        Heartbeat.schedule(context)
    }
}
