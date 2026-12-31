package pw.komet.app.backend.sdk

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class SdkClientSlot<T : Any> {
    private val lock = Mutex()

    @Volatile
    var current: T? = null
        private set

    suspend fun acquire(create: suspend () -> T, ready: (T) -> Unit = {}): T = lock.withLock {
        val client = current ?: create().also { current = it }
        ready(client)
        client
    }

    suspend fun teardown(close: suspend (T?) -> Unit) = lock.withLock {
        val previous = current
        current = null
        close(previous)
    }
}
