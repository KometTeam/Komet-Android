package pw.komet.app.core.config

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class FontFileTest {
    private val inter = File("src/main/res/font/inter.ttf").readBytes()

    @Test
    fun aBundledFontIsReadForItsNameAndHeight() {
        assertTrue(FontFile.isFont(inter))
        assertEquals("Inter", FontFile.familyName(inter))
        val scale = FontFile.metricScale(inter)
        assertTrue(scale in 0.85f..1.15f)
    }

    @Test
    fun anythingElseIsNoFont() {
        assertFalse(FontFile.isFont("<html>".toByteArray()))
        assertNull(FontFile.familyName(ByteArray(8)))
        assertEquals(1f, FontFile.metricScale(ByteArray(8)))
    }

    @Test
    fun aFileNameLosesItsWeight() {
        assertEquals("Roboto Slab", FontFile.familyFromFileName("Roboto_Slab-Regular.ttf"))
        assertEquals("Inter", FontFile.familyFromFileName("/x/Inter-VariableFont_opsz,wght.ttf"))
    }
}
