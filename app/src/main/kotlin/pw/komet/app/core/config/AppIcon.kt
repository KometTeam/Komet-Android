package pw.komet.app.core.config

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import pw.komet.app.R

/**
 * The original's `AppIcon`: the default comet and the minimal meteor, each a launcher
 * activity-alias of [pw.komet.app.KometActivity]. `.MainActivity` is the default's alias — the
 * name the launcher entry has always had, so a home-screen icon from before survives — and the
 * real activity is never disabled, since notifications and links open it directly.
 */
enum class AppIcon(val title: String, val preview: Int, private val alias: String) {
    Default("Default", R.drawable.app_icon_preview_default, "MainActivity"),
    Minimal("Minimal", R.drawable.app_icon_preview_minimal, "MinimalIcon");

    private fun component(context: Context) = ComponentName(context.packageName, "${context.packageName}.$alias")

    companion object {
        /** The one the launcher shows: the minimal alias when it is switched on, else the default. */
        fun current(context: Context): AppIcon {
            val state = context.packageManager.getComponentEnabledSetting(Minimal.component(context))
            return if (state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED) Minimal else Default
        }

        /** Turns [icon]'s alias on and every other off; the launcher picks it up once the app has gone. */
        fun apply(context: Context, icon: AppIcon) {
            val packages = context.packageManager
            entries.forEach { each ->
                val state = if (each == icon) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                packages.setComponentEnabledSetting(each.component(context), state, PackageManager.DONT_KILL_APP)
            }
        }
    }
}
