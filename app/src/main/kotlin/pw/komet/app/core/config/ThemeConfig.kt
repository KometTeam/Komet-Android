package pw.komet.app.core.config

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.first
import pw.komet.app.core.storage.settingsDataStore

enum class AppThemeMode { System, Light, Dark, Schedule }

data class DayTime(val hour: Int, val minute: Int) {
    val minutes: Int get() = hour * 60 + minute
    fun format(): String = "%02d:%02d".format(hour, minute)
}

data class ThemeSchedule(val darkStart: DayTime, val darkEnd: DayTime) {
    fun isDarkAt(nowMinutes: Int): Boolean {
        val start = darkStart.minutes
        val end = darkEnd.minutes
        if (start == end) return false
        return if (start < end) nowMinutes in start until end
        else nowMinutes >= start || nowMinutes < end
    }

    companion object {
        val Default = ThemeSchedule(DayTime(22, 0), DayTime(7, 0))

        fun parse(raw: String?): ThemeSchedule {
            if (raw == null) return Default
            val parts = raw.split("-")
            if (parts.size != 2) return Default
            val start = parseTime(parts[0]) ?: Default.darkStart
            val end = parseTime(parts[1]) ?: Default.darkEnd
            return ThemeSchedule(start, end)
        }

        private fun parseTime(raw: String): DayTime? {
            val parts = raw.split(":")
            if (parts.size != 2) return null
            val h = parts[0].toIntOrNull() ?: return null
            val m = parts[1].toIntOrNull() ?: return null
            if (h !in 0..23 || m !in 0..59) return null
            return DayTime(h, m)
        }
    }
}

object ThemeConfig {
    private val modeKey = stringPreferencesKey("app_theme_mode")
    private val amoledKey = booleanPreferencesKey("app_amoled")
    private val scheduleKey = stringPreferencesKey("app_theme_schedule")

    var mode by mutableStateOf(AppThemeMode.System)
        private set
    var amoled by mutableStateOf(false)
        private set
    var schedule by mutableStateOf(ThemeSchedule.Default)
        private set

    suspend fun load(context: Context) {
        val prefs = context.settingsDataStore.data.first()
        mode = parseMode(prefs[modeKey])
        amoled = prefs[amoledKey] ?: false
        schedule = ThemeSchedule.parse(prefs[scheduleKey])
    }

    fun applyMode(value: AppThemeMode) {
        mode = value
    }

    fun applyAmoled(value: Boolean) {
        amoled = value
    }

    fun applySchedule(value: ThemeSchedule) {
        schedule = value
    }

    suspend fun persist(context: Context) {
        context.settingsDataStore.edit {
            it[modeKey] = mode.name
            it[amoledKey] = amoled
            it[scheduleKey] = "${schedule.darkStart.format()}-${schedule.darkEnd.format()}"
        }
    }

    private fun parseMode(name: String?): AppThemeMode =
        AppThemeMode.entries.firstOrNull { it.name == name } ?: AppThemeMode.System
}
