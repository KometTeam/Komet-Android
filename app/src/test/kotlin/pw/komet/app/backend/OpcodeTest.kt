package pw.komet.app.backend

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OpcodeTest {
    @Test
    fun `wire values are unique`() {
        val wireValues = Opcode.entries.map(Opcode::wireValue)

        assertEquals(wireValues.size, wireValues.toSet().size)
    }

    @Test
    fun `known wire value resolves to typed opcode`() {
        assertEquals(Opcode.LOGIN, Opcode.fromWireValue(19))
        assertEquals(Opcode.NOTIF_MESSAGE, Opcode.fromWireValue(128))
        assertEquals(Opcode.FOLDERS_GET, Opcode.fromWireValue(272))
    }

    @Test
    fun `unknown push opcode remains unsupported`() {
        assertNull(Opcode.fromWireValue(Int.MAX_VALUE))
        assertTrue(Opcode.entries.none { it.wireValue == Int.MAX_VALUE })
    }
}
