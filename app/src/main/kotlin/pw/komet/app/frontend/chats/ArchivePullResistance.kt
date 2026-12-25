package pw.komet.app.frontend.chats

import kotlin.math.max
import kotlin.math.min

/**
 * The original's `archivePullOffset`: how far the archive cell grows for a finger's travel, in
 * dp. Stiff from the start (0.45), stiffer toward the row's height (0.2 at [ROW]), and fading to
 * nothing [OVERPULL_LIMIT] past it, taken in [STEP] dp steps so a long move feels the change.
 */
internal object ArchivePullResistance {
    const val ROW = 60f
    private const val AT_START = 0.45f
    private const val AT_ROW = 0.2f
    private const val OVERPULL_LIMIT = 72f
    private const val STEP = 4f

    fun resisted(pulled: Float, offset: Float): Float {
        var remaining = offset
        var applied = 0f
        while (remaining > 0f) {
            val step = min(remaining, STEP)
            applied += step * at(pulled + applied)
            remaining -= step
        }
        return applied
    }

    private fun at(pulled: Float): Float {
        if (pulled < ROW) return AT_START - (AT_START - AT_ROW) * (pulled / ROW)
        return AT_ROW * max(0f, 1f - (pulled - ROW) / OVERPULL_LIMIT)
    }
}
