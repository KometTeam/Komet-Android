package pw.komet.app.data.webapp

import pw.komet.app.core.database.KometDatabase
import pw.komet.app.core.database.WebAppValueEntity
import pw.komet.app.data.crypto.KeystoreSecretStorage
import pw.komet.app.data.crypto.SecretStorage

enum class WebAppStorageKind(val code: Int, val limit: Int) {
    Device(0, 512),
    Secure(1, 128),
}

/**
 * The original's `WebAppStorage`: per account and bot, a device storage and a secure one — here
 * both in the database, the secure values wrapped by the Keystore ([secrets]) as the original
 * keeps them in secure storage — capped at 512 and 128 keys; overwriting a key never counts
 * against the cap. The consents (biometry, camera, microphone) and the biometry token sit apart,
 * so clearing either storage leaves them, and the token is always wrapped.
 */
class WebAppStorage(
    private val accountId: Long,
    private val database: KometDatabase,
    private val secrets: SecretStorage = KeystoreSecretStorage,
) {
    private val dao get() = database.webAppValues()

    suspend fun read(botId: Long, kind: WebAppStorageKind, key: String): String? {
        val stored = dao.value(accountId, botId, kind.code, key) ?: return null
        return if (kind == WebAppStorageKind.Secure) secrets.unwrap(stored) else stored
    }

    suspend fun save(botId: Long, kind: WebAppStorageKind, key: String, value: String): Boolean {
        val known = dao.value(accountId, botId, kind.code, key) != null
        if (!known && dao.count(accountId, botId, kind.code) >= kind.limit) return false
        val stored = if (kind == WebAppStorageKind.Secure) secrets.wrap(value) else value
        dao.put(WebAppValueEntity(accountId, botId, kind.code, key, stored))
        return true
    }

    suspend fun remove(botId: Long, kind: WebAppStorageKind, key: String) = dao.remove(accountId, botId, kind.code, key)

    suspend fun clear(botId: Long, kind: WebAppStorageKind) = dao.clear(accountId, botId, kind.code)

    /** A consent kept for [botId]: "biometry", "camera" or "mic", asked of the user ([first]) and answered ([second]). */
    suspend fun access(botId: Long, what: String): Pair<Boolean, Boolean> =
        (dao.value(accountId, botId, CONSENT, "${what}_requested") == "1") to (dao.value(accountId, botId, CONSENT, "${what}_granted") == "1")

    suspend fun setAccess(botId: Long, what: String, requested: Boolean, granted: Boolean) {
        dao.put(WebAppValueEntity(accountId, botId, CONSENT, "${what}_requested", if (requested) "1" else "0"))
        dao.put(WebAppValueEntity(accountId, botId, CONSENT, "${what}_granted", if (granted) "1" else "0"))
    }

    suspend fun biometryToken(botId: Long): String? =
        dao.value(accountId, botId, CONSENT, TOKEN)?.let(secrets::unwrap)

    suspend fun saveBiometryToken(botId: Long, token: String) =
        dao.put(WebAppValueEntity(accountId, botId, CONSENT, TOKEN, secrets.wrap(token)))

    suspend fun removeBiometryToken(botId: Long) = dao.remove(accountId, botId, CONSENT, TOKEN)

    private companion object {
        const val CONSENT = 2
        const val TOKEN = "biometry_token"
    }
}
