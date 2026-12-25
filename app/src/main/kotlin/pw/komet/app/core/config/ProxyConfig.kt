package pw.komet.app.core.config

import android.content.Context
import androidx.core.content.edit
import pw.komet.app.backend.TokenCrypto

/** The original's `ProxyType`; NONE is off. */
enum class ProxyType { NONE, SOCKS5, HTTP_CONNECT }

/** The original's `ProxySettings`: on only with a type and a host. */
data class ProxySettings(
    val type: ProxyType = ProxyType.NONE,
    val host: String = "",
    val port: Int = DEFAULT_PORT,
    val username: String? = null,
    val password: String? = null,
    val directCalls: Boolean = false,
) {
    val isEnabled: Boolean get() = type != ProxyType.NONE && host.isNotEmpty()

    val hasCredentials: Boolean get() = !username.isNullOrEmpty() && !password.isNullOrEmpty()

    companion object {
        const val DEFAULT_PORT = 1080

        /** The port typed into the form, or null when it is not one. */
        fun parsePort(text: String): Int? = text.trim().toIntOrNull()?.takeIf { it in 1..65535 }
    }
}

/**
 * The original's `ProxyConfig`: type, host and port in plain preferences under its keys, the
 * user name and password only encrypted — by the Keystore key the auth token uses, as the
 * original keeps them in secure storage. Only the session's own socket goes through it, as in
 * the original; media from the CDN does not. Call media goes through it too unless `directCalls`
 * (off by default) lets it go straight, which shows the device's own address to the call's peers.
 */
object ProxyConfig {
    private const val PREFS = "komet_proxy"
    private const val TYPE = "proxy_type"
    private const val HOST = "proxy_host"
    private const val PORT = "proxy_port"
    private const val USERNAME = "proxy_username"
    private const val PASSWORD = "proxy_password"
    private const val DIRECT_CALLS = "proxy_direct_calls"

    fun load(context: Context): ProxySettings {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val type = ProxyType.entries.getOrElse(prefs.getInt(TYPE, 0)) { ProxyType.NONE }
        val host = prefs.getString(HOST, null).orEmpty()
        val port = prefs.getInt(PORT, ProxySettings.DEFAULT_PORT)
        if (type == ProxyType.NONE || host.isEmpty()) return ProxySettings(type, host, port)
        return ProxySettings(
            type = type,
            host = host,
            port = port,
            username = prefs.getString(USERNAME, null)?.let(TokenCrypto::decrypt),
            password = prefs.getString(PASSWORD, null)?.let(TokenCrypto::decrypt),
            directCalls = prefs.getBoolean(DIRECT_CALLS, false),
        )
    }

    fun save(context: Context, settings: ProxySettings) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit(commit = true) {
            putInt(TYPE, settings.type.ordinal)
            putString(HOST, settings.host)
            putInt(PORT, settings.port)
            putBoolean(DIRECT_CALLS, settings.directCalls)
            settings.username?.takeIf { it.isNotEmpty() }?.let { putString(USERNAME, TokenCrypto.encrypt(it)) } ?: remove(USERNAME)
            settings.password?.takeIf { it.isNotEmpty() }?.let { putString(PASSWORD, TokenCrypto.encrypt(it)) } ?: remove(PASSWORD)
        }
    }

    fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit(commit = true) { clear() }
    }
}
