package pw.komet.app.frontend.chats.chat.attach

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import androidx.core.os.CancellationSignal
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import pw.komet.app.R
import pw.komet.app.frontend.widgets.LocalShowNotification
import kotlin.coroutines.resume

/**
 * The original's `shareLocation`: location services must be on, the permission is asked when
 * it is missing, and the current position is taken — with the most precise provider the
 * permission allows, falling back to the last known fix when no fresh one comes in time.
 * Each refusal says why, in the original's words.
 */
@Composable
fun rememberLocationShare(onLocation: (latitude: Double, longitude: Double) -> Unit): () -> Unit {
    val deliver by rememberUpdatedState(onLocation)
    return rememberLocationFix(onStart = {}) { location -> location?.let { deliver(it.latitude, it.longitude) } }
}

/**
 * The same checks, with the fix handed over whole: [onStart] once the services are on and the
 * permission given (a fix is coming), then [onFix] with it, or null after saying it failed.
 */
@Composable
fun rememberLocationFix(onStart: () -> Unit, onFix: (Location?) -> Unit): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val showNotification = LocalShowNotification.current
    val start by rememberUpdatedState(onStart)
    val deliver by rememberUpdatedState(onFix)
    val enableText = stringResource(R.string.chat_media_send_enable_location)
    val deniedText = stringResource(R.string.chat_media_send_no_location_access)
    val failedText = stringResource(R.string.chat_media_send_location_failed)

    fun locate() {
        start()
        scope.launch {
            val location = CurrentLocation.take(context)
            if (location == null) showNotification(failedText)
            deliver(location)
        }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (CurrentLocation.permitted(context)) locate() else showNotification(deniedText)
    }
    return remember(context) {
        {
            when {
                !CurrentLocation.enabled(context) -> showNotification(enableText)
                CurrentLocation.permitted(context) -> locate()
                else -> permission.launch(CurrentLocation.permissions)
            }
        }
    }
}

internal object CurrentLocation {
    val permissions = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)

    private const val TIMEOUT_MILLIS = 15_000L

    private fun manager(context: Context) = context.getSystemService(LocationManager::class.java)

    fun enabled(context: Context): Boolean = manager(context)?.let(LocationManagerCompat::isLocationEnabled) == true

    fun permitted(context: Context): Boolean = permissions.any {
        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
    }

    private fun fine(context: Context): Boolean = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.ACCESS_FINE_LOCATION,
    ) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    suspend fun take(context: Context): Location? {
        val manager = manager(context) ?: return null
        if (!permitted(context)) return null
        val providers = buildList {
            if (fine(context)) add(LocationManager.GPS_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER)
        }.filter { runCatching { manager.isProviderEnabled(it) }.getOrDefault(false) }
        val fresh = providers.firstOrNull()?.let { provider ->
            withTimeoutOrNull(TIMEOUT_MILLIS) { current(context, manager, provider) }
        }
        return fresh ?: providers
            .mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }
            .maxByOrNull(Location::getTime)
    }

    @SuppressLint("MissingPermission")
    private suspend fun current(context: Context, manager: LocationManager, provider: String): Location? =
        suspendCancellableCoroutine { continuation ->
            val signal = CancellationSignal()
            continuation.invokeOnCancellation { signal.cancel() }
            runCatching {
                LocationManagerCompat.getCurrentLocation(
                    manager,
                    provider,
                    signal,
                    ContextCompat.getMainExecutor(context),
                ) { location -> if (continuation.isActive) continuation.resume(location) }
            }.onFailure { if (continuation.isActive) continuation.resume(null) }
        }
}
