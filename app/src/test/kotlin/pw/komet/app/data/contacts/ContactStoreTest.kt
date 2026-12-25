package pw.komet.app.data.contacts

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pw.komet.app.backend.protocol.ContactNamePayload
import pw.komet.app.backend.protocol.ContactPayload
import pw.komet.app.core.database.ContactEntity
import pw.komet.app.core.database.KometDatabase

private const val ACCOUNT = 7L

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class ContactStoreTest {
    private lateinit var database: KometDatabase

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), KometDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() = runBlocking { database.close() }

    private fun saved(id: Long) = ContactEntity(
        accountId = ACCOUNT,
        id = id,
        name = "Anna",
        phone = "+79990001122",
        avatarUrl = "https://a/1",
        verified = true,
        saved = true,
        seenRecently = true,
        updateTime = 5L,
        payload = null,
    )

    /** A chat learning a name must leave the address book's row whole: phone, badge, saved. */
    @Test
    fun learningANameKeepsThePhoneTheBadgeAndTheBook() = runTest {
        val dao = database.contacts()
        dao.upsert(listOf(saved(1L)))

        assertEquals(1, dao.learn(ACCOUNT, 1L, "Anna K.", verified = false, avatarUrl = null))
        assertEquals(0, dao.learn(ACCOUNT, 2L, "Nobody", verified = false, avatarUrl = null))

        val row = dao.all(ACCOUNT).single()
        assertEquals("Anna K.", row.name)
        assertEquals("+79990001122", row.phone)
        assertEquals("https://a/1", row.avatarUrl)
        assertTrue(row.verified)
        assertEquals(listOf(1L), dao.observeAddressBook(ACCOUNT).first().map { it.id })
        assertEquals(listOf(1L), dao.savedIds(ACCOUNT))
    }

    @Test
    fun theNameTheAccountGaveComesFirst() {
        val contact = ContactPayload(
            names = listOf(
                ContactNamePayload(type = "ONEME", firstName = "Ivan"),
                ContactNamePayload(type = "CUSTOM", firstName = "Ваня", lastName = "сосед"),
            ),
        )
        assertEquals("Ваня сосед", contactName(contact))
        assertEquals("Ivan", contactName(ContactPayload(names = listOf(ContactNamePayload(type = "ONEME", firstName = "Ivan")))))
    }
}
