package pw.komet.app.ui.theme

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import kotlin.math.abs

/**
 * Telegram's letter avatars (`AvatarDrawable`, deviation from the original's flat grey circles):
 * one of seven gradients — red, orange, violet, green, cyan, blue, pink, light at the top and
 * deep at the bottom — chosen by [key], under a white letter. Keyed by the name shown rather than
 * Telegram's id, so one person wears one colour on every screen, whichever id that screen holds.
 */
object AvatarFill {
    private val Top = listOf(0xFFFF845E, 0xFFFEBB5B, 0xFFB694F9, 0xFF9AD164, 0xFF5BCBE3, 0xFF5CAFFA, 0xFFFF8AAC)
    private val Bottom = listOf(0xFFD45246, 0xFFF68136, 0xFF6C61DF, 0xFF46BA43, 0xFF359AD4, 0xFF408ACF, 0xFFD95574)

    val Letter = Color.White

    fun index(key: String): Int = abs(key.trim().hashCode() % Top.size)

    fun brush(key: String): Brush {
        val i = index(key)
        return Brush.verticalGradient(listOf(Color(Top[i]), Color(Bottom[i])))
    }

    /** Top and bottom of [key]'s gradient as ARGB, for what is drawn outside Compose. */
    fun argb(key: String): Pair<Int, Int> {
        val i = index(key)
        return Top[i].toInt() to Bottom[i].toInt()
    }
}

