package pw.komet.app.frontend.webapp

import pw.komet.app.backend.DeviceIdentity
import pw.komet.app.backend.sdk.SdkRuntime
import androidx.compose.runtime.produceState
import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Message
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.Window
import android.view.WindowManager
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import kolibri.sdk.ConfigServerDelta
import kolibri.sdk.hasPrivateWebAppBridge
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import pw.komet.app.R
import pw.komet.app.core.security.Biometrics
import pw.komet.app.data.media.GalleryPermissions
import pw.komet.app.data.webapp.AndroidMobileId
import pw.komet.app.data.webapp.WebAppDownloads
import pw.komet.app.data.webapp.WebAppLaunch
import pw.komet.app.data.webapp.WebAppPhone
import pw.komet.app.data.webapp.WebAppRepository
import pw.komet.app.frontend.LocalAccountSession
import pw.komet.app.frontend.chats.TextSharePickerScreen
import pw.komet.app.frontend.links.rememberMaxLinkOpener
import pw.komet.app.frontend.settings.QrScanScreen
import pw.komet.app.frontend.widgets.Haptics
import pw.komet.app.frontend.widgets.LocalScreenHidden
import pw.komet.app.frontend.widgets.LocalScreenNavigator
import pw.komet.app.frontend.widgets.LocalShowNotification
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols
import pw.komet.app.frontend.widgets.openExternalUrl
import pw.komet.app.ui.theme.UnboundedFontFamily

