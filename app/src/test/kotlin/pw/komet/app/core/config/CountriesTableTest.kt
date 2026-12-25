package pw.komet.app.core.config

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class CountriesTableTest {
    private val countries: List<Country> =
        Json.decodeFromString(File("src/main/assets/countries.json").readText())

    private fun country(code: String) = countries.single { it.code == code }

    /** The length, the groups and the mask must agree, or the field cuts a number short or never accepts it. */
    @Test
    fun everyCountryAgreesWithItself() {
        countries.forEach { country ->
            assertEquals(country.code, country.phoneDigits, country.phoneGroupSizes.sum())
            assertEquals(country.code, country.phoneDigits, country.phoneMask.count { it == '#' })
            assertEquals(country.code, country.phoneGroupSizes.size + 1, country.phoneGroupSeparators.size)
            assertTrue(country.code, (country.phoneDigitsMin ?: country.phoneDigits) <= country.phoneDigits)
        }
    }

    @Test
    fun numbersOfMoreThanOneLengthAreTaken() {
        assertTrue(country("RO").acceptsLength(9))
        assertTrue(country("DE").acceptsLength(10))
        assertTrue(country("DE").acceptsLength(11))
        assertFalse(country("DE").acceptsLength(9))
        assertTrue(country("RU").acceptsLength(10))
        assertFalse(country("RU").acceptsLength(9))
        assertEquals("555-1234", country("JM").formatPhone("5551234"))
    }
}
