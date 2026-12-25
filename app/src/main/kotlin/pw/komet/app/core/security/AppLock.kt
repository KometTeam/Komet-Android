package pw.komet.app.core.security

import android.os.SystemClock
import android.content.Context
import android.content.SharedPreferences
import androidx.compose.ui.geometry.Rect
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import pw.komet.app.core.coroutines.AppScope
import pw.komet.app.data.crypto.KeystoreSecretStorage

/**
 * The original's `AppLock`: the code that covers the whole app. It locks whenever the app
 * leaves the screen — except while a picker or the camera it started is in front
 * ([startExternal], the original's `external`) — and after [idleMinutes] without a touch.
 * Its preferences are read synchronously in [install], so a locked app is locked from its
 * very first frame.
 */
object AppLock {
    val IDLE_OPTIONS = listOf(0, 1, 5, 10, 15, 30)
    private const val IDLE_CHECK_MILLIS = 15_000L
    private const val EXTERNAL_LIMIT_MILLIS = 5 * 60_000L
    private const val KEY_ENABLED = "app_lock_enabled"
    private const val KEY_BIOMETRIC = "app_lock_biometric"
    private const val KEY_IDLE = "app_lock_idle_minutes"

    private lateinit var prefs: SharedPreferences
    lateinit var credential: PinCredential
        private set

    /** The archive's own code, the original's `ArchiveLock.instance`. */
    lateinit var archive: ArchiveLock
        private set

    private val _enabled = MutableStateFlow(false)
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()
    private val _biometric = MutableStateFlow(false)
    val biometric: StateFlow<Boolean> = _biometric.asStateFlow()
    private val _idleMinutes = MutableStateFlow(5)
    val idleMinutes: StateFlow<Int> = _idleMinutes.asStateFlow()
    private val _locked = MutableStateFlow(false)
    val locked: StateFlow<Boolean> = _locked.asStateFlow()
    private val _veiled = MutableStateFlow(false)

    /**
     * The app is being left with the passcode on: the chats are covered at once, while the
     * window still draws, so the frame the system keeps — and shows again for a moment on the
     * way back, before the lock screen is up — holds none of them. Lifted when the app comes
     * back without having locked, and on unlocking.
     */
    val veiled: StateFlow<Boolean> = _veiled.asStateFlow()

    @Volatile private var lastInteraction = System.currentTimeMillis()
    @Volatile private var externalPending = false
    @Volatile private var externalSince = 0L
    private var origin: Rect? = null
    private var idleJob: Job? = null

    fun install(context: Context) {
        prefs = context.getSharedPreferences("app_lock", Context.MODE_PRIVATE)
        credential = PinCredential(prefs, KeystoreSecretStorage, "app_lock")
        archive = ArchiveLock(prefs, KeystoreSecretStorage, CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate))
        val on = prefs.getBoolean(KEY_ENABLED, false) && credential.isStored()
        _enabled.value = on
        _biometric.value = on && prefs.getBoolean(KEY_BIOMETRIC, false)
        _idleMinutes.value = prefs.getInt(KEY_IDLE, 5)
        _locked.value = on
        syncIdleTimer()
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                val overstayed = externalPending && SystemClock.elapsedRealtime() - externalSince > EXTERNAL_LIMIT_MILLIS
                externalPending = false
                if (overstayed) lock()
                credential.refreshLockout()
                archive.onForeground()
            }

            override fun onStop(owner: LifecycleOwner) {
                archive.onBackground(externalPending)
                if (!externalPending) lock()
            }
        })
    }

    suspend fun setPin(pin: String) {
        credential.save(pin)
        prefs.edit().putBoolean(KEY_ENABLED, true).apply()
        _enabled.value = true
        noteInteraction()
        syncIdleTimer()
    }

    fun disable() {
        credential.clear()
        prefs.edit().putBoolean(KEY_ENABLED, false).putBoolean(KEY_BIOMETRIC, false).apply()
        _enabled.value = false
        _biometric.value = false
        _locked.value = false
        syncIdleTimer()
    }

    fun setBiometric(value: Boolean) {
        prefs.edit().putBoolean(KEY_BIOMETRIC, value).apply()
        _biometric.value = value
    }

    fun setIdleMinutes(minutes: Int) {
        prefs.edit().putInt(KEY_IDLE, minutes).apply()
        _idleMinutes.value = minutes
        noteInteraction()
        syncIdleTimer()
    }

    suspend fun unlockWithPin(pin: String): Boolean {
        val ok = credential.verify(pin)
        if (ok) unlock()
        return ok
    }

    suspend fun unlockWithBiometric(context: Context, title: String, cancel: String): Boolean {
        if (!_biometric.value) return false
        val ok = Biometrics.authenticate(context, title, cancel)
        if (ok) {
            credential.resetAttempts()
            unlock()
        }
        return ok
    }

    /** Locks now; [from] is where the padlock flies from on the lock screen. */
    fun lock(from: Rect? = null) {
        if (!_enabled.value || _locked.value) return
        origin = from
        _locked.value = true
    }

    /** The archive's code is on and has not been given; false before [install], as in a test. */
    fun archiveLocked(): Boolean = ::archive.isInitialized && archive.locked.value

    fun takeOrigin(): Rect? = origin.also { origin = null }

    fun unlock() {
        _locked.value = false
        _veiled.value = false
        noteInteraction()
    }

    /** The user is leaving the app (home, another task, the screen going off), not opening a picker. */
    fun leaving() {
        if (_enabled.value && !externalPending) _veiled.value = true
    }

    /** The app is in front again; a veil the lock did not follow is lifted. */
    fun returned() {
        if (!_locked.value) _veiled.value = false
    }

    /**
     * A picker or camera of the system is about to come up: leaving for it is not leaving — for
     * [EXTERNAL_LIMIT_MILLIS]. Coming back later than that locks: the picker could be left open
     * with Home, and the app then stayed unlocked for as long as nobody returned to it.
     */
    fun startExternal() {
        externalSince = SystemClock.elapsedRealtime()
        externalPending = true
    }

    /**
     * Asks for the passcode again, here and now, and answers once it has been given: changing or
     * turning off the passcode used to need only an unlocked app, so whoever was handed the phone
     * open could replace its owner's code.
     */
    suspend fun confirm() {
        if (!_enabled.value) return
        lock()
        _locked.first { !it }
    }

    /** The picker or camera never opened: leaving the app counts as leaving again. */
    fun externalFailed() {
        externalPending = false
    }

    fun noteInteraction() {
        lastInteraction = System.currentTimeMillis()
    }

    private fun syncIdleTimer() {
        idleJob?.cancel()
        idleJob = null
        if (!_enabled.value || _idleMinutes.value <= 0) return
        idleJob = AppScope.launch {
            while (isActive) {
                delay(IDLE_CHECK_MILLIS)
                if (_locked.value || externalPending) continue
                if (System.currentTimeMillis() - lastInteraction >= _idleMinutes.value * 60_000L) lock()
            }
        }
    }
}
