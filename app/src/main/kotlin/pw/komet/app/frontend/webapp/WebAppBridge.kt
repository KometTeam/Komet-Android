package pw.komet.app.frontend.webapp

import kolibri.sdk.ConfigServerDelta
import kolibri.sdk.hasPrivateWebAppBridge
import kolibri.sdk.webAppAllowedEvents
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import pw.komet.app.backend.protocol.booleanValue
import pw.komet.app.backend.protocol.textValue
import pw.komet.app.data.webapp.MobileIdFailure
import pw.komet.app.data.webapp.WebAppPhone
import pw.komet.app.data.webapp.WebAppStorage
import pw.komet.app.data.webapp.WebAppStorageKind
import kotlin.coroutines.cancellation.CancellationException

/** Where a mini app was opened from, as the bridge's `WebAppGetLaunchContext` names it. */
object WebAppEntryPoint {
    const val WEB_APP = "web_app"
    const val URL = "url"
    const val INLINE_BUTTON = "inline_button"
    const val SETTINGS = "settings"
    const val CREATE_CHANNEL = "from_create_channel"
    const val EXTERNAL_CALLBACK = "external_callback"
    const val MONEY = "money_button_more"
}

/** Camera or microphone as a mini app asks for them, with the state MAX reports for each. */
data class WebAppPermissionState(
    val available: Boolean,
    val systemAccessGranted: Boolean,
    val systemAccessRequested: Boolean,
    val appAccessGranted: Boolean,
    val appAccessRequested: Boolean,
)

/** What the bridge needs from the screen around it — every question to the user goes through here. */
interface WebAppHost {
    fun close()
    fun restart()
    /** Width and height of the page in dp. */
    fun viewport(): Pair<Int, Int>
    val deviceId: String?
    suspend fun confirmPhone(): Boolean
    suspend fun requestPhone(): WebAppPhone
    suspend fun openLink(url: String, maxLink: Boolean)
    suspend fun share(text: String): Boolean
    suspend fun shareInApp(text: String): Boolean
    fun haptic(kind: String)
    suspend fun download(url: String, name: String): Boolean
    suspend fun scanCode(): String?
    fun biometryTypes(): List<String>
    suspend fun confirmBiometry(reason: String?): Boolean?
    suspend fun authenticate(reason: String?): Boolean
    suspend fun openBiometrySettings(): Boolean?
    /** Locks to "portrait" or "landscape" (the current one when null) and answers which. */
    fun lockOrientation(orientation: String?): String
    fun unlockOrientation()
    fun currentOrientation(): String
    suspend fun permission(what: String): WebAppPermissionState
    /** Asks for camera and/or microphone, in the app first and then the system; null when it cannot ask. */
    suspend fun requestPermissions(camera: Boolean, mic: Boolean, reason: String?): Boolean?
    fun openSystemSettings()
    fun setScreenCaptureEnabled(enabled: Boolean)
    suspend fun mobileId(url: String): JsonObject
}

/**
 * MAX's mini app bridge: the page calls
 * `WebViewHandler.postEvent(method, json)` and is answered through `WebApp.sendEvent(method,
 * object)` — [deliver] carries the answer, the data an object as MAX passes it. Every method MAX
 * knows is answered: the ones this client cannot do with MAX's error `client.<slug>.<reason>`.
 * Answers to a document the page has since left are dropped ([documentStarted] moves the
 * generation on); a call that opens something — a link, a share, a download — needs a touch in
 * the last three seconds, as the original demands; the private channel is the Digital ID's.
 */
