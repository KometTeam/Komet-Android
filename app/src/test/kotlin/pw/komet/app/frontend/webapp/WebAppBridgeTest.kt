package pw.komet.app.frontend.webapp

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kolibri.sdk.ConfigServerDelta
import kolibri.sdk.WebAppPrivateAccess
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pw.komet.app.core.database.KometDatabase
import pw.komet.app.data.crypto.SecretStorage
import pw.komet.app.data.webapp.MobileIdFailure
import pw.komet.app.data.webapp.WebAppPhone
import pw.komet.app.data.webapp.WebAppStorage

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class WebAppBridgeTest {
    private lateinit var database: KometDatabase
    private lateinit var storage: WebAppStorage
    private val sent = mutableListOf<Triple<String, JsonObject, Boolean>>()
    private var now = 1_000_000L
    private val host = FakeHost()
    private var config = ConfigServerDelta()
    private lateinit var bridge: WebAppBridge

    private object Wrapping : SecretStorage {
        override fun wrap(secret: String) = "wrapped:$secret"
        override fun unwrap(stored: String) = stored.removePrefix("wrapped:")
    }

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), KometDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        storage = WebAppStorage(1L, database, Wrapping)
        bridge = WebAppBridge(77L, WebAppEntryPoint.URL, storage, host, config = { config }, clock = { now }) { method, data, private ->
            sent += Triple(method, data, private)
        }
        bridge.documentStarted()
    }

    @After
    fun tearDown() = database.close()

    private fun last(): JsonObject = sent.last().second

    private fun JsonObject.text(key: String) = get(key)?.jsonPrimitive?.content

    private fun errorOf(answer: JsonObject) = answer["error"]?.jsonObject?.text("code")

    @Test
    fun mobileIdIsPrivateAndRequiresBitZeroForThisBotOnEveryRequest() = runBlocking {
        val method = "WebAppVerifyMobileId"
        val raw = """{"requestId":"x","url":"https://id.example/check"}"""
        config = ConfigServerDelta(webAppPr = listOf("77"))
        bridge.handle(method, raw, false)
        assertEquals("client.verify_mobile_id.not_supported", errorOf(last()))
        assertEquals(false, sent.last().third)
        assertTrue(host.verified.isEmpty())
        bridge.handle(method, raw, true)
        assertEquals(true, sent.last().third)
        assertEquals(method, sent.last().first)
        assertEquals("x", last().text("requestId"))
        assertEquals(JsonPrimitive(200), last()["statusCode"])
        assertEquals("one, two", last()["headers"]!!.jsonObject.text("X-Test"))
        assertEquals("eA==", last().text("data"))
        config = ConfigServerDelta(
            webAppPr = listOf("77"),
            webAppPrV2 = listOf(WebAppPrivateAccess("77", 4), WebAppPrivateAccess("77", 1)),
        )
        bridge.handle(method, raw, true)
        assertEquals("client.verify_mobile_id.not_supported", errorOf(last()))
        bridge.handle("WebAppVerifyTrustedDevice", raw, true)
        assertEquals("client.verify_trusted_device.not_supported", errorOf(last()))
        bridge.handle("WebAppAntiFraud", raw, true)
        assertEquals("client.antifraud.not_supported", errorOf(last()))
        val count = sent.size
        config = ConfigServerDelta(webAppPr = listOf("88"))
        bridge.handle(method, raw, true)
        assertEquals(count, sent.size)
        assertEquals(listOf("https://id.example/check"), host.verified)
    }

    @Test
    fun mobileIdFailuresHavePrivateErrorCodesAndNeverLeakToAnotherPage() = runBlocking {
        config = ConfigServerDelta(webAppPrV2 = listOf(WebAppPrivateAccess("77", 1)))
        val method = "WebAppVerifyMobileId"
        val raw = """{"requestId":"x","url":"https://id.example/check"}"""
        for (invalid in listOf("not json", """{"requestId":"x"}""", """{"requestId":"x","url":29}""")) {
            bridge.handle(method, invalid, true)
            assertEquals("client.verify_mobile_id.json_decode_error", errorOf(last()))
        }
        assertTrue(host.verified.isEmpty())
        for (reason in listOf("no_cellular", "cancelled", "json_decode_error", "unknown")) {
            host.mobileAnswer = { throw MobileIdFailure(reason) }
            bridge.handle(method, raw, true)
            assertEquals("client.verify_mobile_id.$reason", errorOf(last()))
            assertEquals("x", last().text("requestId"))
            assertEquals(true, sent.last().third)
        }
        val before = sent.size
        val pending = CompletableDeferred<JsonObject>()
        host.mobileAnswer = { pending.await() }
        val call = async { bridge.handle(method, raw, true) }
        yield()
        bridge.documentStarted()
        pending.complete(JsonObject(emptyMap()))
        call.await()
        assertEquals(before, sent.size)
    }

    @Test
    fun revokingMobileIdWhileTheRequestRunsPreventsDeliveryOfTheResponseBody() = runBlocking {
        val method = "WebAppVerifyMobileId"
        val raw = """{"requestId":"x","url":"https://id.example/check"}"""
        config = ConfigServerDelta(webAppPr = listOf("77"))
        host.mobileAnswer = {
            config = ConfigServerDelta(webAppPrV2 = listOf(WebAppPrivateAccess("77", 4)))
            buildJsonObject { put("data", "secret") }
        }
        bridge.handle(method, raw, true)
        assertEquals("client.verify_mobile_id.not_supported", errorOf(last()))
        assertNull(last()["data"])
        config = ConfigServerDelta(webAppPr = listOf("77"))
        host.mobileAnswer = {
            config = ConfigServerDelta()
            buildJsonObject { put("data", "secret") }
        }
        bridge.handle(method, raw, true)
        assertEquals(1, sent.size)
    }

    @Test
    fun capturePreferenceReachesTheHostAndIsEchoedBack() = runBlocking {
        for (enabled in listOf(false, true)) {
            bridge.handle("WebAppSetupScreenCaptureBehavior", """{"requestId":"x","isScreenCaptureEnabled":$enabled}""", false)
            assertEquals(enabled, host.capture)
            assertEquals(JsonPrimitive(enabled), last()["isScreenCaptureEnabled"])
        }
    }

    @Test
    fun aCallIsAnsweredWithItsRequestIdAndAnUnknownOneWithMaxsError() = runBlocking {
        bridge.handle("WebAppGetLaunchContext", """{"requestId":"r1"}""", false)
        assertEquals("WebAppGetLaunchContext", sent.last().first)
        assertEquals("r1", last().text("requestId"))
        assertEquals("url", last().text("entryPoint"))

        bridge.handle("WebAppTeleport", """{"requestId":"r2"}""", false)
        assertEquals("client.unsupported_method.unsupported_method", errorOf(last()))

        bridge.handle("WebAppChangeScreenBrightness", """{"requestId":"r3"}""", false)
        assertEquals("client.change_screen_brightness.not_supported", errorOf(last()))

        val before = sent.size
        bridge.handle("WebAppReady", null, false)
        bridge.handle("WebAppGetLaunchContext", "not json", false)
        bridge.handle("WebAppGetLaunchContext", """{"requestId":"p"}""", true)
        assertEquals(before, sent.size)
    }

    @Test
    fun storageKeepsSecureValuesWrappedAndCapsNewKeysOnly() = runBlocking {
        bridge.handle("WebAppSecureStorageSaveKey", """{"requestId":"a","key":"k","value":"v"}""", false)
        assertEquals("updated", last().text("status"))
        assertEquals("wrapped:v", database.webAppValues().value(1L, 77L, 1, "k"))
        bridge.handle("WebAppSecureStorageGetKey", """{"requestId":"b","key":"k"}""", false)
        assertEquals("v", last().text("value"))
        bridge.handle("WebAppDeviceStorageGetKey", """{"requestId":"c","key":"k"}""", false)
        assertEquals("client.device_storage_get_key.not_found", errorOf(last()))

        repeat(127) { storage.save(77L, pw.komet.app.data.webapp.WebAppStorageKind.Secure, "n$it", "x") }
        bridge.handle("WebAppSecureStorageSaveKey", """{"requestId":"d","key":"one-more","value":"v"}""", false)
        assertEquals("client.secure_storage_save_key.too_many_keys", errorOf(last()))
        bridge.handle("WebAppSecureStorageSaveKey", """{"requestId":"e","key":"k","value":"again"}""", false)
        assertEquals("updated", last().text("status"))

        bridge.handle("WebAppSecureStorageSaveKey", """{"requestId":"f","key":"k","value":null}""", false)
        assertEquals("removed", last().text("status"))
        bridge.handle("WebAppSecureStorageClear", """{"requestId":"g"}""", false)
        assertEquals(0, database.webAppValues().count(1L, 77L, 1))
    }

    @Test
    fun aLinkOpensOnlyWithinThreeSecondsOfATouch() = runBlocking {
        bridge.handle("WebAppOpenLink", """{"url":"https://a.ru"}""", false)
        assertTrue(host.opened.isEmpty())
        bridge.registerGesture()
        now += 2_000
        bridge.handle("WebAppOpenLink", """{"url":"https://a.ru"}""", false)
        assertEquals(listOf("https://a.ru"), host.opened)
        now += 1_500
        bridge.handle("WebAppOpenLink", """{"url":"https://b.ru"}""", false)
        assertEquals(1, host.opened.size)
        bridge.registerGesture()
        bridge.documentStarted()
        bridge.handle("WebAppOpenLink", """{"url":"https://c.ru"}""", false)
        assertEquals(1, host.opened.size)
    }

    @Test
    fun theNumberGoesOnlyAfterTheUserSaysSoAndNeverToADocumentThatWasLeft() = runBlocking {
        host.phoneAnswer = CompletableDeferred(false)
        bridge.handle("WebAppRequestPhone", """{"requestId":"p1"}""", false)
        assertEquals("client.request_phone.user_refused_provide_phone_number", errorOf(last()))

        host.phoneAnswer = CompletableDeferred()
        val before = sent.size
        val pending = async { bridge.handle("WebAppRequestPhone", """{"requestId":"p2"}""", false) }
        yield()
        bridge.documentStarted()
        host.phoneAnswer.complete(true)
        pending.await()
        assertEquals(before, sent.size)

        host.phoneAnswer = CompletableDeferred(true)
        bridge.handle("WebAppRequestPhone", """{"requestId":"p3"}""", false)
        assertEquals("+79990000000", last().text("phone"))
        assertEquals("sig", last().text("hash"))
        assertEquals("1700000000", last().text("authDate"))
    }

    @Test
    fun biometryNeedsConsentThenATokenThenTheFinger() = runBlocking {
        bridge.handle("WebAppBiometryRequestAuth", """{"requestId":"a"}""", false)
        assertEquals("client.biometry_request_auth.permission_denied", errorOf(last()))

        bridge.handle("WebAppBiometryRequestAccess", """{"requestId":"b","reason":"why"}""", false)
        assertEquals("true", last().text("accessGranted"))
        assertEquals("why", host.biometryReason)
        assertEquals("finger", last()["type"].toString().trim('[', ']', '"'))

        bridge.handle("WebAppBiometryUpdateToken", """{"requestId":"c","token":"t0k"}""", false)
        assertEquals("updated", last().text("status"))
        bridge.handle("WebAppBiometryRequestAuth", """{"requestId":"d"}""", false)
        assertEquals("authorized", last().text("status"))
        assertEquals("t0k", last().text("token"))

        host.fingerOk = false
        bridge.handle("WebAppBiometryRequestAuth", """{"requestId":"e"}""", false)
        assertEquals("client.biometry_request_auth.access_denied", errorOf(last()))
        assertNull(last()["token"])
    }

    @Test
    fun permissionsReportCameraAndMicAsMaxDoes() = runBlocking {
        bridge.handle("WebAppPermissionsRequestAccess", """{"requestId":"q","permissions":{"camera":true}}""", false)
        assertEquals(listOf(true to false), host.asked)
        val camera = last()["camera"]!!.jsonObject
        assertEquals("true", camera.text("appAccessGranted"))
        assertEquals("q", last().text("requestId"))
        bridge.handle("WebAppPermissionsRequestAccess", """{"requestId":"r","permissions":{}}""", false)
        assertEquals("client.permissions_request_access.invalid_request", errorOf(last()))
        assertEquals(JsonPrimitive(true), sent.first { it.second.text("requestId") == "q" }.second["mic"]!!.jsonObject["available"])
    }

    private inner class FakeHost : WebAppHost {
        var capture = true
        val verified = mutableListOf<String>()
        var mobileAnswer: suspend () -> JsonObject = {
            buildJsonObject {
                put("statusCode", 200)
                put("headers", buildJsonObject { put("X-Test", "one, two") })
                put("data", "eA==")
            }
        }
        val opened = mutableListOf<String>()
        var phoneAnswer = CompletableDeferred(true)
        var biometryReason: String? = null
        var fingerOk = true
        val asked = mutableListOf<Pair<Boolean, Boolean>>()
        private var cameraGranted = false

        override fun close() = Unit
        override fun restart() = Unit
        override fun viewport() = 360 to 640
        override val deviceId: String? = "device"
        override suspend fun confirmPhone() = phoneAnswer.await()
        override suspend fun requestPhone() = WebAppPhone("+79990000000", "sig", 1_700_000_000L)
        override suspend fun openLink(url: String, maxLink: Boolean) {
            opened += url
        }
        override suspend fun share(text: String) = true
        override suspend fun shareInApp(text: String) = true
        override fun haptic(kind: String) = Unit
        override suspend fun download(url: String, name: String) = true
        override suspend fun scanCode(): String? = null
        override fun biometryTypes() = listOf("finger")
        override suspend fun confirmBiometry(reason: String?): Boolean {
            biometryReason = reason
            return true
        }
        override suspend fun authenticate(reason: String?) = fingerOk
        override suspend fun openBiometrySettings(): Boolean? = true
        override fun lockOrientation(orientation: String?) = orientation ?: "portrait"
        override fun unlockOrientation() = Unit
        override fun currentOrientation() = "portrait"
        override suspend fun permission(what: String) = WebAppPermissionState(
            available = true,
            systemAccessGranted = what == WebAppBridge.CAMERA && cameraGranted,
            systemAccessRequested = what == WebAppBridge.CAMERA && cameraGranted,
            appAccessGranted = what == WebAppBridge.CAMERA && cameraGranted,
            appAccessRequested = what == WebAppBridge.CAMERA && cameraGranted,
        )
        override suspend fun requestPermissions(camera: Boolean, mic: Boolean, reason: String?): Boolean {
            asked += camera to mic
            cameraGranted = camera
            return true
        }
        override fun openSystemSettings() = Unit
        override fun setScreenCaptureEnabled(enabled: Boolean) { capture = enabled }
        override suspend fun mobileId(url: String): JsonObject {
            verified += url
            return mobileAnswer()
        }
    }
}
