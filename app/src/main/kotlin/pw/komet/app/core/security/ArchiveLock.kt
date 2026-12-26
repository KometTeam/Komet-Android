package pw.komet.app.core.security

import android.os.SystemClock
import android.content.SharedPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import pw.komet.app.data.crypto.SecretStorage

/**
 * The original's `ArchiveLock`: a code of its own in front of the archive. While a screen of
 * the archive is open it is held ([retain]/[release]); once nothing holds it — or the app goes
 * to the background with it open — a countdown of [relockMinutes] starts, and when it runs out
 * the archive locks again. Coming back before that stops the countdown.
 */
class ArchiveLock(
    private val prefs: SharedPreferences,
    secrets: SecretStorage,
    private val scope: CoroutineScope,
    private val now: () -> Long = SystemClock::elapsedRealtime,
) {
    val credential = PinCredential(prefs, secrets, "archive_lock", now)

    private val _enabled = MutableStateFlow(prefs.getBoolean(KEY_ENABLED, false) && credential.isStored())
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()
    private val _relockMinutes = MutableStateFlow(prefs.getInt(KEY_RELOCK, DEFAULT_RELOCK_MINUTES))
    val relockMinutes: StateFlow<Int> = _relockMinutes.asStateFlow()
    private val _locked = MutableStateFlow(_enabled.value)
    val locked: StateFlow<Boolean> = _locked.asStateFlow()

    private var holders = 0
    private var handedOver = false
    private var idleSince: Long? = null
    private var relockJob: Job? = null

    suspend fun setPin(pin: String) {
        credential.save(pin)
        prefs.edit().putBoolean(KEY_ENABLED, true).apply()
        _enabled.value = true
        if (holders == 0) lockNow()
    }

    fun disable() {
        credential.clear()
        prefs.edit().putBoolean(KEY_ENABLED, false).apply()
        _enabled.value = false
        stopIdle()
        _locked.value = false
    }

    fun setRelockMinutes(minutes: Int) {
        _relockMinutes.value = minutes
        prefs.edit().putInt(KEY_RELOCK, minutes).apply()
        scheduleRelock()
    }

    suspend fun unlock(pin: String): Boolean {
        if (!credential.verify(pin)) return false
        _locked.value = false
        if (holders == 0) startIdle()
        return true
    }

    fun expireIfDue() = relockIfExpired()

    fun retain() {
        if (handedOver) handedOver = false else holders++
        stopIdle()
    }

    /**
     * Keeps the archive held from the gate to the screen it opens: the gate lets go in the same
     * frame the screen takes hold, and with "lock at once" that gap locked the archive again
     * before the screen was up — the code was taken and the archive closed straight away.
     * The next [retain] takes this hold over.
     */
    fun handOver() {
        if (handedOver) return
        holders++
        handedOver = true
        stopIdle()
    }

    fun release() {
        if (holders == 0) return
        holders--
        if (holders == 0) startIdle()
    }

    fun onBackground(external: Boolean) {
        if (holders > 0 && !external) startIdle()
    }

    fun onForeground() {
        credential.refreshLockout()
        relockIfExpired()
        if (holders > 0) stopIdle()
    }

    private fun startIdle() {
        if (!_enabled.value || _locked.value) return
        if (idleSince == null) idleSince = now()
        scheduleRelock()
    }

    private fun stopIdle() {
        idleSince = null
        relockJob?.cancel()
        relockJob = null
    }

    private fun scheduleRelock() {
        relockJob?.cancel()
        relockJob = null
        val since = idleSince ?: return
        val left = since + _relockMinutes.value * 60_000L - now()
        if (left <= 0) {
            lockNow()
            return
        }
        relockJob = scope.launch {
            delay(left)
            relockIfExpired()
        }
    }

    private fun relockIfExpired() {
        val since = idleSince ?: return
        if (now() < since + _relockMinutes.value * 60_000L) {
            scheduleRelock()
            return
        }
        lockNow()
    }

    private fun lockNow() {
        stopIdle()
        if (_enabled.value) _locked.value = true
    }

    companion object {
        val RELOCK_OPTIONS = listOf(0, 1, 5, 15, 30, 60)
        private const val DEFAULT_RELOCK_MINUTES = 5
        private const val KEY_ENABLED = "archive_lock_enabled"
        private const val KEY_RELOCK = "archive_lock_relock_minutes"
    }
}
