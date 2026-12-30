package pw.komet.app.core.calls

import kotlin.math.abs

internal class SelfSpeechDetector {
    private var sum = 0L
    private var count = 0L
    private var fast = 0.0
    private var slow = 0.0
    private var initialized = false
    private var talkingUntil = 0L

    fun capture(samples: ShortArray, size: Int) {
        for (i in 0 until size) sum += abs(samples[i].toInt())
        count += size
    }

    fun check(nowMillis: Long): Boolean {
        if (count > 0) {
            val level = sum.toDouble() / count
            sum = 0
            count = 0
            if (!initialized) {
                fast = level
                slow = level
                initialized = true
            } else {
                fast = fast * 0.7 + level * 0.3
                slow = slow * 0.95 + level * 0.05
                if (fast - slow > 500) talkingUntil = nowMillis + 1_000
            }
        }
        return nowMillis < talkingUntil
    }

    fun reset() {
        sum = 0
        count = 0
        initialized = false
        talkingUntil = 0
    }
}
