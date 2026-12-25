package pw.komet.app.core.config

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.flow.first
import pw.komet.app.core.storage.settingsDataStore

object DevSettings {
    private val fpsOverlayKey = booleanPreferencesKey("dev_fps_overlay")

    var fpsOverlay by mutableStateOf(false)
        private set

    suspend fun load(context: Context) {
        val prefs = context.settingsDataStore.data.first()
        fpsOverlay = prefs[fpsOverlayKey] ?: false
    }

    suspend fun setFpsOverlay(context: Context, value: Boolean) {
        fpsOverlay = value
        context.settingsDataStore.edit { it[fpsOverlayKey] = value }
    }
}
