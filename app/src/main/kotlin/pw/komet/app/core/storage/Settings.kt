package pw.komet.app.core.storage

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

val Context.settingsDataStore by preferencesDataStore(name = "settings")

object Settings {
    private val tosReadKey = booleanPreferencesKey("IsReadeTOS")
    private val localeKey = stringPreferencesKey("app_locale")
    private val cameraAskedKey = booleanPreferencesKey("komet_camera_permission_asked")

    fun isTosRead(context: Context): Flow<Boolean> =
        context.settingsDataStore.data.map { it[tosReadKey] ?: false }

    suspend fun markTosRead(context: Context) {
        context.settingsDataStore.edit { it[tosReadKey] = true }
    }

    fun localeTag(context: Context): Flow<String?> =
        context.settingsDataStore.data.map { it[localeKey] }

    suspend fun setLocaleTag(context: Context, tag: String) {
        context.settingsDataStore.edit { it[localeKey] = tag }
    }

    /**
     * True exactly once per install: the attachment sheet asks for the camera the first time
     * its tile appears and afterwards sends the user to the system settings, as the original
     * does under the same key.
     */
    suspend fun claimCameraPermissionAsk(context: Context): Boolean {
        var first = false
        context.settingsDataStore.edit {
            first = it[cameraAskedKey] != true
            it[cameraAskedKey] = true
        }
        return first
    }
}
