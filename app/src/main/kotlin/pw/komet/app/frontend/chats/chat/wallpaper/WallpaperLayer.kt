package pw.komet.app.frontend.chats.chat.wallpaper

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import coil.compose.AsyncImage
import kotlinx.coroutines.awaitCancellation
import pw.komet.app.data.wallpaper.ChatWallpaper
import pw.komet.app.data.wallpaper.WallpaperSettings
import java.io.File

/** A chat's photo behind its messages. */
@Composable
fun ChatWallpaperLayer(wallpaper: ChatWallpaper.Photo, modifier: Modifier = Modifier) {
    WallpaperPhotoLayer(File(wallpaper.path), wallpaper.settings, modifier)
}

/**
 * The original's `WallpaperImageLayer`: the picture cropped to fill, anchored across by
 * [WallpaperSettings.offsetX], blurred (σ 22) and moved with the phone — up to 20 dp each
 * way, grown 16 % so no edge shows — each easing in and out over 320 ms, under a black veil
 * of [WallpaperSettings.dim]. The tilt is read only while the screen is resumed, and only in
 * the graphics layer, so it redraws without recomposing. Deviation: below Android 12 there is
 * no blur — the platform has none to draw with.
 */
@Composable
fun WallpaperPhotoLayer(model: Any, settings: WallpaperSettings, modifier: Modifier = Modifier) {
    val blur by animateFloatAsState(if (settings.blur) BLUR_SIGMA else 0f, tween(TRANSITION_MILLIS, easing = EaseInOut), label = "wallpaperBlur")
    val motion by animateFloatAsState(if (settings.motion) 1f else 0f, tween(TRANSITION_MILLIS, easing = EaseInOut), label = "wallpaperMotion")
    val tilt = remember { TiltState() }
    if (settings.motion) {
        val context = LocalContext.current
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        LaunchedEffect(tilt) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                tilt.offset = Offset.Zero
                val stop = tilt.listen(context)
                try {
                    awaitCancellation()
                } finally {
                    stop()
                }
            }
        }
    }
    Box(modifier.fillMaxSize().clipToBounds()) {
        AsyncImage(
            model = model,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            alignment = BiasAlignment(settings.offsetX.coerceIn(-1f, 1f), 0f),
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val shift = MAX_SHIFT.toPx() * motion
                    translationX = tilt.offset.x * shift
                    translationY = tilt.offset.y * shift
                    val scale = 1f + (MOTION_SCALE - 1f) * motion
                    scaleX = scale
                    scaleY = scale
                }
                .let { if (blur > 0.05f) it.blur(((blur - 0.5f).coerceAtLeast(0f) / 0.57735f).dp, BlurredEdgeTreatment.Rectangle) else it },
        )
        if (settings.dim > 0f) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = settings.dim.coerceIn(0f, 1f))))
        }
    }
}

/**
 * Where gravity leans the phone, each axis -1..1, eased toward the newest reading by 12 % a
 * step as the original's — the screen tilted right moves the picture left.
 */
private class TiltState {
    var offset by mutableStateOf(Offset.Zero)

    fun listen(context: Context): () -> Unit {
        val manager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager ?: return {}
        val sensor = manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return {}
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val targetX = (-event.values[0] / GRAVITY).coerceIn(-1f, 1f)
                val targetY = (event.values[1] / GRAVITY).coerceIn(-1f, 1f)
                val previous = offset
                val next = Offset(
                    previous.x + (targetX - previous.x) * EASING,
                    previous.y + (targetY - previous.y) * EASING,
                )
                if ((next - previous).getDistance() * MAX_SHIFT.value < MIN_STEP) return
                offset = next
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
        return { manager.unregisterListener(listener) }
    }
}

private const val BLUR_SIGMA = 22f
private const val TRANSITION_MILLIS = 320
private const val MOTION_SCALE = 1.16f
private const val GRAVITY = 9.8f
private const val EASING = 0.12f
private const val MIN_STEP = 0.25f
private val MAX_SHIFT = 20.dp
