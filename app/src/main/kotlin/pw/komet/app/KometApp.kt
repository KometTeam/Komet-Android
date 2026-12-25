package pw.komet.app

import android.content.ContextWrapper
import android.content.res.Configuration
import android.content.res.Resources
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.util.Locale
import pw.komet.app.backend.session.SessionManager
import pw.komet.app.backend.session.SessionPhase
import pw.komet.app.core.diagnostics.FrameTracer
import androidx.compose.runtime.SideEffect
import pw.komet.app.core.config.DevSettings
import pw.komet.app.core.config.ThemeConfig
import pw.komet.app.core.storage.Settings
import pw.komet.app.frontend.LocalAccountSession
import pw.komet.app.frontend.LocalContactsRevision
import pw.komet.app.frontend.auth.AuthFlow
import pw.komet.app.frontend.auth.LoginSuccessScreen
import pw.komet.app.frontend.chats.ChatsShell
import pw.komet.app.frontend.lock.AppLockLayer
import pw.komet.app.frontend.widgets.FpsOverlay
import pw.komet.app.frontend.widgets.LocalShowNotification
import pw.komet.app.frontend.widgets.NotificationHost
import pw.komet.app.ui.theme.KometTheme
import pw.komet.app.ui.theme.ThemeRevealHost
import androidx.compose.runtime.DisposableEffect
import pw.komet.app.frontend.chats.chat.note.VideoNotePlayback
import pw.komet.app.frontend.chats.chat.note.FloatingVideoNote

@Composable
fun KometApp() {
    val context = LocalContext.current
    val localeTag by Settings.localeTag(context).collectAsState(initial = null)

    var themeLoaded by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        ThemeConfig.load(context)
        DevSettings.load(context)
        themeLoaded = true
    }

    ProvideAppLocale(localeTag) {
        KometTheme {
            ThemeRevealHost {
                NotificationHost {
                    if (!themeLoaded) {
                        BlankSurface()
                        return@NotificationHost
                    }
                    AppLockLayer { AppContent() }
                    if (DevSettings.fpsOverlay) {
                        FpsOverlay(Modifier.fillMaxSize())
                    }
                }
            }
        }
    }
}

@Composable
private fun AppContent() {
    val context = LocalContext.current
    val phase by SessionManager.phase.collectAsStateWithLifecycle()
    var celebratingSignIn by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { SessionManager.start(context) }
    val showNotification = LocalShowNotification.current
    val expiredNotice by SessionManager.expiredNotice.collectAsStateWithLifecycle()
    LaunchedEffect(expiredNotice) {
        expiredNotice?.let {
            showNotification(it)
            SessionManager.consumeExpiredNotice()
        }
    }

    val stage = when {
        phase is SessionPhase.Starting -> AppStage.Starting
        phase is SessionPhase.SignedIn && celebratingSignIn -> AppStage.LoginSuccess
        phase is SessionPhase.SignedIn -> AppStage.Chats
        else -> AppStage.Auth
    }

    if (stage != AppStage.Chats && FrameTracer.status == FrameTracer.Status.Recording) {
        SideEffect { FrameTracer.screen(stage.name) }
    }

    Crossfade(
        targetState = stage,
        animationSpec = tween(360, easing = CubicBezierEasing(0.215f, 0.61f, 0.355f, 1f)),
        label = "appStage",
    ) { current ->
        when (current) {
            AppStage.Starting -> BlankSurface()
            AppStage.Auth -> AuthFlow(onSignedIn = { celebratingSignIn = true })
            AppStage.LoginSuccess -> LoginSuccessScreen(onFinished = { celebratingSignIn = false })
            AppStage.Chats -> {
                val account = (phase as? SessionPhase.SignedIn)?.account
                if (account == null) {
                    BlankSurface()
                } else {
                    val contactsRevision = account.contacts.revision.collectAsState()
                    CompositionLocalProvider(
                        LocalAccountSession provides account,
                        LocalContactsRevision provides contactsRevision,
                    ) {
                        Box(Modifier.fillMaxSize()) {
                            ChatsShell(onLogout = { SessionManager.signOut(context) })
                            FloatingVideoNote()
                        }
                        DisposableEffect(account) {
                            onDispose { VideoNotePlayback.shared(context).stop() }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BlankSurface() {
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface))
}

@Composable
private fun ProvideAppLocale(tag: String?, content: @Composable () -> Unit) {
    if (tag == null) {
        content()
        return
    }
    val context = LocalContext.current
    val baseConfiguration = LocalConfiguration.current
    val localizedContext = remember(tag, context, baseConfiguration) {
        val configuration = Configuration(baseConfiguration)
        configuration.setLocale(Locale.forLanguageTag(tag))
        val localizedResources = context.createConfigurationContext(configuration).resources
        object : ContextWrapper(context) {
            override fun getResources(): Resources = localizedResources
        }
    }
    CompositionLocalProvider(
        LocalContext provides localizedContext,
        LocalConfiguration provides localizedContext.resources.configuration,
        content = content,
    )
}

private enum class AppStage { Starting, Auth, LoginSuccess, Chats }
