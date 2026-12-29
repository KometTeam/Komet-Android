package pw.komet.app.core.calls

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import pw.komet.app.R
import pw.komet.app.frontend.calls.call.CallActivity

/**
 * A call's two notifications: the incoming one, a CallStyle with Decline and Accept that takes the
 * whole screen when the device is locked, and the ongoing one the [CallService] stands on.
 */
object CallNotifications {
    const val INCOMING_ID = 7_301
    const val ONGOING_ID = 7_302
    private const val INCOMING_CHANNEL = "calls_incoming"
    private const val ONGOING_CHANNEL = "calls_ongoing"

    fun showIncoming(context: Context, state: CallState, name: String) {
        ensureChannels(context)
        val notification = NotificationCompat.Builder(context, INCOMING_CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(name)
            .setContentText(context.getString(if (state.video) R.string.call_incoming_video else R.string.call_incoming))
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setOngoing(true)
            .setAutoCancel(false)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(screen(context, answer = false))
            .setFullScreenIntent(screen(context, answer = false), true)
            .setStyle(NotificationCompat.CallStyle.forIncomingCall(person(name), action(context, ACTION_DECLINE), screen(context, answer = true)).setIsVideo(state.video))
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(INCOMING_ID, notification) }
    }

    fun cancelIncoming(context: Context) = NotificationManagerCompat.from(context).cancel(INCOMING_ID)

    fun ongoing(context: Context, state: CallState?, name: String): Notification {
        ensureChannels(context)
        val text = when (state?.phase) {
            CallPhase.Active -> null
            CallPhase.Ended -> context.getString(R.string.call_status_ended)
            CallPhase.Connecting -> context.getString(R.string.call_status_connecting)
            else -> context.getString(R.string.call_status_ringing)
        }
        val builder = NotificationCompat.Builder(context, ONGOING_CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(name)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setOngoing(true)
            .setSilent(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(screen(context, answer = false))
        if (state?.live == true) {
            builder.setStyle(NotificationCompat.CallStyle.forOngoingCall(person(name), action(context, ACTION_HANG_UP)).setIsVideo(state.videoRoute))
        }
        if (text != null) builder.setContentText(text)
        state?.connectedAt?.let { connected ->
            builder.setUsesChronometer(true).setShowWhen(true)
                .setWhen(System.currentTimeMillis() - (SystemClock.elapsedRealtime() - connected))
        }
        return builder.build()
    }

    fun updateOngoing(context: Context, state: CallState, name: String) {
        if (!state.live) return
        runCatching { NotificationManagerCompat.from(context).notify(ONGOING_ID, ongoing(context, state, name)) }
    }

    private fun person(name: String) = Person.Builder().setName(name).setImportant(true).build()

    private fun screen(context: Context, answer: Boolean): PendingIntent = PendingIntent.getActivity(
        context,
        if (answer) 1 else 0,
        Intent(context, CallActivity::class.java)
            .setAction(if (answer) CallActivity.ACTION_ANSWER else CallActivity.ACTION_SHOW)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun action(context: Context, action: String): PendingIntent = PendingIntent.getBroadcast(
        context,
        action.hashCode(),
        Intent(context, CallActionReceiver::class.java).setAction(action),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(INCOMING_CHANNEL) == null) {
            manager.createNotificationChannel(
                NotificationChannel(INCOMING_CHANNEL, context.getString(R.string.call_channel_incoming), NotificationManager.IMPORTANCE_HIGH).apply {
                    setSound(null, null)
                    enableVibration(false)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                },
            )
        }
        if (manager.getNotificationChannel(ONGOING_CHANNEL) == null) {
            manager.createNotificationChannel(
                NotificationChannel(ONGOING_CHANNEL, context.getString(R.string.call_channel_ongoing), NotificationManager.IMPORTANCE_LOW).apply {
                    setSound(null, null)
                    enableVibration(false)
                    setShowBadge(false)
                },
            )
        }
    }

    const val ACTION_DECLINE = "pw.komet.app.call.DECLINE"
    const val ACTION_HANG_UP = "pw.komet.app.call.HANG_UP"
}

class CallActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            CallNotifications.ACTION_DECLINE -> CallManager.decline()
            CallNotifications.ACTION_HANG_UP -> CallManager.hangUp()
        }
    }
}
