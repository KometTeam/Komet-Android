package pw.komet.app.data.webapp

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import pw.komet.app.core.net.declaredLength
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URL
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.HttpsURLConnection
import kotlin.io.encoding.Base64

class MobileIdFailure(val reason: String) : Exception(reason)

internal fun interface MobileIdNetwork {
    fun open(url: URL): HttpURLConnection
}

internal fun interface MobileIdCellular {
    fun request(available: (MobileIdNetwork) -> Unit, unavailable: () -> Unit): () -> Unit
}

private class AndroidCellular(private val context: Context) : MobileIdCellular {
    override fun request(available: (MobileIdNetwork) -> Unit, unavailable: () -> Unit): () -> Unit {
        val manager = context.getSystemService(ConnectivityManager::class.java) ?: throw MobileIdFailure("no_cellular")
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        val callback = object : ConnectivityManager.NetworkCallback() {
            private var selected: Network? = null

            override fun onAvailable(network: Network) {
                if (selected != null) return
                selected = network
                available(MobileIdNetwork { url -> network.openConnection(url) as HttpsURLConnection })
            }

            override fun onUnavailable() = unavailable()

            override fun onLost(network: Network) {
                if (network == selected) unavailable()
            }
        }
        manager.requestNetwork(request, callback)
        return { manager.unregisterNetworkCallback(callback) }
    }
}

class AndroidMobileId internal constructor(
    private val cellular: MobileIdCellular,
    private val io: CoroutineDispatcher,
) {
    constructor(context: Context) : this(AndroidCellular(context.applicationContext), Dispatchers.IO)

    suspend fun verify(url: String): JsonObject {
        currentCoroutineContext().ensureActive()
        val start = try {
            https(URI(url))
        } catch (_: Exception) {
            throw MobileIdFailure("json_decode_error")
        }
        val available = CompletableDeferred<MobileIdNetwork>()
        try {
            return withTimeoutOrNull(TIMEOUT_MS.toLong()) {
                request(start, available)
            } ?: throw MobileIdFailure(if (available.isCompleted) "cancelled" else "no_cellular")
        } catch (error: CancellationException) {
            throw error
        } catch (error: MobileIdFailure) {
            throw error
        } catch (_: SocketTimeoutException) {
            throw MobileIdFailure("cancelled")
        } catch (_: Exception) {
            throw MobileIdFailure(if (available.isCompleted) "unknown" else "no_cellular")
        }
    }

    private suspend fun request(start: URL, available: CompletableDeferred<MobileIdNetwork>): JsonObject = withContext(io) {
        val lost = CompletableDeferred<Unit>()
        val active = AtomicReference<HttpURLConnection>()
        val unregister = cellular.request({ available.complete(it) }, { lost.complete(Unit) })
        try {
            val response = async {
                try {
                    get(available.await(), start, active)
                } catch (error: Exception) {
                    currentCoroutineContext().ensureActive()
                    throw error
                }
            }
            select {
                lost.onAwait {
                    response.cancel()
                    throw MobileIdFailure("no_cellular")
                }
                response.onAwait { it }
            }
        } finally {
            runCatching { active.getAndSet(null)?.disconnect() }
            runCatching { unregister() }
        }
    }

    private suspend fun get(
        network: MobileIdNetwork,
        start: URL,
        active: AtomicReference<HttpURLConnection>,
    ): JsonObject {
        var target = start
        repeat(MAX_REDIRECTS + 1) { redirects ->
            currentCoroutineContext().ensureActive()
            val connection = network.open(target)
            active.set(connection)
            try {
                currentCoroutineContext().ensureActive()
                connection.requestMethod = "GET"
                connection.instanceFollowRedirects = false
                connection.useCaches = false
                connection.connectTimeout = TIMEOUT_MS
                connection.readTimeout = TIMEOUT_MS
                val status = connection.responseCode
                currentCoroutineContext().ensureActive()
                check(status in 100..599)
                val location = when (status) {
                    301, 302, 303, 307, 308 -> connection.getHeaderField("Location")
                    else -> null
                }
                if (location == null) return response(connection, status)
                check(redirects < MAX_REDIRECTS)
                target = https(URL(target, location).toURI())
            } finally {
                if (active.compareAndSet(connection, null)) connection.disconnect()
            }
        }
        throw MobileIdFailure("unknown")
    }

    private suspend fun response(connection: HttpURLConnection, status: Int): JsonObject {
        check(connection.declaredLength <= MAX_BYTES)
        val stream = if (status >= 400) connection.errorStream else connection.inputStream
        val data = stream?.use { readBody(it) }.orEmpty()
        return buildJsonObject {
            put("statusCode", status)
            put("headers", buildJsonObject {
                for ((name, values) in connection.headerFields) {
                    if (name != null) put(name, values.joinToString(", "))
                }
            })
            put("data", data)
        }
    }

    private suspend fun readBody(input: InputStream): String {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        while (true) {
            currentCoroutineContext().ensureActive()
            val read = input.read(buffer, 0, minOf(buffer.size, MAX_BYTES + 1 - output.size()))
            if (read < 0) break
            check(output.size() + read <= MAX_BYTES)
            output.write(buffer, 0, read)
        }
        return Base64.encode(output.toByteArray())
    }

    private fun https(uri: URI): URL {
        require(uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrEmpty())
        require(uri.rawUserInfo == null && (uri.port == -1 || uri.port in 1..65535))
        return uri.toURL()
    }

    private companion object {
        const val TIMEOUT_MS = 15_000
        const val MAX_REDIRECTS = 5
        const val MAX_BYTES = 1024 * 1024
    }
}
