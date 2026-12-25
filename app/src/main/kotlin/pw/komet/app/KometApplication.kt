package pw.komet.app

import pw.komet.app.core.calls.CallManager
import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import pw.komet.app.data.storage.StorageJanitor
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import pw.komet.app.backend.session.SessionManager
import pw.komet.app.backend.session.SessionPhase
import pw.komet.app.core.coroutines.AppScope
import pw.komet.app.core.push.AppVisibility
import pw.komet.app.core.push.BackgroundConnection
import pw.komet.app.core.config.AppFonts
import pw.komet.app.core.config.AppearanceConfig
import pw.komet.app.core.config.ChatPreferences
import pw.komet.app.frontend.widgets.LottieSetup
import pw.komet.app.data.wallpaper.ChatWallpapers
import pw.komet.app.data.downloads.DownloadHistory
import pw.komet.app.core.security.AppLock
import pw.komet.app.data.media.MediaCipher

/**
 * The background connection exists only for a signed-in account: nothing of it starts while
 * the session is still loading or on the login screen, so the service's notification — and the
 * notification permission some firmwares ask for the moment one appears — come after sign-in.
 */
class KometApplication : Application(), ImageLoaderFactory {
    override fun onCreate() {
        super.onCreate()
        AppLock.install(this)
        CallManager.install(this)
        ChatPreferences.install(this)
        AppearanceConfig.install(this)
        AppFonts.install(this)
        ChatWallpapers.install(this)
        DownloadHistory.install(this)
        LottieSetup.install(this)
        AppVisibility.install { visible ->
            BackgroundConnection.onVisibilityChanged(this, visible, signedIn = signedIn())
            if (!visible) StorageJanitor.schedule(this)
        }
        StorageJanitor.schedule(this)
        AppScope.launch {
            SessionManager.phase
                .filter { it !is SessionPhase.Starting }
                .map { it is SessionPhase.SignedIn }
                .distinctUntilChanged()
                .collect { signedIn ->
                    if (signedIn) {
                        BackgroundConnection.signedIn(this@KometApplication)
                        BackgroundConnection.onVisibilityChanged(this@KometApplication, AppVisibility.visible.value, true)
                    } else {
                        BackgroundConnection.noAccount(this@KometApplication)
                    }
                }
        }
    }

    /** The app's image loader, whose disk cache is encrypted ([MediaCipher]). */
    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .diskCache {
            DiskCache.Builder()
                .directory(cacheDir.resolve("images"))
                .fileSystem(MediaCipher.fileSystem(this))
                .build()
        }
        .build()

    private fun signedIn(): Boolean = SessionManager.phase.value is SessionPhase.SignedIn
}
