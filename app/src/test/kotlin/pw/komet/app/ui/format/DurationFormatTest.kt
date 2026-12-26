package pw.komet.app.ui.format

import org.junit.Assert.assertEquals
import org.junit.Test

class DurationFormatTest {
    @Test
    fun minutesUnderAnHourAndHoursFromOne() {
        assertEquals("0:00", formatSeconds(0))
        assertEquals("0:37", formatDurationMillis(37_120))
        assertEquals("5:03", formatDurationMillis(303_400))
        assertEquals("59:59", formatSeconds(3_599))
        assertEquals("1:00:00", formatSeconds(3_600))
        assertEquals("10:18:40", formatSeconds(37_120))
        assertEquals("0:00", formatSeconds(-5))
    }
}
