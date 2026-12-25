package pw.komet.app.data.profile

import pw.komet.app.testing.unused
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pw.komet.app.backend.protocol.ContactNamePayload
import pw.komet.app.backend.protocol.ContactPayload
import pw.komet.app.core.database.KometDatabase

/** CONTACT_INFO about oneself leaves the number out; LOGIN's profile carries it, and it must stay. */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class ProfilePhoneTest {
    private lateinit var database: KometDatabase

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), KometDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() = database.close()

    private fun contact(phone: Long?, name: String) = ContactPayload(
        id = JsonPrimitive(7L),
        phone = phone?.let(::JsonPrimitive),
        names = listOf(ContactNamePayload(firstName = name, type = "ONEME")),
    )

    @Test
    fun aProfileWithoutTheNumberKeepsTheOneKnown() = runBlocking {
        val repository = ProfileRepository(CoroutineScope(SupervisorJob()), 7L, database, unused())
        repository.applyContact(contact(79990001122L, "Anna"))
        repository.applyContact(contact(null, "Anna B"))
        assertEquals("+79990001122", repository.profile.value?.phone)
        assertEquals("Anna B", repository.profile.value?.fullName)

        val restarted = ProfileRepository(CoroutineScope(SupervisorJob()), 7L, database, unused())
        restarted.applyContact(contact(null, "Anna C"))
        assertEquals("+79990001122", restarted.profile.value?.phone)
    }
}
