package pw.komet.app.data.media

import org.junit.Assert.assertEquals
import org.junit.Test

class VoiceWaveTest {
    @Test
    fun `a level is -45 dBFS as silence up to full scale`() {
        assertEquals(0f, VoiceWave.level(-160.0))
        assertEquals(0f, VoiceWave.level(-45.0))
        assertEquals(0.5f, VoiceWave.level(-22.5))
        assertEquals(1f, VoiceWave.level(0.0))
    }

    @Test
    fun `no levels is eighty silent bars`() {
        assertEquals(List(80) { 0 }, VoiceWave.bars(emptyList()))
    }

    @Test
    fun `a short recording repeats each level over the bars it covers`() {
        val bars = VoiceWave.bars(listOf(0f, 1f))

        assertEquals(80, bars.size)
        assertEquals(List(40) { 0 } + List(40) { 120 }, bars)
    }

    @Test
    fun `a long recording keeps the loudest level of each share`() {
        val levels = List(800) { index -> if (index % 10 == 3) 0.5f else 0.1f }

        assertEquals(List(80) { 60 }, VoiceWave.bars(levels))
    }

    @Test
    fun `a bar never leaves 0 to 120`() {
        val bars = VoiceWave.bars(listOf(-1f, 2f, 0.999f))

        assertEquals(0, bars.min())
        assertEquals(120, bars.max())
    }
}
