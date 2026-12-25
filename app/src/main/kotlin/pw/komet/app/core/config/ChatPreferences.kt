package pw.komet.app.core.config

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf

/**
 * The chat half of the original's `KometSettings`, under the same keys: what loads by itself
 * and what plays by itself. Device-wide, not per account, as in the original. Read
 * synchronously once at start, so a bubble composed on the first frame already knows.
 *
 * It also holds the device's other switches under the original's keys: all notifications
 * (`AppNotifications`), the launcher badge (`AppBadge`) and haptics (`Haptics.enabled`).
 */
object ChatPreferences {
    enum class Flag(val key: String, val default: Boolean = true) {
        ARCHIVE_ON_PULL("komet_archive_on_pull", default = false),
        AUTO_DOWNLOAD_PHOTO("komet_auto_download_photo"),
        AUTO_DOWNLOAD_VIDEO("komet_auto_download_video"),
        AUTO_DOWNLOAD_VOICE("komet_auto_download_voice"),
        AUTO_DOWNLOAD_VIDEO_NOTE("komet_auto_download_video_note"),
        AUTOPLAY_VIDEO("komet_autoplay_video"),
        AUTOPLAY_GIF("komet_autoplay_gif"),
        AUTOPLAY_ANIMOJI("komet_autoplay_animoji"),
        AUTOPLAY_VIDEO_NOTE("komet_autoplay_video_note"),
        NOTIFICATIONS("notifications_enabled"),
        BADGE("badge_enabled"),
        BADGE_INCLUDE_MUTED("badge_include_muted", default = false),
        BADGE_COUNT_MESSAGES("badge_count_messages"),
        HAPTICS("haptics_enabled"),
        HIDE_NAV_ON_SCROLL("komet_hide_nav_on_scroll", default = false),
    }

    private var prefs: SharedPreferences? = null
    private val states = Flag.entries.associateWith { mutableStateOf(it.default) }

    fun install(context: Context) {
        val stored = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = stored
        states.forEach { (flag, state) -> state.value = stored.getBoolean(flag.key, flag.default) }
    }

    operator fun get(flag: Flag): Boolean = states.getValue(flag).value

    fun state(flag: Flag): MutableState<Boolean> = states.getValue(flag)

    fun set(flag: Flag, value: Boolean) {
        states.getValue(flag).value = value
        prefs?.edit()?.putBoolean(flag.key, value)?.apply()
    }

    private const val PREFS = "komet_chat"
}
