package pw.komet.app.core.coroutines

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineName

private const val LOG_TAG = "Komet"

/**
 * What a background coroutine could not handle is logged, not thrown at the process: the
 * long-lived scopes had no handler, so one failed database write or one row a parser choked on
 * — replayed from the store on the next start — closed the app, every time.
 */
val LoggedFailures = CoroutineExceptionHandler { context, error ->
    report("uncaught in ${context[CoroutineName]?.name ?: "a coroutine"}", error)
}

/**
 * One event of a stream that must go on: a failure in [block] is logged and answered with null,
 * so a push the app cannot take does not end the collector that reads every push after it.
 */
suspend inline fun <T> surviving(what: String, block: () -> T): T? = try {
    block()
} catch (error: CancellationException) {
    throw error
} catch (error: Exception) {
    report(what, error)
    null
}

fun report(what: String, error: Throwable) {
    runCatching { Log.e(LOG_TAG, what, error) }
}
