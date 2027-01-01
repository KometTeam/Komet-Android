package pw.komet.app.frontend.webapp

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import pw.komet.app.R
import pw.komet.app.core.push.LaunchRequests
import pw.komet.app.core.security.AppLock
import pw.komet.app.data.media.GalleryPermissions
import pw.komet.app.frontend.LocalAccountSession
import pw.komet.app.frontend.links.rememberMaxLinkOpener
import pw.komet.app.frontend.widgets.LocalScreenHidden
import pw.komet.app.frontend.widgets.LocalScreenNavigator
import pw.komet.app.frontend.widgets.LocalShowNotification
import pw.komet.app.frontend.widgets.startIfPossible

@Composable
internal fun rememberDigitalIdOpener(entryPoint: String): () -> Unit {
    val apps = LocalAccountSession.current.webApps
    val title = stringResource(R.string.digital_id_title)
    val navigator = LocalScreenNavigator.current
    val links = rememberMaxLinkOpener(digitalIdEntryPoint = entryPoint)
    val handoff = rememberDigitalIdHandoff()
    return {
        val launch = apps.digitalIdLaunch()
        val botId = launch.botId
        if (botId != null) {
            navigator?.openMiniApp(botId, title, entryPoint, startParam = launch.startParam, digitalId = true)
        } else {
            launch.url?.let { if (!links.open(it)) handoff(it) }
        }
    }
}

@Composable
internal fun rememberDigitalIdHandoff(): (String) -> Unit {
    val context = LocalContext.current
    val show = LocalShowNotification.current
    val callbacks = LocalAccountSession.current.webApps.callbacks
    val revision by callbacks.revision.collectAsStateWithLifecycle()
    val locked by AppLock.locked.collectAsStateWithLifecycle()
    val hidden by LocalScreenHidden.current
    var pending by remember { mutableStateOf<Long?>(null) }
    var returned by remember { mutableStateOf(false) }
    var offered by remember { mutableStateOf(false) }
    val asker = remember { WebAppAsker() }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (pending != null) returned = true
    }
    LaunchedEffect(returned, revision, locked, hidden) {
        if (!returned || locked || hidden || offered) return@LaunchedEffect
        delay(600)
        if (pending != callbacks.revision.value || LaunchRequests.link.value != null) return@LaunchedEffect
        offered = true
        val settings = asker.ask(
            WebAppQuestion(
                title = context.getString(R.string.digital_id_title),
                subtitle = context.getString(R.string.digital_id_return_hint),
                accept = context.getString(R.string.digital_id_link_settings),
                decline = context.getString(R.string.web_app_cancel),
            ),
        )
        if (settings) context.openLinkSettings()
    }
    WebAppQuestionSheet(asker)
    return { url ->
        if (!context.openDigitalIdUrl(url)) {
            show(context.getString(R.string.digital_id_gosuslugi_link_failed))
        } else if (!offered) {
            pending = callbacks.revision.value
            returned = false
        }
    }
}

private fun Context.openLinkSettings() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val intent = Intent(Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS, Uri.parse("package:$packageName"))
        if (startIfPossible(intent)) return
    }
    startIfPossible(GalleryPermissions.appSettings(this))
}

private fun Context.openDigitalIdUrl(raw: String): Boolean {
    val uri = if (raw.startsWith("intent:", ignoreCase = true)) {
        runCatching { Intent.parseUri(raw, Intent.URI_INTENT_SCHEME).data }.getOrNull() ?: return false
    } else {
        Uri.parse(raw)
    }
    if (uri.scheme?.lowercase() !in handoffSchemes) return false
    val intent = Intent(Intent.ACTION_VIEW, uri)
        .addCategory(Intent.CATEGORY_BROWSABLE)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    return applicationContext.startIfPossible(intent)
}

private val handoffSchemes = setOf("https", "gosuslugi", "esia")
