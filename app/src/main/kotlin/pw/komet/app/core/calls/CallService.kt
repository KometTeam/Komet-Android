package pw.komet.app.core.calls

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat

/**
 * Keeps the process and its microphone alive while a call is up (`phoneCall|microphone`), on the
 * ongoing call notification. Started from the call screen or the chat, which are in front, as a
 * microphone service must be.
 */
class CallService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    private var foreground = false

    override fun onCreate() {
        super.onCreate()
        running = this
    }

    override fun onDestroy() {
        if (running === this) running = null
        super.onDestroy()
    }

    private fun finish() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /**
     * Every start goes to the foreground first, a stop included: a service started with
     * `startForegroundService` and stopped before `startForeground` kills the process — a call
     * the server refused at once ended before the service's first command ran.
     */
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notification = CallNotifications.ongoing(this, CallManager.state.value, CallManager.peerName(this))
        val types = if (Build.VERSION.SDK_INT >= 30) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        } else if (Build.VERSION.SDK_INT >= 29) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL
        } else {
            0
        }
        runCatching { ServiceCompat.startForeground(this, CallNotifications.ONGOING_ID, notification, types) }
            .onFailure { Log.w(TAG, "startForeground failed: ${it.message}") }
        foreground = true
        if (intent?.action == ACTION_STOP || CallManager.state.value?.live != true) finish()
        return START_NOT_STICKY
    }

    companion object {
        private const val TAG = "CallService"
        private const val ACTION_STOP = "pw.komet.app.call.STOP"

        @Volatile
        private var running: CallService? = null

        fun start(context: Context) {
            runCatching { ContextCompat.startForegroundService(context, Intent(context, CallService::class.java)) }
                .onFailure { Log.w(TAG, "start failed: ${it.message}") }
        }

        fun stop(context: Context) {
            running?.takeIf { it.foreground }?.let { return it.finish() }
            runCatching { context.startService(Intent(context, CallService::class.java).setAction(ACTION_STOP)) }
        }
    }
}
