package pw.komet.app.core.work

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import pw.komet.app.R
import pw.komet.app.backend.session.SessionManager
import pw.komet.app.backend.session.SessionPhase

/**
 * Keeps the outbox going while the app is in the background or not running at all. The work
 * itself stays with `OutboxRepository` — the worker only brings the session up, keeps the
 * process alive until nothing waits, and, while files are going up, does so as a foreground
 * service so a long video is not cut off when the app leaves the screen. WorkManager runs it
 * again once there is a network, after the process was killed and after a reboot.
 *
 * The original has nothing like it: its uploads die with the app.
 */
class OutboxWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        SessionManager.start(applicationContext)
        val phase = withTimeoutOrNull(SIGN_IN_TIMEOUT_MILLIS) {
            SessionManager.phase.first { it !is SessionPhase.Starting }
        } ?: return Result.retry()
        val session = (phase as? SessionPhase.SignedIn)?.account ?: return Result.success()

        if (session.outbox.hasWaitingFiles()) holdForeground()
        val drained = withTimeoutOrNull(RUN_LIMIT_MILLIS) {
            while (true) {
                session.outbox.observeWaiting().first { it == 0 }
                delay(SETTLE_MILLIS)
                if (session.outbox.observeWaiting().first() == 0) break
            }
        }
        return if (drained != null) Result.success() else Result.retry()
    }

    override suspend fun getForegroundInfo(): ForegroundInfo = foregroundInfo(applicationContext)

    private suspend fun holdForeground() {
        try {
            setForeground(foregroundInfo(applicationContext))
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
        }
    }

    companion object {
        private const val WORK_NAME = "outbox"
        private const val CHANNEL_ID = "outbox"
        private const val NOTIFICATION_ID = 0x0b0c
        private const val SIGN_IN_TIMEOUT_MILLIS = 60_000L
        private const val RUN_LIMIT_MILLIS = 30 * 60_000L
        private const val SETTLE_MILLIS = 1_500L

        /** Idempotent: a running worker already waits for whatever was queued after it started. */
        fun schedule(context: Context) {
            val request = OneTimeWorkRequestBuilder<OutboxWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .build()
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.KEEP, request)
        }

        /** A signed-out account's queue is gone with its rows; nothing is left to keep the process for. */
        fun cancel(context: Context) {
            WorkManager.getInstance(context.applicationContext).cancelUniqueWork(WORK_NAME)
        }

        private fun foregroundInfo(context: Context): ForegroundInfo {
            val manager = context.getSystemService(NotificationManager::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                manager.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_ID,
                        context.getString(R.string.outbox_channel_name),
                        NotificationManager.IMPORTANCE_LOW,
                    ),
                )
            }
            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_upload)
                .setContentTitle(context.getString(R.string.outbox_notification_title))
                .setProgress(0, 0, true)
                .setOngoing(true)
                .setSilent(true)
                .build()
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            } else {
                ForegroundInfo(NOTIFICATION_ID, notification)
            }
        }
    }
}
