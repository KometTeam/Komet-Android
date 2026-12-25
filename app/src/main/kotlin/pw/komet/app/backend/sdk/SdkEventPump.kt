package pw.komet.app.backend.sdk

import kolibri.sdk.KolibriEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import pw.komet.app.backend.Api
import pw.komet.app.backend.protocol.ServerPush
import pw.komet.app.core.coroutines.surviving

/**
 * Reads the client's events for as long as [scope] lives: pushes go to [Api.pushes], where every
 * repository reads them, and the rest is handed to whoever runs the session.
 */
object SdkEventPump {
    fun start(
        scope: CoroutineScope,
        events: Flow<KolibriEvent>,
        deliver: suspend (ServerPush) -> Unit = Api::deliver,
        onSignal: suspend (SdkSignal) -> Unit,
    ): Job = scope.launch {
        val reader = SdkEvents()
        events.collect { event ->
            surviving("sdk event ${event.kind}") {
                when (val signal = reader.read(event)) {
                    null -> Unit
                    is SdkSignal.Push -> deliver(signal.push)
                    else -> onSignal(signal)
                }
            }
        }
    }
}
