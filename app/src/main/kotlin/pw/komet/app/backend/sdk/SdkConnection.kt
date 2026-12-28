package pw.komet.app.backend.sdk

import android.content.Context
import java.io.File
import java.net.URLEncoder
import kolibri.sdk.KolibriClient
import kolibri.sdk.Profile
import kolibri.sdk.Session
import pw.komet.app.backend.DeviceIdentity
import pw.komet.app.backend.TokenStorage
import pw.komet.app.core.config.ProxySettings
import pw.komet.app.core.config.ProxyConfig
import pw.komet.app.core.config.ProxyType
import pw.komet.app.core.config.ServerConfig
import pw.komet.app.data.crypto.KeystoreSecretStorage

/**
 * Builds the one SDK client of this install and brings its session up ([SdkRuntime] holds it).
 *
 * "Skip the certificate check" of a custom server is not carried over, by the owner's decision:
 * it hands the token to anyone in the middle. A test server is trusted through its certificate.
 */
object SdkConnection {
    fun store(context: Context): SdkSessionStore =
        SdkSessionStore(File(context.applicationContext.filesDir, "sdk_session/active.bin"), KeystoreSecretStorage)

    suspend fun client(context: Context, store: SdkSessionStore): KolibriClient {
        val app = context.applicationContext
        val endpoint = ServerConfig.loadEndpoint(app)
        val proxy = ProxyConfig.load(app)
        return KolibriClient(
            host = endpoint.host,
            port = endpoint.port,
            profile = Profile.ANDROID_26_45_0,
            requestTimeoutMs = ServerConfig.requestTimeoutMillis,
            rawJson = true,
            proxy = proxyUrl(proxy),
            allowDirectCallMedia = proxy.isEnabled && proxy.directCalls,
            caCertificates = if (endpoint.trustMincifryCa) bundledRoots(app) else null,
            sessionStore = store,
        ).also {
            it.queueSendsWhileOffline(enabled = true)
            it.configureKeepalive(enabled = true, intervalMs = ServerConfig.pingIntervalSeconds * 1_000, interactive = true)
        }
    }

    /**
     * The saved session, else the one `:kolibri` signed in with, carried over without a code:
     * the same token, device id and instance id. The old token is dropped only once the SDK
     * holds its own. Null when there is neither, and a code must be asked for.
     */
    suspend fun restore(context: Context, client: KolibriClient, store: SdkSessionStore): Session? {
        val app = context.applicationContext
        if (store.isPresent()) return client.clientRestore().await()
        val old = TokenStorage.activeSession(app) ?: return null
        val session = client.clientImportSession(
            accountId = old.accountId,
            credential = old.token.toByteArray(),
            deviceId = DeviceIdentity.deviceId(app).toByteArray(),
            instanceId = DeviceIdentity.instanceId(app).toByteArray(),
        ).await()
        TokenStorage.clear(app)
        return session
    }

    /** `socks5://user:password@host:port` or `http://…`, user and password percent-encoded. */
    fun proxyUrl(settings: ProxySettings): String? {
        if (!settings.isEnabled) return null
        val scheme = if (settings.type == ProxyType.SOCKS5) "socks5" else "http"
        val credentials = if (settings.hasCredentials) {
            "${encode(settings.username!!)}:${encode(settings.password!!)}@"
        } else {
            ""
        }
        val host = settings.host.trim().let { if (':' in it && !it.startsWith("[")) "[$it]" else it }
        return "$scheme://$credentials$host:${settings.port}"
    }

    /** The certificates of the bundled roots, without the comments above each one. */
    fun pemBlocks(text: String): String =
        PEM.findAll(text).joinToString("\n") { it.value }

    private fun bundledRoots(context: Context): ByteArray =
        pemBlocks(context.assets.open("mincifry_ca.pem").use { it.readBytes().decodeToString() }).toByteArray()

    private fun encode(value: String) = URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    private val PEM = Regex("-----BEGIN CERTIFICATE-----[A-Za-z0-9+/=\\s]+-----END CERTIFICATE-----")
}
