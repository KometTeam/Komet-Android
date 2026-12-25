package pw.komet.app.core.config

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.edit

/**
 * How the app's sections are reached (deviation, the owner's: the original has the bottom bar
 * only): the bottom tabs, or Telegram's side menu with calls, contacts and settings opened as
 * screens of their own.
 */
enum class NavigationStyle { Tabs, SideMenu }

/** The original's `BubbleBehavior`: corners cut where a bubble joins its neighbour, or never. */
enum class BubbleBehavior { Mutable, Immutable }

/**
 * Settings → Customization's device-wide choices, under the original's keys: the accent colour
 * (`app_accent_seed`, none for the system's), the bubble shape and behaviour, animations, the
 * font and its scale. Read synchronously at start, so the first frame already wears them, and
 * held as Compose state, so every screen follows a change at once.
 */
object AppearanceConfig {
    private const val PREFS = "komet_appearance"
    private const val ACCENT = "app_accent_seed"
    private const val BUBBLE_STYLE = "app_bubble_shape"
    private const val BUBBLE_RADIUS = "app_bubble_radius"
    private const val BUBBLE_BEHAVIOR = "app_bubble_behavior"
    private const val MOTION = "app_animations_enabled"
    private const val FONT = "app_font"
    private const val FONT_SCALE = "app_font_scale"
    private const val SURFACE_TINT = "app_surface_tint"
    private const val NAVIGATION = "app_navigation_style"
    private const val CALLS_TAB = "app_tab_calls"
    private const val CONTACTS_TAB = "app_tab_contacts"
    private const val BOTTOM_SEARCH = "app_bottom_search"
    private const val SHOW_SETTINGS_TAB_WITH_SEARCH = "app_show_settings_tab_with_search"
    private const val COMPACT_BAR = "app_tab_bar_compact"
    private const val SHOW_INTERMEDIATE_TABS = "app_show_intermediate_tabs"

    const val MIN_BUBBLE_RADIUS = 0f
    const val MAX_BUBBLE_RADIUS = 28f
    const val DEFAULT_BUBBLE_RADIUS = 20f
    private const val DESKTOP_BUBBLE_RADIUS = 4f

    const val MIN_FONT_SCALE = 0.60f
    const val MAX_FONT_SCALE = 1.35f
    const val DEFAULT_FONT_SCALE = 1f

    private var prefs: SharedPreferences? = null

    var accent by mutableStateOf<Color?>(null)
        private set
    /** A bubble's corner in dp; the original's two shapes are 20 (mobile) and 4 (desktop). */
    var bubbleRadius by mutableFloatStateOf(DEFAULT_BUBBLE_RADIUS)
        private set
    var bubbleBehavior by mutableStateOf(BubbleBehavior.Mutable)
        private set
    var motion by mutableStateOf(true)
        private set
    var fontId by mutableStateOf(AppFonts.SYSTEM)
        private set
    var fontScale by mutableFloatStateOf(DEFAULT_FONT_SCALE)
        private set
    /** How far the backgrounds take the accent's colour, 0 (the usual near grey) to 1. */
    var surfaceTint by mutableFloatStateOf(0f)
        private set
    private var draftTint by mutableStateOf<Float?>(null)
    val visibleSurfaceTint: Float get() = draftTint ?: surfaceTint
    var navigation by mutableStateOf(NavigationStyle.Tabs)
        private set

    /**
     * Whether the bottom bar has a Calls and a Contacts tab (deviation, the owner's). A hidden one
     * opens from the chat list's ⋮ instead; the side menu lists both whatever these say.
     */
    var callsTab by mutableStateOf(true)
        private set
    var contactsTab by mutableStateOf(true)
        private set
    var bottomSearch by mutableStateOf(false)
        private set
    var showSettingsTabWithSearch by mutableStateOf(true)
        private set

    /** The bar as wide as its tabs ([pw.komet.app.frontend.widgets.pillNavWidth]); off, the whole width as before. */
    var compactBar by mutableStateOf(true)
        private set
    var showIntermediateTabs by mutableStateOf(false)
        private set

