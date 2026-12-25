package pw.komet.app.core.config

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.first
import pw.komet.app.core.storage.settingsDataStore

data class ServerEndpoint(
    val host: String,
    val port: Int,
    val trustMincifryCa: Boolean,
)

object ServerConfig {
    const val defaultHost = "api2.oneme.ru"
    const val defaultPort = 443
    const val defaultTrustMincifryCa = true
    const val pingIntervalSeconds = 30L
    const val requestTimeoutMillis = 30_000L

    private val hostKey = stringPreferencesKey("server_host_override")
    private val portKey = intPreferencesKey("server_port_override")
    private val trustMincifryKey = booleanPreferencesKey("server_trust_mincifry_ca")
    private val insecureTlsKey = booleanPreferencesKey("server_skip_certificate_check")

    /** An override is stored only while it differs from the built-in endpoint. */
    suspend fun saveEndpoint(
        context: Context,
        host: String,
        port: Int,
        trustMincifryCa: Boolean,
    ) {
        context.settingsDataStore.edit { preferences ->
            preferences[hostKey] = host
            preferences[portKey] = port
            preferences[trustMincifryKey] = trustMincifryCa
            preferences.remove(insecureTlsKey)
        }
    }

    suspend fun resetEndpoint(context: Context) {
        context.settingsDataStore.edit { preferences ->
            preferences.remove(hostKey)
            preferences.remove(portKey)
            preferences.remove(trustMincifryKey)
            preferences.remove(insecureTlsKey)
        }
    }

    suspend fun loadEndpoint(context: Context): ServerEndpoint {
        val preferences = context.settingsDataStore.data.first()
        val host = preferences[hostKey]?.trim().orEmpty().ifEmpty { defaultHost }
        val port = preferences[portKey]?.takeIf { it in 1..65535 } ?: defaultPort
        val trustMincifryCa = preferences[trustMincifryKey] ?: defaultTrustMincifryCa
        return ServerEndpoint(host, port, trustMincifryCa)
    }
}
