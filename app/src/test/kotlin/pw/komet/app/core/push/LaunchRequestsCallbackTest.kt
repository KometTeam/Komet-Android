package pw.komet.app.core.push

import android.content.Intent
import android.net.Uri
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pw.komet.app.backend.session.SessionPhase

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class LaunchRequestsCallbackTest {
    private val callback = "max://:current?externalCallback=1&uid=42"

    private fun view(url: String = callback) = Intent(Intent.ACTION_VIEW, Uri.parse(url))

    private fun withExtras() = view()
        .putExtra("DIGITAL_ID", "a&b")
        .putExtra("USER_ID", 72L)
        .putExtra("PHOTO_DATA", byteArrayOf(-5, -1))

    @After
    fun clear() {
        LaunchRequests.sessionReady(null)
        LaunchRequests.link.value?.let(LaunchRequests::consumeLink)
    }

    @Test
    fun waitsForTheStoredAccountThenQueuesOnceAndDropsTheIntentPayload() {
        val intent = withExtras()
        LaunchRequests.accept(intent, SessionPhase.Starting)
        assertNull(intent.action)
        assertNull(intent.data)
        assertNull(intent.extras)
        assertNull(LaunchRequests.link.value)
        LaunchRequests.sessionReady(42)
        val expected = "$callback&digitalId=a%26b&oid=72&photo=%2B%2F8%3D"
        assertEquals(expected, LaunchRequests.link.value)
        LaunchRequests.consumeLink(expected)
        LaunchRequests.sessionReady(42)
        assertNull(LaunchRequests.link.value)
    }

    @Test
    fun signedOutCallbacksDoNotSurviveIntoALaterLogin() {
        LaunchRequests.accept(view(), SessionPhase.Starting)
        LaunchRequests.sessionReady(null)
        LaunchRequests.sessionReady(42)
        assertNull(LaunchRequests.link.value)
        LaunchRequests.accept(withExtras(), SessionPhase.SignedOut)
        LaunchRequests.sessionReady(42)
        assertNull(LaunchRequests.link.value)
    }

    @Test
    fun anUnconsumedCallbackDoesNotFollowTheUserAcrossAccounts() {
        LaunchRequests.accept(view(), SessionPhase.Starting)
        LaunchRequests.sessionReady(42)
        assertEquals(callback, LaunchRequests.link.value)
        LaunchRequests.sessionReady(73)
        assertNull(LaunchRequests.link.value)
    }

    @Test
    fun badOrPartialExtrasNeverFallBackToTheOriginalUrl() {
        for (intent in listOf(
            view().putExtra("DIGITAL_ID", "id"),
            view().putExtra("PHOTO_DATA", byteArrayOf(1)),
            withExtras().apply { removeExtra("USER_ID") },
            withExtras().putExtra("USER_ID", "72"),
            withExtras().putExtra("DIGITAL_ID", 12L),
            withExtras().putExtra("PHOTO_DATA", "text"),
            withExtras().putExtra("PHOTO_DATA", byteArrayOf()),
            withExtras().putExtra("PHOTO_DATA", ByteArray(256 * 1024)),
        )) {
            LaunchRequests.accept(intent, SessionPhase.Starting)
            LaunchRequests.sessionReady(42)
            assertNull(LaunchRequests.link.value)
        }
    }

    @Test
    fun aNewOrdinaryLinkSupersedesAnEarlierCallbackAndKeepsItsOwnUrl() {
        LaunchRequests.accept(withExtras(), SessionPhase.Starting)
        val url = "https://max.ru/name"
        LaunchRequests.accept(withExtras().setData(Uri.parse(url)), SessionPhase.Starting)
        LaunchRequests.sessionReady(42)
        assertEquals(url, LaunchRequests.link.value)
        LaunchRequests.sessionReady(null)
        assertEquals(url, LaunchRequests.link.value)
    }
}
