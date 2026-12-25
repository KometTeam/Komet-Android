package pw.komet.app.data.media

import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs

/**
 * How far each queued send has got, keyed by its client id and split per attached file —
 * an album's tiles fill at their own pace, as in the original.
 *
 * The bubble needs a number that changes many times a second while the outbox needs none of
 * it, so the two are kept apart: a progress tick must not rewrite a database row.
 */
class UploadProgressStore {
    private val _slots = MutableStateFlow<Map<Long, List<Float>>>(emptyMap())
    val slots: StateFlow<Map<Long, List<Float>>> = _slots.asStateFlow()

    fun report(cid: Long, fractions: List<Float>) {
        val clamped = fractions.map { it.coerceIn(0f, 1f) }
        val current = _slots.value[cid]
        if (current != null && !worthRedrawing(current, clamped)) return
        _slots.update { it + (cid to clamped) }
    }

    fun clear(cid: Long) {
        if (cid !in _slots.value) return
        _slots.update { it - cid }
    }

    /** A repaint per percent is plenty; every socket write would be thousands. */
    private fun worthRedrawing(current: List<Float>, next: List<Float>): Boolean {
        if (current.size != next.size) return true
        return current.indices.any { index ->
            val moved = abs(current[index] - next[index])
            moved >= STEP || (next[index] >= 1f && current[index] < 1f)
        }
    }

    private companion object {
        const val STEP = 0.01f
    }
}
