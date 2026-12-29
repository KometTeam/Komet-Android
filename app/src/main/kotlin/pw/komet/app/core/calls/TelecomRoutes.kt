package pw.komet.app.core.calls

import androidx.annotation.RequiresApi
import androidx.core.telecom.CallControlScope
import androidx.core.telecom.CallEndpointCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

@RequiresApi(26)
internal fun telecomRoute(type: Int): AudioRoute? = when (type) {
    CallEndpointCompat.TYPE_EARPIECE -> AudioRoute.Earpiece
    CallEndpointCompat.TYPE_SPEAKER -> AudioRoute.Speaker
    CallEndpointCompat.TYPE_BLUETOOTH -> AudioRoute.Bluetooth
    CallEndpointCompat.TYPE_WIRED_HEADSET -> AudioRoute.Headset
    else -> null
}

internal class TelecomRoutePreference(speaker: Boolean, private val request: (AudioRoute) -> Unit) {
    private var speakerPreferred = speaker
    private var defaultPending = speaker
    private var chosen: AudioRoute? = null
    private var current: AudioRoute? = null
    private var available = emptyList<AudioRoute>()
    private var enabled = false
    private val headsetConnected: Boolean
        get() = current == AudioRoute.Bluetooth || current == AudioRoute.Headset ||
            AudioRoute.Bluetooth in available || AudioRoute.Headset in available
    private val preferred: AudioRoute
        get() = if (speakerPreferred) AudioRoute.Speaker else AudioRoute.Earpiece

    fun select(route: AudioRoute, byUser: Boolean) {
        if (!enabled || route !in available) return
        if (byUser) chosen = route
        if (route != current) request(route)
    }

    fun videoChanged(enabled: Boolean) {
        if (speakerPreferred == enabled) return
        speakerPreferred = enabled
        defaultPending = true
        applyDefault()
    }

    fun endpoints(route: AudioRoute?, routes: List<AudioRoute>, enabled: Boolean = true) {
        current = route
        available = routes
        this.enabled = enabled
        if (!enabled) return
        chosen = chosen?.takeIf { it in routes }
        applyDefault()
    }

    fun stillWanted(route: AudioRoute): Boolean {
        if (!enabled || route == current || route !in available) return false
        return chosen?.let { it == route } ?: (current != null && !headsetConnected && route == preferred)
    }

    private fun applyDefault() {
        if (!enabled) return
        if (headsetConnected) {
            defaultPending = speakerPreferred
            return
        }
        if (!defaultPending || chosen != null || current == null) return
        if (preferred !in available) return
        defaultPending = false
        select(preferred, byUser = false)
    }
}

internal class TelecomRoutes(speaker: Boolean, val job: Job) {
    private val requests = Channel<AudioRoute>(Channel.CONFLATED)
    private val preference = TelecomRoutePreference(speaker) { requests.trySend(it) }

    @Synchronized
    fun select(route: AudioRoute, byUser: Boolean) = preference.select(route, byUser)

    @Synchronized
    fun videoChanged(enabled: Boolean) = preference.videoChanged(enabled)

    @RequiresApi(26)
    suspend fun follow(
        scope: CallControlScope,
        enabled: Flow<Boolean>,
        publish: (AudioRoute?, List<AudioRoute>) -> Unit,
    ) = coroutineScope {
        var devices = emptyList<CallEndpointCompat>()
        val changes = launch {
            for (route in requests) {
                val endpoint = synchronized(this@TelecomRoutes) {
                    if (!preference.stillWanted(route)) return@synchronized null
                    devices.firstOrNull { telecomRoute(it.type) == route }
                } ?: continue
                try {
                    scope.requestEndpointChange(endpoint)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: RuntimeException) {
                    continue
                }
            }
        }
        try {
            combine(scope.currentCallEndpoint, scope.availableEndpoints, enabled, ::Triple).collect { (current, endpoints, active) ->
                val route = telecomRoute(current.type)
                val routes = endpoints.mapNotNull { telecomRoute(it.type) }.distinct()
                synchronized(this@TelecomRoutes) {
                    devices = endpoints
                    preference.endpoints(route, routes, active)
                }
                publish(route, routes)
            }
        } finally {
            changes.cancel()
        }
    }
}
