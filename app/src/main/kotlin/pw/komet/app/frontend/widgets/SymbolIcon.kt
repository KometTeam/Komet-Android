package pw.komet.app.frontend.widgets

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import pw.komet.app.R

object Symbols {
    const val chat_bubble = 0xe0cb
    const val mode_comment = 0xe253
    const val call = 0xf0d4
    const val person_pin = 0xe55a
    const val width_normal = 0xf8f6
    const val settings = 0xe8b8
    const val search = 0xef7a
    const val search_off = 0xea76
    const val more_vert = 0xe5d4
    const val more_horiz = 0xe5d3
    const val folder = 0xe2c7
    const val create_new_folder = 0xe2cc
    const val menu = 0xe5d2
    const val drag_indicator = 0xe945
    const val person_off = 0xe510
    const val group = 0xe7ef
    const val smart_toy = 0xf06c
    const val mark_chat_unread = 0xf189
    const val sms = 0xe625
    const val contact_phone = 0xe0cf
    const val filter_alt = 0xef4f
    const val contact_page = 0xf22e
    const val warning = 0xe002
    const val encrypted = 0xe593
    const val bookmark = 0xe8e7
    const val done_all = 0xe877
    const val check = 0xe668
    const val schedule = 0xefd6
    const val notifications_off = 0xe7f6
    const val keep = 0xf027
    const val keep_off = 0xe6f9
    const val verified = 0xef76
    const val add = 0xe145
    const val storage = 0xe1db
    const val remove_circle = 0xf08f
    const val group_add = 0xe7f0
    const val campaign = 0xef49
    const val person_add = 0xea4d
    const val error = 0xf8b6
    const val badge = 0xea67
    const val language = 0xea07
    const val info = 0xe88e
    const val notifications_active = 0xe7f7
    const val cloud = 0xf15c
    const val cloud_done = 0xe2bf
    const val vpn_lock = 0xe62f
    const val shield_lock = 0xf686
    const val format_quote = 0xe244
    const val lock = 0xe899
    const val fingerprint = 0xe90d
    const val backspace = 0xe14a
    const val timer = 0xe425
    const val key = 0xe73c
    const val person_remove = 0xef66
    const val keyboard = 0xe312
    const val calendar_month = 0xebcc
    const val format_list_bulleted = 0xe241
    const val animation = 0xe71c
    const val history = 0xe8b3
    const val keyboard_alt = 0xf028
    const val priority_high = 0xe645
    const val add_reaction = 0xe1d3
    const val sticky_note_2 = 0xf1fc
    const val emoji_emotions = 0xea22
    const val refresh = 0xe5d5
    const val autorenew = 0xe863
    const val business_center = 0xeb3f
    const val how_to_reg = 0xe174
    const val chat = 0xe0c9
    const val shield_person = 0xf650
    const val crown = 0xecb3
    const val post_add = 0xea20
    const val edit_note = 0xe745
    const val push_pin = 0xf10d
    const val monitoring = 0xf190
    const val auto_fix_high = 0xe663
    const val verified_user = 0xf013
    const val task_alt = 0xe2e6
    const val lock_open = 0xe898
    const val lock_open_right = 0xf656
    const val password = 0xf042
    const val mail = 0xe159
    const val devices = 0xe326
    const val system_update = 0xf2cd
    const val logout = 0xe9ba
    const val construction = 0xea3c
    const val palette = 0xe40a
    const val expand_more = 0xe5cf
    const val dark_mode = 0xe51c
    const val styler = 0xe273
    const val wallpaper = 0xe1bc
    const val text_fields = 0xe262
    const val touch_app = 0xe913
    const val apps = 0xe5c3
    const val qr_code_2 = 0xe00a
    const val edit = 0xf097
    const val visibility = 0xe8f4
    const val visibility_off = 0xe8f5
    const val swipe_down = 0xeb53
    const val account_circle = 0xf20b
    const val check_box = 0xe9de
    const val check_box_outline_blank = 0xe835
    const val check_circle = 0xf0be
    const val chevron_right = 0xe5cc
    const val chevron_left = 0xe5cb
    const val flash_on = 0xe3e7
    const val flash_off = 0xe3e6
    const val qr_code_scanner = 0xf206
    const val currency_ruble = 0xeaec
    const val broken_image = 0xe3ad
    const val gpp_maybe = 0xf014
    const val inventory_2 = 0xe1a1
    const val arrow_back = 0xe5c4
    const val arrow_forward = 0xe5c8
    const val radio_button_checked = 0xe837
    const val radio_button_unchecked = 0xe836
    const val brightness_auto = 0xe1ab
    const val light_mode = 0xe518
    const val contrast = 0xeb37
    const val bedtime = 0xf159
    const val wb_sunny = 0xe430
    const val groups = 0xf233
    const val phone_missed = 0xe61f
    const val phone_disabled = 0xe9cc
    const val call_made = 0xe0b2
    const val call_received = 0xe0b5
    const val link = 0xe250
    const val delete = 0xe92e
    const val close = 0xe5cd
    const val favorite = 0xe87d
    const val person_pin_circle = 0xe56a
    const val speed = 0xe9e4
    const val send = 0xe163
    const val mic = 0xe31d
    const val attachment = 0xe2bc
    const val face = 0xf008
    const val keyboard_arrow_down = 0xe313
    const val keyboard_arrow_up = 0xe316
    const val arrow_right_alt = 0xe941
    const val alternate_email = 0xe0e6
    const val forward = 0xf57a
    const val reply = 0xe15e
    const val content_copy = 0xe14d
    const val open_in_new = 0xe89e
    const val play_arrow = 0xe037
    const val videocam = 0xe04b
    const val flip_camera_ios = 0xea38
    const val image = 0xe3f4
    const val description = 0xe873
    const val crop_rotate = 0xe437
    const val brush = 0xe3ae
    const val tune = 0xe429
    const val smartphone = 0xe7ba
    const val auto_fix = 0xe663
    const val font_download = 0xe167
    const val upload_file = 0xe9fc
    const val hourglass_top = 0xea5b
    const val app_badging = 0xf72f
    const val notifications_unread = 0xf4fe
    const val vibration = 0xf2cb
    const val cell_tower = 0xebba
    const val battery_saver = 0xefde
    const val volume_off = 0xe04f
    const val add_a_photo = 0xe439
    const val volume_up = 0xe050
    const val call_end = 0xf0bc
    const val mic_off = 0xe02b
    const val phone_in_talk = 0xe61d
    const val bluetooth_audio = 0xe60f
    const val headphones = 0xf01f
    const val signal_cellular_alt = 0xe202
    const val signal_cellular_alt_1_bar = 0xebdf
    const val signal_cellular_alt_2_bar = 0xebe3
    const val archive = 0xe149
    const val unarchive = 0xe169
    const val mop = 0xe28d
    const val exit_to_app = 0xe879
    const val notifications = 0xe7f5
    const val flip = 0xe3e8
    const val rotate_90_degrees_ccw = 0xe418
    const val location_on = 0xf1db
    const val bar_chart = 0xe26b
    const val person = 0xf0d3
    const val photo_camera = 0xe412
    const val no_photography = 0xf1a8
    const val movie = 0xe684
    const val gif_box = 0xe7a3
    const val download_for_offline = 0xf000
    const val delete_sweep = 0xe16c
    const val photo_library = 0xe413
    const val audio_file = 0xeb82
    const val forum = 0xe8af
    const val hide_image = 0xf022
    const val add_photo_alternate = 0xe43e
    const val download = 0xf090
    const val grid_view = 0xe9b0
    const val pause = 0xe034
    const val arrow_downward = 0xe5db
    const val undo = 0xe166
    const val ink_highlighter = 0xe6d1
    const val auto_awesome = 0xe65f
    const val ink_eraser = 0xe6d0
    const val circle = 0xef4a
    const val rectangle = 0xeb54
    const val star = 0xf09a
    const val north_east = 0xf1e1
    const val water_drop = 0xe798
    const val show_chart = 0xe6e1
    const val block = 0xf08c
    const val flag = 0xe153
    const val blur_circular = 0xe3a2
    const val blur_linear = 0xe3a3
    const val hd = 0xe052
}

