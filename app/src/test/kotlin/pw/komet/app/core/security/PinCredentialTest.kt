package pw.komet.app.core.security

import android.content.Context
import android.util.Base64
import androidx.test.core.app.ApplicationProvider
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pw.komet.app.data.crypto.SecretStorage

private object ReversingSecrets : SecretStorage {
    override fun wrap(secret: String) = secret.reversed()
    override fun unwrap(stored: String) = stored.reversed()
}

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class PinCredentialTest {
    private var clock = 1_000_000L
    private var boot = 50_000L
    private lateinit var credential: PinCredential

    private fun prefs() =
        ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("lock_test", Context.MODE_PRIVATE)

    private fun open() = PinCredential(prefs(), ReversingSecrets, "test", now = { clock }, elapsed = { boot })

    private fun pass(millis: Long) {
        clock += millis
        boot += millis
    }

    private suspend fun lockOut() {
        credential.save("1111")
        repeat(PinCredential.MAX_ATTEMPTS) { credential.verify("0000") }
    }

    @Before
    fun setUp() {
        prefs().edit().clear().commit()
        credential = open()
    }

    @Test
    fun theDigestIsOneBlockOfStandardPbkdf2SoTheFlutterFormatReadsBack() {
        val salt = ByteArray(16) { it.toByte() }
        val spec = PBEKeySpec("1234".toCharArray(), salt, 20_000, 256)
        val digest = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        val stored = "v1:${Base64.encodeToString(salt, Base64.NO_WRAP)}:${Base64.encodeToString(digest, Base64.NO_WRAP)}"
        assertTrue(PinCredential.matches("1234", stored))
        assertFalse(PinCredential.matches("1235", stored))
        assertFalse(PinCredential.matches("1234", "v2:" + stored.removePrefix("v1:")))
    }

    @Test
    fun aSavedCodeMatchesOnlyItself() = runBlocking {
        assertFalse(credential.isStored())
        credential.save("0420")
        assertTrue(credential.isStored())
        assertTrue(credential.verify("0420"))
        assertFalse(credential.verify("0421"))
        credential.clear()
        assertFalse(credential.matches("0420"))
    }

    @Test
    fun fiveMissesLockForFiveMinutesAndThenTheCountStartsAgain() = runBlocking {
        credential.save("1111")
        repeat(4) { assertFalse(credential.verify("2222")) }
        assertEquals(1, credential.attemptsLeft)
        assertNull(credential.blockedUntil.value)
        assertFalse(credential.verify("2222"))
        assertEquals(clock + PinCredential.LOCKOUT_MILLIS, credential.blockedUntil.value)
        assertFalse("the right code is refused during the lockout", credential.verify("1111"))
        pass(PinCredential.LOCKOUT_MILLIS)
        assertTrue(credential.verify("1111"))
        assertNull(credential.blockedUntil.value)
        assertEquals(PinCredential.MAX_ATTEMPTS, credential.attemptsLeft)
    }

    @Test
    fun theLockoutSurvivesARestartAndGoesOnFromWhereItWas() = runBlocking {
        lockOut()
        pass(60_000L)
        credential.refreshLockout()
        pass(60_000L)
        val restarted = open()
        assertEquals(clock + PinCredential.LOCKOUT_MILLIS - 120_000L, restarted.blockedUntil.value)
        assertFalse(restarted.verify("1111"))
        pass(PinCredential.LOCKOUT_MILLIS - 120_000L)
        assertTrue(restarted.verify("1111"))
    }

    @Test
    fun settingTheClockForwardDoesNotEndTheLockout() = runBlocking {
        lockOut()
        clock += 10 * PinCredential.LOCKOUT_MILLIS
        assertFalse(credential.verify("1111"))
        assertNotNull(credential.blockedUntil.value)
        assertFalse("nor after a restart of the process", open().verify("1111"))
        boot += PinCredential.LOCKOUT_MILLIS
        assertTrue(open().verify("1111"))
    }

    @Test
    fun aRebootBeginsTheWaitAgainInFull() = runBlocking {
        lockOut()
        pass(4 * 60_000L)
        boot = 5_000L
        val rebooted = open()
        assertEquals(clock + PinCredential.LOCKOUT_MILLIS, rebooted.blockedUntil.value)
        pass(PinCredential.LOCKOUT_MILLIS - 1)
        assertFalse(rebooted.verify("1111"))
        pass(1)
        assertTrue(rebooted.verify("1111"))
    }

    @Test
    fun aLockoutKeptByTheWallClockAloneIsServedInFull() = runBlocking {
        credential.save("1111")
        prefs().edit().putLong("test_blocked_until", clock + 1_000L).commit()
        val upgraded = open()
        assertEquals(clock + PinCredential.LOCKOUT_MILLIS, upgraded.blockedUntil.value)
        assertFalse(upgraded.verify("1111"))
    }
}
