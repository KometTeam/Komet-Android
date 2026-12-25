package pw.komet.app.core.security

import android.content.SharedPreferences
import android.os.SystemClock
import android.util.Base64
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import pw.komet.app.data.crypto.SecretStorage

/**
 * The original's `PinCredential`: a four-digit code kept as `v1:<salt>:<digest>` (one block of
 * PBKDF2-HMAC-SHA256, 20 000 rounds, 16-byte salt), five tries and then five minutes of
 * lockout. The digest is wrapped by [secrets] before it is stored, as the original keeps it in
 * secure storage; the count of failures and the lockout are plain preferences.
 *
 * The lockout is counted on [elapsed], the time since boot, which the settings cannot move:
 * kept as a wall-clock end alone, setting the clock five minutes on ended it at once. What is
 * stored is how much is left and the boot time it was left at; a restart of the process goes on
 * from there, and a reboot (the boot clock starts over, below what was stored) or a clock set
 * back begins the wait again in full rather than forgive it. [blockedUntil] stays a wall-clock
 * time, for the countdown on screen.
 */
class PinCredential(
    private val prefs: SharedPreferences,
    private val secrets: SecretStorage,
    prefix: String,
    private val now: () -> Long = System::currentTimeMillis,
    private val elapsed: () -> Long = SystemClock::elapsedRealtime,
) {
    private val keyPin = "${prefix}_pin"
    private val keyFailed = "${prefix}_failed"
    private val keyBlockedUntil = "${prefix}_blocked_until"
    private val keyBlockedLeft = "${prefix}_blocked_left"
    private val keyBlockedAt = "${prefix}_blocked_at"

    private var endsAtElapsed: Long? = restoreLockout()
    private val _blockedUntil = MutableStateFlow(endsAtElapsed?.let { now() + (it - elapsed()) })
    val blockedUntil: StateFlow<Long?> = _blockedUntil.asStateFlow()
    private var failed = prefs.getInt(keyFailed, 0)

    val attemptsLeft: Int get() = MAX_ATTEMPTS - failed

    init {
        refreshLockout()
    }

    fun isStored(): Boolean = prefs.contains(keyPin)

    suspend fun save(pin: String) {
        val hashed = withContext(Dispatchers.Default) { hash(pin) }
        prefs.edit().putString(keyPin, secrets.wrap(hashed)).apply()
        resetAttempts()
    }

    fun clear() {
        prefs.edit().remove(keyPin).apply()
        resetAttempts()
    }

    suspend fun matches(pin: String): Boolean {
        val stored = prefs.getString(keyPin, null)?.let(secrets::unwrap) ?: return false
        return withContext(Dispatchers.Default) { matches(pin, stored) }
    }

    /**
     * A try that counts: a miss brings the lockout closer, a hit forgets the misses. The try is
     * written down, at once, before the code is checked — written after, a process killed in
     * between had its guess for free.
     */
    suspend fun verify(pin: String): Boolean {
        refreshLockout()
        if (_blockedUntil.value != null) return false
        val attempt = failed + 1
        prefs.edit().putInt(keyFailed, attempt).commit()
        if (matches(pin)) {
            resetAttempts()
            return true
        }
        failed = attempt
        if (failed >= MAX_ATTEMPTS) {
            failed = 0
            block(LOCKOUT_MILLIS)
            prefs.edit().putInt(keyFailed, 0).apply()
        }
        return false
    }

    fun refreshLockout() {
        val end = endsAtElapsed ?: return
        val left = end - elapsed()
        if (left <= 0L) {
            endsAtElapsed = null
            _blockedUntil.value = null
            prefs.edit().remove(keyBlockedUntil).remove(keyBlockedLeft).remove(keyBlockedAt).apply()
            return
        }
        val until = now() + left
        if (kotlin.math.abs(until - (_blockedUntil.value ?: 0L)) > CLOCK_DRIFT_MILLIS) _blockedUntil.value = until
        prefs.edit().putLong(keyBlockedLeft, left).putLong(keyBlockedAt, elapsed()).apply()
    }

    private fun block(left: Long) {
        val at = elapsed()
        endsAtElapsed = at + left
        _blockedUntil.value = now() + left
        prefs.edit()
            .putLong(keyBlockedUntil, now() + left)
            .putLong(keyBlockedLeft, left)
            .putLong(keyBlockedAt, at)
            .apply()
    }

    /**
     * The lockout a previous process left, as an end on the boot clock. One stored before the
     * boot clock was kept (only a wall-clock end) or before a reboot starts over in full.
     */
    private fun restoreLockout(): Long? {
        if (!prefs.contains(keyBlockedUntil)) return null
        val left = prefs.getLong(keyBlockedLeft, 0L)
        val at = prefs.getLong(keyBlockedAt, -1L)
        val current = elapsed()
        val remaining = if (left <= 0L || at < 0L || current < at) LOCKOUT_MILLIS else left - (current - at)
        if (remaining <= 0L) {
            prefs.edit().remove(keyBlockedUntil).remove(keyBlockedLeft).remove(keyBlockedAt).apply()
            return null
        }
        prefs.edit().putLong(keyBlockedLeft, remaining).putLong(keyBlockedAt, current).apply()
        return current + remaining
    }

    fun resetAttempts() {
        failed = 0
        endsAtElapsed = null
        _blockedUntil.value = null
        prefs.edit().remove(keyFailed).remove(keyBlockedUntil).remove(keyBlockedLeft).remove(keyBlockedAt).apply()
    }

    companion object {
        const val LENGTH = 4
        const val MAX_ATTEMPTS = 5
        const val LOCKOUT_MILLIS = 5 * 60_000L
        private const val CLOCK_DRIFT_MILLIS = 1_000L
        private const val ITERATIONS = 20_000
        private val random = SecureRandom()

        internal fun hash(pin: String): String {
            val salt = ByteArray(16).also(random::nextBytes)
            return "v1:${encode(salt)}:${encode(derive(pin, salt))}"
        }

        internal fun matches(pin: String, stored: String): Boolean {
            val parts = stored.split(':')
            if (parts.size != 3 || parts[0] != "v1") return false
            val salt = runCatching { Base64.decode(parts[1], Base64.NO_WRAP) }.getOrNull() ?: return false
            val expected = runCatching { Base64.decode(parts[2], Base64.NO_WRAP) }.getOrNull() ?: return false
            return MessageDigest.isEqual(derive(pin, salt), expected)
        }

        private fun derive(pin: String, salt: ByteArray): ByteArray {
            val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(pin.toByteArray(), "HmacSHA256")) }
            var block = mac.doFinal(salt + byteArrayOf(0, 0, 0, 1))
            val result = block.copyOf()
            repeat(ITERATIONS - 1) {
                block = mac.doFinal(block)
                for (i in result.indices) result[i] = (result[i].toInt() xor block[i].toInt()).toByte()
            }
            return result
        }

        private fun encode(bytes: ByteArray) = Base64.encodeToString(bytes, Base64.NO_WRAP)
    }
}
