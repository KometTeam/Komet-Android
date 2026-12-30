package pw.komet.app.core.calls

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SelfSpeechDetectorTest {
    private val detector = SelfSpeechDetector()
    private val silence = ShortArray(480)
    private val voice = ShortArray(480) { if (it % 2 == 0) 2_200 else -2_200 }

    private fun window(samples: ShortArray, time: Long): Boolean {
        repeat(20) { detector.capture(samples, samples.size) }
        return detector.check(time)
    }

    @Test
    fun silenceAndSteadyBackgroundNoiseNeverTrigger() {
        repeat(50) { assertFalse(window(silence, it * 200L)) }
        detector.reset()
        val noise = ShortArray(480) { if (it % 2 == 0) 6_000 else -6_000 }
        repeat(50) { assertFalse(window(noise, it * 200L)) }
    }

    @Test
    fun speechOnsetHoldsForOneSecondAfterTheHit() {
        assertFalse(window(silence, 200))
        assertTrue(window(voice, 400))
        repeat(4) { assertTrue(window(silence, 600 + it * 200L)) }
        assertTrue(detector.check(1_399))
        assertFalse(window(silence, 1_400))
    }

    @Test
    fun eachNewHitRestartsTheHoldEvenIfCaptureThenStalls() {
        assertFalse(window(silence, 200))
        assertTrue(window(voice, 400))
        assertTrue(window(voice, 600))
        assertTrue(detector.check(1_599))
        assertFalse(detector.check(1_600))
    }

    @Test
    fun muteDiscardsHeldSpeechPendingSamplesAndTheOldBaseline() {
        assertFalse(window(silence, 200))
        assertTrue(window(voice, 400))
        detector.capture(shortArrayOf(Short.MIN_VALUE), 1)
        detector.reset()
        assertFalse(detector.check(401))
        assertFalse(window(voice, 600))
        assertFalse(window(voice, 800))
    }

    @Test
    fun theThresholdIsStrictAndAllReadSamplesHaveEqualWeight() {
        assertFalse(window(silence, 200))
        val block = shortArrayOf(-8_000, Short.MIN_VALUE)
        detector.capture(block, 1)
        detector.capture(silence, 3)
        assertFalse(detector.check(400))
        detector.capture(block, 2)
        assertTrue(detector.check(600))
    }
}
