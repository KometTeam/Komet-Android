package pw.komet.app.data.crypto

import pw.komet.app.backend.TokenCrypto

/** Wraps a secret before it is stored, so a copy of the database is not a copy of the keys. */
interface SecretStorage {
    fun wrap(secret: String): String

    fun unwrap(stored: String): String?
}

object KeystoreSecretStorage : SecretStorage {
    override fun wrap(secret: String): String = TokenCrypto.encrypt(secret)

    override fun unwrap(stored: String): String? = TokenCrypto.decrypt(stored)
}
