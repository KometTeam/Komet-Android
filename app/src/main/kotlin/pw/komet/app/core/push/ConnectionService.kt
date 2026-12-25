package pw.komet.app.core.push

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import pw.komet.app.KometActivity
import pw.komet.app.R
import pw.komet.app.backend.Api
import pw.komet.app.backend.session.ConnectionStatus
import pw.komet.app.backend.session.SessionManager
import pw.komet.app.backend.session.SessionPhase
import pw.komet.app.backend.session.connectionStatus

/**
 * The original's `FkmService`: a foreground service whose only job is to keep the process —
 * and with it the one connection the app already has — alive while no screen is open. It
 * opens nothing of its own and runs nothing periodic; its notification is rebuilt only when
 * the connection goes up or down, and not on every flicker.
 *
 * `specialUse`, as in the original: `dataSync` is capped at six hours a day from Android 15.
 */
class ConnectionService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var inForeground = false
    private val reconnectLock by lazy { ReconnectLock(this) }

    /**
     * Keeps the CPU up while a dropped connection is being restored in the background — the
     * close that woke the device would otherwise be followed by sleep mid-handshake, and the
     * reconnect would wait for the next alarm. Released once LOGIN answers, or after 30 s.
     */
    private class ReconnectLock(context: Context) {
        private val lock = context.getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "komet:reconnect")
            .apply { setReferenceCounted(false) }

        fun hold() = lock.acquire(RECONNECT_HOLD_MILLIS)

        fun release() {
            if (lock.isHeld) lock.release()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    @OptIn(FlowPreview::class)
    override fun onCreate() {
        super.onCreate()
        SessionManager.start(applicationContext)
        scope.launch {
            connectionStatus(applicationContext)
                .map { it == ConnectionStatus.Connected }
                .distinctUntilChanged()
                .debounce(STATUS_SETTLE_MILLIS)
                .collect { connected -> show(connected) }
        }
        scope.launch {
            Api.authorized.collect { authorized ->
                if (authorized) reconnectLock.release() else if (!AppVisibility.visible.value) reconnectLock.hold()
            }
        }
        scope.launch {
            SessionManager.phase.collect { phase ->
                if (phase is SessionPhase.SignedOut) stopSelf()
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!inForeground) show(connected = false)
        if (!BackgroundConnection.isEnabled(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onDestroy() {
        reconnectLock.release()
        scope.cancel()
        if (inForeground) ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        inForeground = false
        super.onDestroy()
    }

    private fun show(connected: Boolean) {
        val notification = buildNotification(this, connected)
        if (inForeground) {
            getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification)
            return
        }
        try {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                } else {
                    0
                },
            )
            inForeground = true
        } catch (error: Exception) {
            Log.w(TAG, "startForeground failed: ${error.message}")
            stopSelf()
        }
    }

    companion object {
        private const val TAG = "ConnectionService"
        private const val CHANNEL_ID = "komet_fkm"
        private const val NOTIFICATION_ID = 424244
        private const val STATUS_SETTLE_MILLIS = 1_500L
        private const val RECONNECT_HOLD_MILLIS = 30_000L

        fun start(context: Context) {
            val app = context.applicationContext
            if (!BackgroundConnection.isEnabled(app)) return
            try {
                androidx.core.content.ContextCompat.startForegroundService(
                    app,
                    Intent(app, ConnectionService::class.java),
                )
            } catch (error: Exception) {
                Log.w(TAG, "service start failed: ${error.message}")
            }
        }

        fun stop(context: Context) {
            val app = context.applicationContext
            app.stopService(Intent(app, ConnectionService::class.java))
        }

        private fun buildNotification(context: Context, connected: Boolean): Notification {
            ensureChannel(context)
            val status = context.getString(
                if (connected) R.string.fkm_status_active else R.string.fkm_status_inactive,
            )
            val title = context.getString(R.string.fkm_title)
            val open = PendingIntent.getActivity(
                context,
                0,
                channelSettingsIntent(context),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val disable = PendingIntent.getBroadcast(
                context,
                1,
                Intent(context, DisableReceiver::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            return NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(title)
                .setContentText(status)
                .setStyle(
                    NotificationCompat.BigTextStyle()
                        .setBigContentTitle(title)
                        .bigText("$status\n\n${context.getString(R.string.fkm_explain)}"),
                )
                .setContentIntent(open)
                .addAction(0, context.getString(R.string.fkm_disable), disable)
                .setOngoing(true)
                .setSilent(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setCategory(NotificationCompat.CATEGORY_SERVICE)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setVisibility(NotificationCompat.VISIBILITY_SECRET)
                .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_DEFERRED)
                .build()
        }

        /**
         * A tap leads to the system page of this notification's own category, where it can be
         * switched off — the service keeps running without it. Deviation from the original,
         * whose tap opens the app. Below Android 8 there are no categories, so the app opens.
         */
        private fun channelSettingsIntent(context: Context): Intent =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    .putExtra(Settings.EXTRA_CHANNEL_ID, CHANNEL_ID)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            } else {
                Intent(context, KometActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }

        private fun ensureChannel(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val manager = context.getSystemService(NotificationManager::class.java)
            if (manager.getNotificationChannel(CHANNEL_ID) != null) return
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    context.getString(R.string.fkm_channel_name),
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = context.getString(R.string.fkm_channel_description)
                    setShowBadge(false)
                    setSound(null, null)
                    enableVibration(false)
                    enableLights(false)
                },
            )
        }
    }

    class DisableReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            BackgroundConnection.setEnabled(context, false)
        }
    }
}