    fun install(context: Context) {
        val stored = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = stored
        accent = if (stored.contains(ACCENT)) Color(stored.getInt(ACCENT, 0)) else null
        bubbleRadius = when {
            stored.contains(BUBBLE_RADIUS) -> clampRadius(stored.getFloat(BUBBLE_RADIUS, DEFAULT_BUBBLE_RADIUS))
            stored.getString(BUBBLE_STYLE, null) == "Desktop" -> DESKTOP_BUBBLE_RADIUS
            else -> DEFAULT_BUBBLE_RADIUS
        }
        bubbleBehavior = enumOf(stored.getString(BUBBLE_BEHAVIOR, null), BubbleBehavior.Mutable)
        motion = stored.getBoolean(MOTION, true)
        fontId = stored.getString(FONT, null) ?: AppFonts.SYSTEM
        fontScale = clampScale(stored.getFloat(FONT_SCALE, DEFAULT_FONT_SCALE))
        surfaceTint = stored.getFloat(SURFACE_TINT, 0f).coerceIn(0f, 1f)
        draftTint = null
        navigation = enumOf(stored.getString(NAVIGATION, null), NavigationStyle.Tabs)
        callsTab = stored.getBoolean(CALLS_TAB, true)
        contactsTab = stored.getBoolean(CONTACTS_TAB, true)
        bottomSearch = stored.getBoolean(BOTTOM_SEARCH, false)
        showSettingsTabWithSearch = stored.getBoolean(SHOW_SETTINGS_TAB_WITH_SEARCH, true)
        compactBar = stored.getBoolean(COMPACT_BAR, true)
        showIntermediateTabs = stored.getBoolean(SHOW_INTERMEDIATE_TABS, false)
    }

    fun chooseCompactBar(value: Boolean) {
        compactBar = value
        prefs?.edit { putBoolean(COMPACT_BAR, value) }
    }

    fun chooseShowIntermediateTabs(value: Boolean) {
        showIntermediateTabs = value
        prefs?.edit { putBoolean(SHOW_INTERMEDIATE_TABS, value) }
    }

    fun chooseCallsTab(shown: Boolean) {
        callsTab = shown
        prefs?.edit { putBoolean(CALLS_TAB, shown) }
    }

    fun chooseContactsTab(shown: Boolean) {
        contactsTab = shown
        prefs?.edit { putBoolean(CONTACTS_TAB, shown) }
    }

    fun chooseBottomSearch(value: Boolean) {
        bottomSearch = value
        prefs?.edit { putBoolean(BOTTOM_SEARCH, value) }
    }

    fun chooseShowSettingsTabWithSearch(value: Boolean) {
        showSettingsTabWithSearch = value
        prefs?.edit { putBoolean(SHOW_SETTINGS_TAB_WITH_SEARCH, value) }
    }

    fun chooseAccent(color: Color?) {
        accent = color
        prefs?.edit { if (color == null) remove(ACCENT) else putInt(ACCENT, color.toArgb()) }
    }

    /** [persist] false while the slider is dragged, as for the font size. */
    fun chooseBubbleRadius(value: Float, persist: Boolean = true) {
        bubbleRadius = clampRadius(value)
        if (persist) prefs?.edit { putFloat(BUBBLE_RADIUS, bubbleRadius).remove(BUBBLE_STYLE) }
    }

    private fun clampRadius(value: Float): Float = value.coerceIn(MIN_BUBBLE_RADIUS, MAX_BUBBLE_RADIUS)

    fun chooseBubbleBehavior(value: BubbleBehavior) {
        bubbleBehavior = value
        prefs?.edit { putString(BUBBLE_BEHAVIOR, value.name) }
    }

    fun chooseMotion(value: Boolean) {
        motion = value
        prefs?.edit { putBoolean(MOTION, value) }
    }

    fun chooseFont(id: String) {
        fontId = id
        prefs?.edit { putString(FONT, id) }
    }

    /** [persist] false while a slider is dragged: the screen follows, the disk waits for the release. */
    fun chooseFontScale(value: Float, persist: Boolean = true) {
        fontScale = clampScale(value)
        if (persist) prefs?.edit { putFloat(FONT_SCALE, fontScale) }
    }

    /** While the finger is down only the appearance screen and its visible chrome preview this value. */
    fun chooseSurfaceTint(value: Float, persist: Boolean = true) {
        val tint = value.coerceIn(0f, 1f)
        if (!persist) {
            draftTint = tint
            return
        }
        surfaceTint = tint
        draftTint = null
        prefs?.edit { putFloat(SURFACE_TINT, tint) }
    }

    fun chooseNavigation(value: NavigationStyle) {
        navigation = value
        prefs?.edit { putString(NAVIGATION, value.name) }
    }

    fun clampScale(value: Float): Float = value.coerceIn(MIN_FONT_SCALE, MAX_FONT_SCALE)

    private inline fun <reified T : Enum<T>> enumOf(name: String?, default: T): T =
        enumValues<T>().firstOrNull { it.name == name } ?: default
}
