package pw.komet.app.backend

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.first
import pw.komet.app.core.storage.settingsDataStore
import java.security.SecureRandom
import java.util.UUID

object DeviceIdentity {
    private val instanceIdKey = stringPreferencesKey("mt_instance_id")
    private val deviceIdKey = stringPreferencesKey("device_id_local")

    private val rng = SecureRandom()

    val clientSessionId: Long by lazy { (rng.nextInt(0x7FFFFFFF) + 1).toLong() }

    suspend fun deviceId(context: Context): String =
        readOrCreate(context, deviceIdKey) { randomHex(8) }

    suspend fun instanceId(context: Context): String =
        readOrCreate(context, instanceIdKey) { UUID.randomUUID().toString() }

    private suspend fun readOrCreate(
        context: Context,
        key: androidx.datastore.preferences.core.Preferences.Key<String>,
        generate: () -> String,
    ): String {
        val existing = context.settingsDataStore.data.first()[key]
        if (!existing.isNullOrEmpty()) return existing
        val generated = generate()
        context.settingsDataStore.edit { it[key] = generated }
        return generated
    }

    private fun randomHex(bytes: Int): String {
        val buffer = ByteArray(bytes)
        rng.nextBytes(buffer)
        return buffer.joinToString("") { "%02x".format(it) }
    }
}