/**
 * A bot's mini app: a bar with the cross, the app's name and ⋮ with
 * Refresh (a fresh signed address, as MAX's — the old one is spent, and reloading it signed out), a 2 dp progress line, the page in a WebView with the system's own user agent (MAX
 * sets none), and MAX's error face with "Try again". [load] asks WEB_APP_INIT_DATA (160) for the
 * signed address; the page talks to [WebAppBridge] through `WebViewHandler.postEvent`, which a
 * document-start script defines only on the launch address's origin (Komet's choice over MAX's
 * `addJavascriptInterface`, which answers any page the WebView ends up on) and which reaches the
 * app through a `WebMessageListener` bound to that origin. A navigation off the origin leaves
 * for the browser, a new window too. Each account has a WebView profile of its own
 * (`webapp_<account>`), so cookies do not cross accounts or the
 * app's other web pages. Back is the page's while it shows its own back button, then the
 * page's history, then closing — after MAX's "Close application?" when the page asked for it.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebAppScreen(
    title: String,
    entryPoint: String,
    onClose: () -> Unit,
    digitalId: Boolean = false,
    load: suspend (WebAppRepository) -> WebAppLaunch,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val account = LocalAccountSession.current
    val navigator = LocalScreenNavigator.current
    val showNotification = LocalShowNotification.current
    val linkOpener = rememberMaxLinkOpener()
    val scope = rememberCoroutineScope()
    val cs = MaterialTheme.colorScheme
    val closeScreen by rememberUpdatedState(onClose)
    val asker = remember { WebAppAsker() }
    val handoff = if (digitalId) rememberDigitalIdHandoff() else null
    val leavePage by rememberUpdatedState<(String) -> Unit> { address ->
        if (!linkOpener.open(address)) {
            if (handoff != null) handoff(address) else openExternalUrl(context, address)
        }
    }

    var attempt by remember { mutableIntStateOf(0) }
    var launch by remember { mutableStateOf<WebAppLaunch?>(null) }
    var failed by remember { mutableStateOf(false) }
    var unsupported by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var menu by remember { mutableStateOf(false) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var bridge by remember { mutableStateOf<WebAppBridge?>(null) }
    var viewport by remember { mutableStateOf(0 to 0) }

    val strings = remember(context, title) { WebAppStrings.of(context, title) }

    LaunchedEffect(attempt) {
        failed = false
        launch = null
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER) ||
            !WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
        ) {
            unsupported = true
            return@LaunchedEffect
        }
        runCatching { load(account.webApps) }
            .onSuccess { if (WebAppOrigin.of(it.url) != null) launch = it else failed = true }
            .onFailure { failed = true }
    }

    var pendingPermission by remember { mutableStateOf<CompletableDeferred<Map<String, Boolean>>?>(null) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        pendingPermission?.complete(result)
        pendingPermission = null
    }
    var pendingFiles by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
    val fileLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        pendingFiles?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(result.resultCode, result.data))
        pendingFiles = null
    }
    var pendingSave by remember { mutableStateOf<CompletableDeferred<Uri?>?>(null) }
    val saveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        pendingSave?.complete(uri)
        pendingSave = null
    }

    suspend fun systemPermissions(names: List<String>): Boolean {
        if (names.all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }) return true
        val answer = CompletableDeferred<Map<String, Boolean>>()
        pendingPermission?.complete(emptyMap())
        pendingPermission = answer
        permissionLauncher.launch(names.toTypedArray())
        return answer.await().let { result -> names.all { result[it] == true || ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED } }
    }

    fun permissionNames(camera: Boolean, mic: Boolean) =
        listOfNotNull(Manifest.permission.CAMERA.takeIf { camera }, Manifest.permission.RECORD_AUDIO.takeIf { mic })

    suspend fun askAccess(botId: Long, camera: Boolean, mic: Boolean, reason: String?): Boolean {
        val storage = account.webApps.storage
        val wanted = listOfNotNull(WebAppBridge.CAMERA.takeIf { camera }, WebAppBridge.MIC.takeIf { mic })
        val known = wanted.all { storage.access(botId, it).second }
        val allowed = known || asker.ask(
            WebAppQuestion(
                title = strings.permissionsTitle,
                subtitle = reason ?: strings.permissionReason(camera, mic),
                accept = context.getString(R.string.attach_sheet_allow),
                decline = strings.biometryDecline,
            ),
        )
        wanted.forEach { storage.setAccess(botId, it, requested = true, granted = allowed) }
        if (!allowed) return false
        wanted.forEach { storage.setAccess(botId, "${it}_system", requested = true, granted = true) }
        if (systemPermissions(permissionNames(camera, mic))) return true
        val toSettings = asker.ask(
            WebAppQuestion(
                title = strings.permissionDenied(camera, mic),
                subtitle = null,
                accept = strings.goToSettings,
                decline = strings.cancel,
            ),
        )
        if (toSettings) context.startActivity(GalleryPermissions.appSettings(context))
        return false
    }

    val activity = remember(context) { context.findActivity() }
    val initialOrientation = remember { activity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
    DisposableEffect(Unit) {
        onDispose { activity?.requestedOrientation = initialOrientation }
    }

    val localDeviceId by produceState<String?>(null) {
        value = SdkRuntime.sessionDeviceId(context.applicationContext) ?: DeviceIdentity.deviceId(context.applicationContext)
    }
    val currentLaunch = launch
    var secure by remember(currentLaunch) { mutableStateOf(false) }
    if (secure && !LocalScreenHidden.current.value) {
        val window = activity?.window
        DisposableEffect(window) {
            window?.let(WebAppCapture::protect)
            onDispose { window?.let(WebAppCapture::release) }
        }
    }
    val host = remember(currentLaunch) {
        currentLaunch ?: return@remember null
        object : WebAppHost {
            val botId = currentLaunch.botId

            override fun close() = closeScreen()

            override fun restart() {
                attempt++
            }

            override fun viewport(): Pair<Int, Int> = viewport

            override val deviceId: String? get() = localDeviceId

            override suspend fun confirmPhone(): Boolean = asker.ask(
                WebAppQuestion(strings.phoneTitle, null, strings.phoneShare, strings.phoneDecline),
            )

            override suspend fun requestPhone(): WebAppPhone = account.webApps.requestPhone(botId)

            override suspend fun openLink(url: String, maxLink: Boolean) {
                leavePage(url)
            }

            override suspend fun share(text: String): Boolean {
                val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
                return runCatching { context.startActivity(Intent.createChooser(intent, null)) }.isSuccess
            }

            override suspend fun shareInApp(text: String): Boolean {
                val target = navigator ?: return false
                val done = CompletableDeferred<Boolean>()
                target.push("TextSharePicker") {
                    TextSharePickerScreen(text) { sent ->
                        target.pop()
                        done.complete(sent)
                    }
                }
                return done.await()
            }

            override fun haptic(kind: String) {
                when (kind) {
                    "heavy", "rigid" -> Haptics.longPress(view)
                    "medium" -> Haptics.medium(view)
                    "selection" -> Haptics.selection(view)
                    "error" -> scope.launch { Haptics.error(view) }
                    else -> Haptics.tap(view)
                }
            }

            override suspend fun download(url: String, name: String): Boolean {
                val fileName = WebAppDownloads.safeName(name)
                val confirmed = asker.ask(
                    WebAppQuestion(
                        strings.downloadTitle,
                        context.getString(R.string.web_app_download_subtitle, fileName),
                        strings.downloadAccept,
                        strings.cancel,
                    ),
                )
                if (!confirmed) return false
                val file = WebAppDownloads.fetch(context, url, fileName)
                val saved = when {
                    file == null -> false
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> WebAppDownloads.saveToDownloads(context, file, fileName)
                    else -> {
                        val answer = CompletableDeferred<Uri?>()
                        pendingSave = answer
                        saveLauncher.launch(fileName)
                        answer.await()?.let { WebAppDownloads.copyTo(context, file, it) } ?: run {
                            file.delete()
                            false
                        }
                    }
                }
                showNotification(context.getString(if (saved) R.string.web_app_download_saved else R.string.web_app_download_failed))
                return saved
            }

            override suspend fun scanCode(): String? {
                val target = navigator ?: return null
                val done = CompletableDeferred<String?>()
                target.push("QrScan") {
                    QrScanScreen(
                        onBack = {
                            target.pop()
                            done.complete(null)
                        },
                        anyCode = true,
                        title = title,
                    ) { code ->
                        target.pop()
                        done.complete(code)
                    }
                }
                return done.await()
            }

            override fun biometryTypes(): List<String> {
                if (!Biometrics.available(context)) return emptyList()
                val pm = context.packageManager
                return listOfNotNull(
                    "face".takeIf { Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && pm.hasSystemFeature(PackageManager.FEATURE_FACE) },
                    "finger".takeIf { pm.hasSystemFeature(PackageManager.FEATURE_FINGERPRINT) },
                ).ifEmpty { listOf("unknown") }
            }

            override suspend fun confirmBiometry(reason: String?): Boolean? = asker.ask(
                WebAppQuestion(strings.biometryTitle, reason ?: strings.biometryReason, strings.biometryAccept, strings.biometryDecline),
            )

            override suspend fun authenticate(reason: String?): Boolean =
                Biometrics.authenticate(context, reason ?: strings.biometryTitle, strings.cancel)

            override suspend fun openBiometrySettings(): Boolean? = asker.ask(
                WebAppQuestion(strings.biometrySettingsTitle, strings.biometryReason, strings.biometryAccept, strings.biometryDecline),
            )

            override fun lockOrientation(orientation: String?): String {
                val wanted = orientation ?: currentOrientation()
                activity?.requestedOrientation = if (wanted == "landscape") {
                    ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                } else {
                    ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                }
                return wanted
            }

            override fun unlockOrientation() {
                activity?.requestedOrientation = initialOrientation
            }

            override fun currentOrientation(): String =
                if (context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) "landscape" else "portrait"

            override suspend fun permission(what: String): WebAppPermissionState {
                val storage = account.webApps.storage
                val name = if (what == WebAppBridge.CAMERA) Manifest.permission.CAMERA else Manifest.permission.RECORD_AUDIO
                val available = what != WebAppBridge.CAMERA || context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)
                val system = ContextCompat.checkSelfPermission(context, name) == PackageManager.PERMISSION_GRANTED
                val (appRequested, appGranted) = storage.access(botId, what)
                return WebAppPermissionState(
                    available = available,
                    systemAccessGranted = system,
                    systemAccessRequested = system || storage.access(botId, "${what}_system").first,
                    appAccessGranted = appGranted,
                    appAccessRequested = appRequested,
                )
            }

            override suspend fun requestPermissions(camera: Boolean, mic: Boolean, reason: String?): Boolean =
                askAccess(botId, camera, mic, reason)

            override fun openSystemSettings() {
                context.startActivity(GalleryPermissions.appSettings(context))
            }

            override fun setScreenCaptureEnabled(enabled: Boolean) {
                secure = !enabled
            }

            private val mobileId = AndroidMobileId(context)
            override suspend fun mobileId(url: String): JsonObject = mobileId.verify(url)
        }
    }

    fun requestClose() {
        val current = bridge
        if (current?.confirmsClose != true) {
            closeScreen()
            return
        }
        scope.launch {
            val confirmed = asker.ask(
                WebAppQuestion(strings.closeTitle, strings.closeSubtitle, strings.closeAccept, strings.cancel, destructive = true),
            )
            if (confirmed) closeScreen()
        }
    }

    BackHandler {
        val current = bridge
        val page = webView
        when {
            current != null && current.handlesBack -> current.backPressed()
            page != null && page.canGoBack() -> page.goBack()
            else -> requestClose()
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(cs.surface)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)),
    ) {
        Row(
            Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = ::requestClose) { SymbolIcon(Symbols.close, color = cs.onSurface, size = 24.dp) }
            Text(
                title,
                color = cs.onSurface,
                fontSize = 18.sp,
                fontWeight = FontWeight.W600,
                fontFamily = UnboundedFontFamily,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
            )
            Box {
                IconButton(onClick = { menu = true }, enabled = launch != null) {
                    SymbolIcon(Symbols.more_vert, color = cs.onSurface, size = 24.dp)
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text(strings.refresh) },
                        leadingIcon = { SymbolIcon(Symbols.refresh, color = cs.onSurface, size = 22.dp) },
                        onClick = {
                            menu = false
                            attempt++
                        },
                    )
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(2.dp)) {
            if (progress > 0f && progress < 1f) {
                LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxSize(), trackColor = Color.Transparent)
            }
        }
        Box(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
                .imePadding(),
        ) {
            val shown = launch
            when {
                unsupported -> WebAppMessage(strings.unsupported, null, null)
                failed -> WebAppMessage(strings.errorTitle, strings.errorSubtitle, strings.errorRetry) { attempt++ }
                shown == null || host == null -> CircularProgressIndicator(
                    Modifier.size(36.dp).align(Alignment.Center),
                    color = cs.primary,
                    strokeWidth = 3.dp,
                )
                else -> key(shown) {
                    WebAppPage(
                        launch = shown,
                        accountId = account.accountId,
                        entryPoint = entryPoint,
                        host = host,
                        storage = account.webApps.storage,
                        config = account.webApps.digitalIdConfig,
                        onBridge = { bridge = it },
                        onWebView = { webView = it },
                        onProgress = { progress = it },
                        onViewport = { viewport = it },
                        onFailed = { failed = true },
                        onLeave = leavePage,
                        onPermission = { request ->
                            val camera = PermissionRequest.RESOURCE_VIDEO_CAPTURE in request.resources
                            val mic = PermissionRequest.RESOURCE_AUDIO_CAPTURE in request.resources
                            if (!camera && !mic) {
                                request.deny()
                            } else {
                                scope.launch {
                                    val granted = runCatching { askAccess(shown.botId, camera, mic, null) }.getOrDefault(false)
                                    val resources = request.resources.filter {
                                        (it == PermissionRequest.RESOURCE_VIDEO_CAPTURE && camera) ||
                                            (it == PermissionRequest.RESOURCE_AUDIO_CAPTURE && mic)
                                    }
                                    if (granted) request.grant(resources.toTypedArray()) else request.deny()
                                }
                            }
                        },
                        onFiles = { callback, params ->
                            pendingFiles?.onReceiveValue(null)
                            pendingFiles = callback
                            val started = runCatching { fileLauncher.launch(params.createIntent()) }.isSuccess
                            if (!started) {
                                callback.onReceiveValue(null)
                                pendingFiles = null
                            }
                            true
                        },
                    )
                }
            }
        }
    }
    WebAppQuestionSheet(asker)
}

@Composable
private fun WebAppMessage(title: String, subtitle: String?, action: String?, onAction: () -> Unit = {}) {
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxSize().padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        SymbolIcon(Symbols.warning, color = cs.onSurfaceVariant, size = 48.dp)
        Spacer(Modifier.height(16.dp))
        Text(title, color = cs.onSurface, fontSize = 18.sp, fontWeight = FontWeight.W600, textAlign = TextAlign.Center)
        subtitle?.let {
            Spacer(Modifier.height(8.dp))
            Text(it, color = cs.onSurfaceVariant, fontSize = 15.sp, textAlign = TextAlign.Center)
        }
        action?.let {
            Spacer(Modifier.height(20.dp))
            Button(onClick = onAction) { Text(it) }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun WebAppPage(
    launch: WebAppLaunch,
    accountId: Long,
    entryPoint: String,
    host: WebAppHost,
    storage: pw.komet.app.data.webapp.WebAppStorage,
    config: StateFlow<ConfigServerDelta>,
    onBridge: (WebAppBridge?) -> Unit,
    onWebView: (WebView?) -> Unit,
    onProgress: (Float) -> Unit,
    onViewport: (Pair<Int, Int>) -> Unit,
    onFailed: () -> Unit,
    onLeave: (String) -> Unit,
    onPermission: (PermissionRequest) -> Unit,
    onFiles: (ValueCallback<Array<Uri>>, WebChromeClient.FileChooserParams) -> Boolean,
) {
    val scope = rememberCoroutineScope()
    val origin = remember(launch) { WebAppOrigin.of(launch.url)!! }
    val access by config.collectAsStateWithLifecycle()
    val privateChannel = access.hasPrivateWebAppBridge(launch.botId.toString())
    val privateScript = remember(origin) { WebAppPrivateScript(origin) }
    val leave by rememberUpdatedState(onLeave)
    val permission by rememberUpdatedState(onPermission)
    val files by rememberUpdatedState(onFiles)
    val failed by rememberUpdatedState(onFailed)
    val progress by rememberUpdatedState(onProgress)
    var trusted by remember { mutableStateOf(false) }
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { context ->
            val webView = WebView(context)
            webView.layoutParams = ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT)
            WebAppProfiles.apply(webView, accountId)
            var pageBridge: WebAppBridge? = null
            val bridge = WebAppBridge(launch.botId, entryPoint, storage, host, config = { config.value }) { method, data, private ->
                if (!trusted || !WebAppOrigin.same(webView.url, origin)) return@WebAppBridge
                webView.evaluateJavascript(WebAppOrigin.deliveryScript(origin, method, data, private), null)
            }
            pageBridge = bridge
            webView.setTag(R.id.webapp_bridge, bridge)
            webView.setBackgroundColor(android.graphics.Color.TRANSPARENT)
            with(webView.settings) {
                javaScriptEnabled = true
                domStorageEnabled = true
                setSupportMultipleWindows(true)
                allowFileAccess = false
                allowContentAccess = false
            }
            WebViewCompat.addDocumentStartJavaScript(webView, WebAppOrigin.SHIM, setOf(origin))
            privateScript.update(webView, privateChannel)
            WebViewCompat.addWebMessageListener(webView, "__kometWebAppNative", setOf(origin)) { _, message, sourceOrigin, isMainFrame, _ ->
                if (!isMainFrame || !trusted || !WebAppOrigin.same(sourceOrigin.toString(), origin)) return@addWebMessageListener
                val raw = message.data ?: return@addWebMessageListener
                if (raw.length > 65_536) return@addWebMessageListener
                val args = runCatching { Json.parseToJsonElement(raw) as? JsonArray }.getOrNull() ?: return@addWebMessageListener
                if (args.size != 3) return@addWebMessageListener
                val name = (args[0] as? JsonPrimitive)?.contentOrNull ?: return@addWebMessageListener
                val data = args[1].let { if (it is JsonNull) null else (it as? JsonPrimitive)?.contentOrNull }
                val private = (args[2] as? JsonPrimitive)?.booleanOrNull ?: return@addWebMessageListener
                scope.launch { pageBridge?.handle(name, data, private) }
            }
            webView.setOnTouchListener { _: View, event: MotionEvent ->
                if (event.actionMasked == MotionEvent.ACTION_DOWN) pageBridge?.registerGesture()
                false
            }
            webView.addOnLayoutChangeListener { v, left, top, right, bottom, _, _, _, _ ->
                val density = v.resources.displayMetrics.density
                onViewport(((right - left) / density).toInt() to ((bottom - top) / density).toInt())
            }
            webView.webViewClient = object : WebViewClient() {
                @Deprecated("API 23")
                override fun shouldOverrideUrlLoading(view: WebView, url: String): Boolean = navigate(url)

                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    if (!request.isForMainFrame) return false
                    return navigate(request.url.toString())
                }

                private fun navigate(url: String): Boolean {
                    if (WebAppOrigin.same(url, origin)) return false
                    if (trusted) leave(url)
                    return true
                }

                override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                    trusted = WebAppOrigin.same(url, origin)
                    pageBridge?.documentStarted()
                }

                override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                    if (request.isForMainFrame) failed()
                }
            }
            webView.webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView, newProgress: Int) {
                    progress(newProgress / 100f)
                }

                override fun onPermissionRequest(request: PermissionRequest) {
                    if (!WebAppOrigin.same(request.origin.toString(), origin)) {
                        request.deny()
                        return
                    }
                    permission(request)
                }

                override fun onShowFileChooser(
                    webView: WebView,
                    filePathCallback: ValueCallback<Array<Uri>>,
                    fileChooserParams: FileChooserParams,
                ): Boolean = files(filePathCallback, fileChooserParams)

                override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
                    if (!trusted) return false
                    val transport = resultMsg.obj as? WebView.WebViewTransport ?: return false
                    val catcher = WebView(view.context)
                    catcher.webViewClient = object : WebViewClient() {
                        @Deprecated("API 23")
                        override fun shouldOverrideUrlLoading(view: WebView, url: String): Boolean = open(view, url)

                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                            open(view, request.url.toString())

                        private fun open(view: WebView, url: String): Boolean {
                            if (trusted) leave(url)
                            view.post { view.destroy() }
                            return true
                        }
                    }
                    transport.webView = catcher
                    resultMsg.sendToTarget()
                    return true
                }
            }
            onBridge(bridge)
            onWebView(webView)
            trusted = true
            bridge.documentStarted()
            webView.loadUrl(launch.url)
            webView
        },
        update = { privateScript.update(it, privateChannel) },
        onRelease = { webView ->
            trusted = false
            privateScript.remove()
            pageBridgeOf(webView)?.dispose()
            onBridge(null)
            onWebView(null)
            webView.stopLoading()
            webView.destroy()
        },
    )
}

private class WebAppPrivateScript(private val origin: String) {
    private var handler: ScriptHandler? = null

    fun update(page: WebView, enabled: Boolean) {
        if (enabled == (handler != null)) return
        val script = WebAppOrigin.privateChannelScript(origin, enabled)
        if (enabled) {
            handler = WebViewCompat.addDocumentStartJavaScript(page, script, setOf(origin))
        } else {
            remove()
        }
        if (WebAppOrigin.same(page.url, origin)) page.evaluateJavascript(script, null)
    }

    fun remove() {
        handler?.remove()
        handler = null
    }
}

internal object WebAppCapture {
    private const val Flag = WindowManager.LayoutParams.FLAG_SECURE
    private val owners = mutableMapOf<Window, Int>()

    fun protect(window: Window) {
        val count = owners[window] ?: 0
        if (count == 0) {
            if (window.attributes.flags and Flag != 0) return
            window.addFlags(Flag)
        }
        owners[window] = count + 1
    }

    fun release(window: Window) {
        val count = owners[window] ?: return
        if (count > 1) {
            owners[window] = count - 1
        } else {
            owners.remove(window)
            window.clearFlags(Flag)
        }
    }
}

private fun pageBridgeOf(webView: WebView): WebAppBridge? = webView.getTag(R.id.webapp_bridge) as? WebAppBridge

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