class WebAppBridge(
    private val botId: Long,
    private val entryPoint: String,
    private val storage: WebAppStorage,
    private val host: WebAppHost,
    private val config: () -> ConfigServerDelta = { ConfigServerDelta() },
    private val clock: () -> Long = System::currentTimeMillis,
    private val deliver: (method: String, data: JsonObject, private: Boolean) -> Unit,
) {
    @Volatile private var generation = 0

    @Volatile private var lastGesture = 0L

    @Volatile var handlesBack = false
        private set

    @Volatile var confirmsClose = false
        private set

    fun registerGesture() {
        lastGesture = clock()
    }

    fun documentStarted() {
        generation++
        lastGesture = 0L
        handlesBack = false
        confirmsClose = false
    }

    fun dispose() {
        generation++
    }

    fun backPressed() = send(generation, "WebAppBackButtonPressed", JsonObject(emptyMap()), false)

    private val recentGesture: Boolean get() = lastGesture != 0L && clock() - lastGesture < GESTURE_WINDOW_MILLIS

    suspend fun handle(method: String, raw: String?, private: Boolean) {
        val access = config()
        if (private && !access.hasPrivateWebAppBridge(botId.toString())) return
        val document = generation
        if (method in gestureGated && !recentGesture) return
        val data = if (raw.isNullOrEmpty()) {
            JsonObject(emptyMap())
        } else {
            runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrElse {
                if (private && method == MOBILE_ID && access.allowsMobileId()) {
                    Call(document, method, null, true).fail("json_decode_error")
                }
                return
            }
        }
        val requestId = data["requestId"].textValue()
        val call = Call(document, method, requestId, private)
        if (private || method in privateMethods) {
            if (!private || method != MOBILE_ID || !access.allowsMobileId()) return call.fail("not_supported")
            return verifyMobileId(call, data)
        }
        try {
            dispatch(call, data)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            call.fail("request_error")
        }
    }

    private fun ConfigServerDelta.allowsMobileId(): Boolean =
        hasPrivateWebAppBridge(botId.toString()) && webAppAllowedEvents(botId.toString()) and 1L != 0L

    private suspend fun verifyMobileId(call: Call, data: JsonObject) {
        val url = (data["url"] as? JsonPrimitive)?.takeIf { it.isString }?.content
        if (call.requestId.isNullOrBlank() || url.isNullOrBlank()) return call.fail("json_decode_error")
        val result = try {
            host.mobileId(url)
        } catch (failure: MobileIdFailure) {
            return call.fail(failure.reason)
        } catch (_: CancellationException) {
            currentCoroutineContext().ensureActive()
            return call.fail("cancelled")
        } catch (_: Exception) {
            return call.fail("unknown")
        }
        if (!config().allowsMobileId()) return call.fail("not_supported")
        call.answer {
            put("statusCode", result["statusCode"] ?: JsonNull)
            put("headers", result["headers"] ?: JsonObject(emptyMap()))
            put("data", result["data"] ?: JsonPrimitive(""))
        }
    }

    private suspend fun dispatch(call: Call, data: JsonObject) {
        when (call.method) {
            "WebAppClose" -> host.close()
            "WebAppSetupBackButton" -> handlesBack = data["isVisible"].booleanValue()
            "WebAppSetupClosingBehavior" -> confirmsClose = data["needConfirmation"].booleanValue()
            "WebAppSetupScreenCaptureBehavior" -> {
                val enabled = (data["isScreenCaptureEnabled"] as? JsonPrimitive)?.booleanOrNull
                    ?: return call.fail("json_decode_error")
                host.setScreenCaptureEnabled(enabled)
                call.answer { put("isScreenCaptureEnabled", enabled) }
            }
            "WebAppGetLaunchContext" -> call.answer { put("entryPoint", entryPoint) }
            "WebAppGetViewportSize" -> {
                val (width, height) = host.viewport()
                call.answer {
                    put("height", height)
                    put("width", width)
                    put("isStateStable", true)
                }
            }
            "WebAppRequestPhone" -> requestPhone(call)
            "WebAppOpenLink", "WebAppOpenMaxLink" -> {
                val url = data["url"].textValue()?.takeIf { it.isNotEmpty() } ?: return
                host.openLink(url, maxLink = call.method == "WebAppOpenMaxLink")
            }
            "WebAppShare" -> {
                val text = shareText(data) ?: return call.fail("invalid_request")
                val shared = host.share(text)
                call.answer { put("status", if (shared) "shared" else "cancelled") }
            }
            "WebAppMaxShare" -> {
                val text = shareText(data) ?: return call.fail("invalid_request")
                val shared = host.shareInApp(text)
                call.answer { put("status", if (shared) "shared" else "cancelled") }
            }
            "WebAppDeviceStorageSaveKey", "WebAppSecureStorageSaveKey" -> storageSave(call, data)
            "WebAppDeviceStorageGetKey", "WebAppSecureStorageGetKey" -> {
                val key = data["key"].textValue()?.takeIf { it.isNotEmpty() } ?: return call.fail("invalid_request")
                val value = storage.read(botId, kindOf(call.method), key) ?: return call.fail("not_found")
                call.answer {
                    put("key", key)
                    put("value", value)
                }
            }
            "WebAppDeviceStorageClear", "WebAppSecureStorageClear" -> {
                storage.clear(botId, kindOf(call.method))
                call.status("cleared")
            }
            "WebAppBiometryGetInfo" -> call.respond(biometryState())
            "WebAppBiometryRequestAccess" -> biometryRequestAccess(call, data)
            "WebAppBiometryRequestAuth" -> biometryAuth(call, data)
            "WebAppBiometryUpdateToken" -> biometryUpdateToken(call, data)
            "WebAppBiometryOpenSettings" -> biometryOpenSettings(call)
            "WebAppHapticFeedbackImpact" -> {
                host.haptic(data["impactStyle"].textValue() ?: "light")
                call.status("impactOccured")
            }
            "WebAppHapticFeedbackNotification" -> {
                host.haptic(if (data["notificationType"].textValue() == "error") "error" else "success")
                call.status("notificationOccured")
            }
            "WebAppHapticFeedbackSelectionChange" -> {
                host.haptic("selection")
                call.status("selectionChanged")
            }
            "WebAppDownloadFile" -> {
                val url = data["url"].textValue()?.takeIf { it.isNotEmpty() } ?: return call.fail("invalid_request")
                val name = data["file_name"].textValue()?.takeIf { it.isNotBlank() } ?: "webapp_${clock()}"
                val saved = host.download(url, name)
                call.answer { put("status", if (saved) "success" else "cancelled") }
            }
            "WebAppOpenCodeReader" -> {
                val value = host.scanCode()?.takeIf { it.isNotEmpty() } ?: return call.fail("cancelled")
                call.answer { put("value", value) }
            }
            "WebAppOrientationLock" -> {
                val current = host.lockOrientation(data["requiredOrientation"].textValue()?.takeIf { it in orientations })
                call.answer {
                    put("orientationLocked", true)
                    put("currentOrientation", current)
                }
            }
            "WebAppOrientationUnlock" -> {
                host.unlockOrientation()
                call.answer { put("orientationUnlocked", true) }
            }
            "WebAppPermissionsGetInfo" -> permissionsInfo(call)
            "WebAppPermissionsRequestAccess" -> {
                val wanted = data["permissions"] as? JsonObject
                val camera = wanted?.get("camera").booleanValue()
                val mic = wanted?.get("mic").booleanValue()
                if (!camera && !mic) return call.fail("invalid_request")
                host.requestPermissions(camera, mic, data["reason"].textValue()?.trim()?.take(REASON_LIMIT)?.ifEmpty { null })
                    ?: return call.fail("request_error")
                permissionsInfo(call)
            }
            "WebAppPermissionsOpenSystemSettings" -> {
                host.openSystemSettings()
                call.status("opened")
            }
            "WebAppNfcGetInfo" -> call.answer {
                put("available", false)
                put("enabled", false)
            }
            "WebAppChangeScreenBrightness", "WebAppNfcEmulateNfcTag", "WebAppNfcOpenSystemSettings",
            "WebAppPermissionsOpenMaxSettings" -> call.fail("not_supported")
            in silent -> Unit
            else -> call.fail("unsupported_method", slug = "unsupported_method")
        }
    }

    private suspend fun requestPhone(call: Call) {
        if (!host.confirmPhone()) return call.fail("user_refused_provide_phone_number")
        val phone = host.requestPhone()
        call.answer {
            put("phone", phone.phone)
            put("hash", phone.hash)
            put("authDate", phone.authDate)
        }
    }

    private suspend fun storageSave(call: Call, data: JsonObject) {
        val key = data["key"].textValue()?.takeIf { it.isNotEmpty() } ?: return call.fail("invalid_request")
        val kind = kindOf(call.method)
        val value = data["value"]
        if (value == null || value is JsonNull) {
            storage.remove(botId, kind, key)
            return call.status("removed")
        }
        val text = value.textValue() ?: value.toString()
        if (!storage.save(botId, kind, key, text)) return call.fail("too_many_keys")
        call.status("updated")
    }

    private suspend fun biometryState(): Map<String, JsonElement> {
        val types = host.biometryTypes()
        val (requested, granted) = storage.access(botId, BIOMETRY)
        val token = storage.biometryToken(botId)
        return buildJsonObject {
            put("available", types.isNotEmpty())
            putJsonArray("type") { (types.ifEmpty { listOf("unknown") }).forEach { add(JsonPrimitive(it)) } }
            put("accessRequested", requested)
            put("accessGranted", granted)
            put("tokenSaved", token != null)
            put("deviceId", host.deviceId)
        }
    }

    private suspend fun biometryRequestAccess(call: Call, data: JsonObject) {
        if (host.biometryTypes().isEmpty()) return call.fail("not_supported")
        val (requested, _) = storage.access(botId, BIOMETRY)
        if (!requested) {
            val allowed = host.confirmBiometry(reasonOf(data)) ?: return call.fail("request_error")
            storage.setAccess(botId, BIOMETRY, requested = true, granted = allowed)
        }
        call.respond(biometryState())
    }

    private suspend fun biometryAuth(call: Call, data: JsonObject) {
        if (host.biometryTypes().isEmpty()) return call.fail("not_supported")
        if (!storage.access(botId, BIOMETRY).second) return call.fail("permission_denied")
        val token = storage.biometryToken(botId) ?: return call.fail("token_not_found")
        if (!host.authenticate(reasonOf(data))) return call.fail("access_denied")
        call.answer {
            put("status", "authorized")
            put("token", token)
        }
    }

    private suspend fun biometryUpdateToken(call: Call, data: JsonObject) {
        val token = data["token"].textValue()
        if (token.isNullOrEmpty()) {
            storage.removeBiometryToken(botId)
            return call.status("removed")
        }
        if (token.length > TOKEN_LIMIT) return call.fail("too_large")
        if (host.biometryTypes().isEmpty()) return call.fail("not_supported")
        if (!storage.access(botId, BIOMETRY).second) return call.fail("permission_denied")
        if (!host.authenticate(reasonOf(data))) return call.fail("permission_denied")
        storage.saveBiometryToken(botId, token)
        call.status("updated")
    }

    private suspend fun biometryOpenSettings(call: Call) {
        if (host.biometryTypes().isEmpty()) return call.fail("not_supported")
        val granted = storage.access(botId, BIOMETRY).second
        val allowed = host.openBiometrySettings() ?: return call.fail("request_error")
        storage.setAccess(botId, BIOMETRY, requested = true, granted = allowed)
        call.status("opened")
        if (allowed != granted) host.restart()
    }

    private suspend fun permissionsInfo(call: Call) {
        val camera = host.permission(CAMERA)
        val mic = host.permission(MIC)
        call.answer {
            putJsonObject(CAMERA) { putState(camera) }
            putJsonObject(MIC) { putState(mic) }
        }
    }

    private fun JsonObjectBuilder.putState(state: WebAppPermissionState) {
        put("available", state.available)
        put("systemAccessGranted", state.systemAccessGranted)
        put("systemAccessRequested", state.systemAccessRequested)
        put("appAccessGranted", state.appAccessGranted)
        put("appAccessRequested", state.appAccessRequested)
    }

    private fun reasonOf(data: JsonObject): String? =
        data["reason"].textValue()?.trim()?.takeIf { it.isNotEmpty() }?.take(REASON_LIMIT)

    private fun shareText(data: JsonObject): String? =
        listOfNotNull(data["text"].textValue()?.takeIf { it.isNotEmpty() }, data["link"].textValue()?.takeIf { it.isNotEmpty() })
            .takeIf { it.isNotEmpty() }
            ?.joinToString("\n")

    private fun kindOf(method: String) =
        if (method.startsWith("WebAppSecure")) WebAppStorageKind.Secure else WebAppStorageKind.Device

    private fun send(document: Int, method: String, data: JsonObject, private: Boolean) {
        if (document != generation) return
        if (private && !config().hasPrivateWebAppBridge(botId.toString())) return
        deliver(method, data, private)
    }

    private inner class Call(val document: Int, val method: String, val requestId: String?, val private: Boolean) {
        fun status(status: String) = respond(mapOf("status" to JsonPrimitive(status)))

        fun respond(fields: Map<String, JsonElement>) {
            val body = LinkedHashMap<String, JsonElement>()
            requestId?.let { body["requestId"] = JsonPrimitive(it) }
            body.putAll(fields)
            send(document, method, JsonObject(body), private)
        }

        fun fail(reason: String, slug: String? = null) {
            if (requestId == null && (method != MOBILE_ID || !private)) return
            val code = "client.${slug ?: slugs[method] ?: "unsupported_method"}.$reason"
            send(document, method, buildJsonObject {
                requestId?.let { put("requestId", it) }
                putJsonObject("error") { put("code", code) }
            }, private)
        }
    }

    private inline fun Call.answer(build: JsonObjectBuilder.() -> Unit) =
        respond(buildJsonObject(build))

    companion object {
        const val GESTURE_WINDOW_MILLIS = 3_000L
        private const val REASON_LIMIT = 128
        private const val TOKEN_LIMIT = 1024
        private const val BIOMETRY = "biometry"
        const val CAMERA = "camera"
        const val MIC = "mic"
        private const val MOBILE_ID = "WebAppVerifyMobileId"
        private val privateMethods = setOf(MOBILE_ID, "WebAppVerifyTrustedDevice", "WebAppAntifraud", "WebAppAntiFraud")

        private val orientations = setOf("portrait", "landscape")

        private val gestureGated = setOf(
            "WebAppMaxShare",
            "WebAppShare",
            "WebAppDownloadFile",
            "WebAppOpenLink",
            "WebAppOpenMaxLink",
        )

        private val silent = setOf(
            "WebAppReady",
            "WebAppStat",
            "WebAppUrlInterceptor",
            "WebAppNormalizedQrImageInterceptor",
            "WebAppBackButtonPressed",
        )

        private val slugs = mapOf(
            "WebAppReady" to "ready",
            "WebAppClose" to "close",
            "WebAppSetupBackButton" to "setup_back_button",
            "WebAppSetupClosingBehavior" to "setup_closing_behaviour",
            "WebAppBackButtonPressed" to "back_button_pressed",
            "WebAppSetupScreenCaptureBehavior" to "setup_screen_capture_behavior",
            "WebAppGetLaunchContext" to "launch_context",
            "WebAppGetViewportSize" to "get_viewport_size",
            "WebAppRequestPhone" to "request_phone",
            "WebAppOpenLink" to "open_link",
            "WebAppOpenMaxLink" to "open_max_link",
            "WebAppShare" to "web_app_share",
            "WebAppMaxShare" to "web_app_max_share",
            "WebAppDeviceStorageSaveKey" to "device_storage_save_key",
            "WebAppDeviceStorageGetKey" to "device_storage_get_key",
            "WebAppDeviceStorageClear" to "device_storage_clear",
            "WebAppSecureStorageSaveKey" to "secure_storage_save_key",
            "WebAppSecureStorageGetKey" to "secure_storage_get_key",
            "WebAppSecureStorageClear" to "secure_storage_clear",
            "WebAppBiometryGetInfo" to "biometry_get_info",
            "WebAppBiometryRequestAccess" to "biometry_request_access",
            "WebAppBiometryRequestAuth" to "biometry_request_auth",
            "WebAppBiometryUpdateToken" to "biometry_update_token",
            "WebAppBiometryOpenSettings" to "biometry_open_settings",
            "WebAppHapticFeedbackImpact" to "haptic_feedback_impact",
            "WebAppHapticFeedbackNotification" to "haptic_feedback_notification",
            "WebAppHapticFeedbackSelectionChange" to "haptic_feedback_selection_change",
            "WebAppDownloadFile" to "download_file",
            "WebAppOpenCodeReader" to "open_code_reader",
            "WebAppChangeScreenBrightness" to "change_screen_brightness",
            "WebAppNfcGetInfo" to "nfc_get_info",
            "WebAppNfcEmulateNfcTag" to "nfc_emulate_nfc_tag",
            "WebAppNfcOpenSystemSettings" to "nfc_open_system_settings",
            MOBILE_ID to "verify_mobile_id",
            "WebAppVerifyTrustedDevice" to "verify_trusted_device",
            "WebAppAntifraud" to "antifraud",
            "WebAppAntiFraud" to "antifraud",
            "WebAppOrientationLock" to "orientation_lock",
            "WebAppOrientationUnlock" to "orientation_unlock",
            "WebAppPermissionsGetInfo" to "permissions_get_info",
            "WebAppPermissionsRequestAccess" to "permissions_request_access",
            "WebAppPermissionsOpenSystemSettings" to "permissions_open_system_settings",
            "WebAppPermissionsOpenMaxSettings" to "permissions_open_max_settings",
        )
    }
}
