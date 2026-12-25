package pw.komet.app.backend

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Whether the device has any network that reaches the internet. Registered once per process on
 * first use and never released — the answer is wanted for as long as the app runs.
 */
object NetworkMonitor {
    private val networks = mutableSetOf<Network>()
    private val _available = MutableStateFlow(true)
    private var registered = false

    @Synchronized
    fun available(context: Context): StateFlow<Boolean> {
        if (!registered) {
            registered = true
            register(context.applicationContext)
        }
        return _available.asStateFlow()
    }

    private fun register(context: Context) {
        val manager = context.getSystemService(ConnectivityManager::class.java) ?: return
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        _available.value = manager.activeNetwork
            ?.let { manager.getNetworkCapabilities(it) }
            ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
        runCatching {
            manager.registerNetworkCallback(request, object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) = update { networks.add(network) }
                override fun onLost(network: Network) = update { networks.remove(network) }
            })
        }
    }

    private fun update(change: () -> Unit) {
        synchronized(networks) {
            change()
            _available.value = networks.isNotEmpty()
        }
    }
}
