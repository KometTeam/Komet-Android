package pw.komet.app.backend

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.first
import pw.komet.app.core.storage.settingsDataStore

data class StoredSession(val accountId: Long, val token: String)

object TokenStorage {
    private val activeAccountKey = longPreferencesKey("active_account_id")

    private fun tokenKey(accountId: Long) = stringPreferencesKey("auth_token_$accountId")

    suspend fun saveToken(context: Context, token: String, accountId: Long) {
        val encrypted = TokenCrypto.encrypt(token)
        context.settingsDataStore.edit { it[tokenKey(accountId)] = encrypted }
    }

    suspend fun setActiveAccount(context: Context, accountId: Long) {
        context.settingsDataStore.edit { it[activeAccountKey] = accountId }
    }

    suspend fun activeSession(context: Context): StoredSession? {
        val prefs = context.settingsDataStore.data.first()
        val accountId = prefs[activeAccountKey] ?: return null
        val stored = prefs[tokenKey(accountId)]?.takeIf { it.isNotEmpty() } ?: return null
        val token = TokenCrypto.decrypt(stored) ?: return null
        return StoredSession(accountId, token)
    }

    suspend fun clear(context: Context) {
        val prefs = context.settingsDataStore.data.first()
        val accountId = prefs[activeAccountKey]
        context.settingsDataStore.edit { store ->
            store.remove(activeAccountKey)
            if (accountId != null) store.remove(tokenKey(accountId))
        }
    }
}