private val familyCache = mutableMapOf<Pair<Boolean, Int>, FontFamily>()

@OptIn(ExperimentalTextApi::class)
internal fun symbolsFamily(fill: Boolean, weight: Int): FontFamily =
    synchronized(familyCache) {
        familyCache.getOrPut(fill to weight) {
            FontFamily(
                Font(
                    R.font.material_symbols,
                    weight = FontWeight(weight),
                    variationSettings = FontVariation.Settings(
                        FontVariation.Setting("FILL", if (fill) 1f else 0f),
                        FontVariation.weight(weight),
                        FontVariation.Setting("opsz", 24f),
                    ),
                ),
            )
        }
    }

@Composable
fun SymbolIcon(
    codepoint: Int,
    color: Color,
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
    fill: Boolean = false,
    weight: Int = 400,
) {
    val sizeSp = with(LocalDensity.current) { size.toSp() }
    Box(modifier = modifier.size(size), contentAlignment = Alignment.Center) {
        Text(
            text = String(Character.toChars(codepoint)),
            color = color,
            fontSize = sizeSp,
            fontFamily = symbolsFamily(fill, weight),
            softWrap = false,
            maxLines = 1,
            style = TextStyle(
                platformStyle = PlatformTextStyle(includeFontPadding = false),
            ),
        )
    }
}
