package pw.komet.app.data.links

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DigitalIdCallbackTest {
    private val callback = "https://max.ru/?externalCallback=1"

    @Test
    fun keepsTheOriginalAddressIncludingTheFragmentAndEscapes() {
        for (origin in listOf("https://max.ru", "HTTPS://MAX.RU/path", "max://:current", "komet://max.ru/")) {
            val url = "$origin?x=a%2bb+c&externalCallback=1#uid=9"
            val parsed = requireNotNull(DigitalIdCallback.parse(url))
            assertEquals(url, parsed.url)
            assertTrue(parsed.accepts(42))
            assertFalse(parsed.accepts(0))
            assertFalse(parsed.toString().contains(url))
        }
    }

    @Test
    fun rejectsOtherOriginsAndOnlyReadsTheMarkerFromTheQuery() {
        for (origin in listOf(
            "http://max.ru", "max.ru", "https://www.max.ru", "https://max.ru.example", "https://max.ru@other.test",
            "https://user@max.ru", "https://max.ru:8443", "other://max.ru", "komet:/path", "max:path",
        )) {
            assertNull(DigitalIdCallback.parse("$origin?externalCallback=1"))
        }
        for (suffix in listOf("#?externalCallback=1", "?x=externalCallback=1", "?externalCallback=10", "?uid=42#&externalCallback=1")) {
            assertNull(DigitalIdCallback.parse("https://max.ru/$suffix"))
        }
    }

    @Test
    fun aBadOrAmbiguousUidStaysACallbackAndCannotFallThroughToAnotherRoute() {
        val parsed = requireNotNull(DigitalIdCallback.parse("max://:current?%75id=%34%32&externalCallback=%31"))
        assertTrue(parsed.accepts(42))
        assertFalse(parsed.accepts(24))
        for (query in listOf(
            "uid", "uid=", "uid=0", "uid=-42", "uid=%2B42", "uid=42x", "uid=%zz", "uid=9223372036854775808",
            "uid=7&uid=42", "uid=42&%75id=42", "externalCallback=0",
        )) {
            assertFalse(requireNotNull(DigitalIdCallback.parse("$callback&$query")).accepts(42))
        }
    }

    @Test
    fun theLimitCountsUtf8BytesIncludingEscapedPhotoData() {
        val atLimit = "$callback&photo=".padEnd(256 * 1024, 'A')
        assertTrue(requireNotNull(DigitalIdCallback.parse(atLimit)).accepts(7))
        assertFalse(requireNotNull(DigitalIdCallback.parse(atLimit + "A")).accepts(7))
        assertFalse(requireNotNull(DigitalIdCallback.parse(atLimit.dropLast(1) + "я")).accepts(7))
        val parsed = requireNotNull(DigitalIdCallback.parse(callback))
        assertNull(parsed.withPhoto("id", 1, ByteArray(100_000) { -1 }))
        assertNull(parsed.withPhoto("id", 1, ByteArray(256 * 1024)))
    }

    @Test
    fun insertsEscapedUnwrappedPhotoFieldsBeforeTheFragment() {
        val parsed = requireNotNull(DigitalIdCallback.parse("$callback&x=%2b#done"))
        assertEquals(
            "$callback&x=%2b&digitalId=a%20%2B%26%3D%23&oid=9&photo=%2B%2F8%3D#done",
            parsed.withPhoto("a +&=#", 9, byteArrayOf(-5, -1)),
        )
        assertEquals(
            "$callback&x=%2b&digitalId=id&oid=9&photo=${"A".repeat(160)}#done",
            parsed.withPhoto("id", 9, ByteArray(120)),
        )
        for (name in listOf("digitalId", "oid", "%70hoto")) {
            val existing = requireNotNull(DigitalIdCallback.parse("$callback&$name=x"))
            assertNull(existing.withPhoto("id", 9, byteArrayOf(1)))
        }
    }

    @Test
    fun duplicatesStayBlockedAcrossOtherCallbacksWithoutExtendingTheMinute() {
        val history = DigitalIdCallbackHistory()
        assertTrue(history.claim(callback, 1_000))
        assertTrue(history.claim("$callback&x=1", 1_001))
        assertFalse(history.claim(callback, 60_999))
        assertTrue(history.claim(callback, 61_000))
        assertFalse(history.claim("$callback&x=1", 61_000))
    }

    @Test
    fun aFloodCannotEvictARecentClaim() {
        val history = DigitalIdCallbackHistory()
        assertTrue(history.claim(callback, 0))
        repeat(100) { history.claim("$callback&n=$it", 1) }
        assertFalse(history.claim(callback, 2))
        assertTrue(history.claim(callback, 60_000))
    }
}
