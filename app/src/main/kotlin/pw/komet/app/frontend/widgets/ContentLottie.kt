package pw.komet.app.frontend.widgets

import pw.komet.app.core.coroutines.LoggedFailures
import pw.komet.app.data.media.LottieFrameCache
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.RememberObserver
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.airbnb.lottie.LottieComposition
import com.airbnb.lottie.LottieDrawable
import com.airbnb.lottie.compose.LottieConstants
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlin.math.min
import kotlin.math.roundToInt
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import java.util.concurrent.ThreadFactory
import java.util.concurrent.atomic.AtomicBoolean

/**
 * A sticker's or an animated emoji's animation, drawn the way Telegram's `RLottieDrawable`
 * draws one: its frames are rendered into bitmaps by two background-priority threads, at the
 * animation's own rate capped by [maxFps], and the screen only draws the finished bitmap from a
 * layer of its own. The renderers yield to the UI and render threads; under load they drop
 * frames instead of taking them from the interface. Grids of dozens of cells (the panel) ask
 * for 30 fps, which halves both the rendering and the textures sent to the GPU each frame.
 *
 * Looping animations of the same composition, size and rate share one renderer, so an emoji in
 * "recent" and again in the full list renders once. A renderer runs only while the screen is
 * at least started and not covered by another one.
 */
@Composable
fun ContentLottie(
    composition: LottieComposition?,
    modifier: Modifier = Modifier,
    isPlaying: Boolean = true,
    iterations: Int = LottieConstants.IterateForever,
    maxFps: Int = 60,
    cacheKey: String? = null,
    onFinished: (() -> Unit)? = null,
) {
    var size by remember { mutableStateOf(IntSize.Zero) }
    val loop = iterations == LottieConstants.IterateForever
    val scale = min(1f, MAX_RENDER_DENSITY / LocalDensity.current.density)
    val handle = remember(composition, size, scale, isPlaying, loop, maxFps, cacheKey) {
        if (composition == null || size.width <= 0 || size.height <= 0) {
            null
        } else {
            val rendered = IntSize((size.width * scale).roundToInt().coerceAtLeast(1), (size.height * scale).roundToInt().coerceAtLeast(1))
            TrackHandle(LottieTracks.lookup(TrackKey(composition, rendered, isPlaying, loop, maxFps, cacheKey)))
        }
    }
    val track = handle?.track
    val hidden = LocalScreenHidden.current.value
    if (track != null) {
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        if (!hidden) LaunchedEffect(track) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                track.resume()
                try {
                    awaitCancellation()
                } finally {
                    track.pause()
                }
            }
        }
        if (onFinished != null && !loop) {
            val finished by rememberUpdatedState(onFinished)
            LaunchedEffect(track) {
                snapshotFlow { track.finished }.first { it }
                finished()
            }
        }
    }
    Spacer(
        modifier
            .onSizeChanged { size = it }
            .graphicsLayer()
            .drawBehind {
                val current = track ?: return@drawBehind
                current.frame.intValue
                val bitmap = current.front ?: return@drawBehind
                drawImage(
                    bitmap.asImageBitmap(),
                    dstOffset = IntOffset.Zero,
                    dstSize = IntSize(this.size.width.toInt(), this.size.height.toInt()),
                )
            },
    )
}

/** The rate for grids of many animations — the sticker and emoji panels, the reaction picker. */
const val GRID_FPS = 30

/**
 * Frames are rendered at no more than this many pixels per dp and scaled up when drawn: on a
 * 3x screen that is 44 % fewer pixels to render and to send to the GPU, which at these sizes
 * the eye does not tell apart.
 */
private const val MAX_RENDER_DENSITY = 2f

/**
 * Holds every content animation on its current frame while something moves under it — a grid
 * being scrolled or flung, the panel sliding — as Telegram pauses its emoji then: the motion
 * makes the animation invisible anyway, and the frame is when the interface needs the CPU.
 * An animation resumes where it stopped.
 */
object AnimationPause {
    private val holds = MutableStateFlow(0)

    val paused: Boolean get() = holds.value > 0

    fun hold() = holds.update { it + 1 }

    fun release() = holds.update { it - 1 }

    suspend fun awaitResumed() {
        holds.first { it <= 0 }
    }
}

/** Pauses content animations for as long as [moving] reads true. */
@Composable
fun PauseAnimationsWhile(moving: () -> Boolean) {
    val current by rememberUpdatedState(moving)
    LaunchedEffect(Unit) {
        var held = false
        try {
            snapshotFlow { current() }.collect { now ->
                if (now != held) {
                    if (now) AnimationPause.hold() else AnimationPause.release()
                    held = now
                }
            }
        } finally {
            if (held) AnimationPause.release()
        }
    }
}

private data class TrackKey(
    val composition: LottieComposition,
    val size: IntSize,
    val playing: Boolean,
    val loop: Boolean,
    val maxFps: Int,
    val cacheKey: String?,
)

/** Counts a track as used only once its composition is applied, so an abandoned one leaks nothing. */
private class TrackHandle(val track: LottieTrack) : RememberObserver {
    override fun onRemembered() = LottieTracks.retain(track)
    override fun onForgotten() = LottieTracks.release(track)
    override fun onAbandoned() = LottieTracks.dropIfUnused(track)
}

/** The renderers in use, looping ones shared by key; one hand-over pass per frame. Main thread only, except [publish]. */
private object LottieTracks {
    private val threads = ThreadFactory { task ->
        Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            task.run()
        }, "lottie-render").apply { isDaemon = true }
    }
    val scope = CoroutineScope(
        SupervisorJob() + Executors.newFixedThreadPool(RENDER_THREADS, threads).asCoroutineDispatcher() + LoggedFailures,
    )
    private val main = Handler(Looper.getMainLooper())
    private val shared = HashMap<TrackKey, LottieTrack>()
    private val ready = ConcurrentLinkedQueue<LottieTrack>()
    private val scheduled = AtomicBoolean(false)
    private val flipAll = Runnable {
        scheduled.set(false)
        while (true) {
            val track = ready.poll() ?: break
            track.flip()
        }
    }

    fun lookup(key: TrackKey): LottieTrack =
        if (key.loop) shared.getOrPut(key) { LottieTrack(key) } else LottieTrack(key)

    fun retain(track: LottieTrack) {
        track.references++
    }

    fun release(track: LottieTrack) {
        track.references--
        dropIfUnused(track)
    }

    fun dropIfUnused(track: LottieTrack) {
        if (track.references > 0) return
        track.stop()
        if (shared[track.key] === track) shared.remove(track.key)
    }

    fun publish(track: LottieTrack) {
        ready.add(track)
        if (scheduled.compareAndSet(false, true)) main.post(flipAll)
    }

    fun post(action: () -> Unit) {
        main.post(action)
    }

    private const val RENDER_THREADS = 2
}

/**
 * One animation being rendered. Three bitmaps take turns: the one on screen, the one the
 * screen showed before it (a frame may still be on its way to the GPU), and the one being
 * rendered. The renderer never runs more than one frame ahead, and every hand-over happens on
 * the main thread, so a bitmap is never written while a frame that shows it is being drawn.
 * The drawable is built on the renderer's thread: building its layer tree is real work.
 */
private class LottieTrack(val key: TrackKey) {
    var references = 0
    val frame = mutableIntStateOf(0)
    var finished by mutableStateOf(false)
        private set
    var front: Bitmap? = null
        private set

    private val size = key.size
    private val durationMs = key.composition.duration.coerceAtLeast(1f)
    private val frameMs = 1000f / key.composition.frameRate.coerceIn(1f, key.maxFps.toFloat())
    private val lock = Any()
    private val spares = ArrayDeque<Bitmap>()
    private var pending: Bitmap? = null
    private var retiring: Bitmap? = null
    private var allocated = 0
    private val spareReady = Channel<Unit>(Channel.CONFLATED)
    private var startedAt = SystemClock.uptimeMillis()
    private var shown = false
    private var drawable: LottieDrawable? = null
    private var running = 0
    private var job: Job? = null
    @Volatile private var stopped = false

    fun resume() {
        running++
        if (running == 1 && !finished && !stopped) job = LottieTracks.scope.launch { render() }
    }

    fun pause() {
        running--
        if (running == 0) {
            job?.cancel()
            job = null
        }
    }

    fun stop() {
        stopped = true
        job?.cancel()
        job = null
    }

    private suspend fun render() {
        val count = (durationMs / frameMs).roundToInt().coerceAtLeast(1)
        val fps = (1000f / frameMs).roundToInt()
        val file = key.cacheKey?.takeIf { key.loop && key.playing }
            ?.let { LottieFrameCache.fileFor(it, size.width, size.height, fps) }
        var reader = file?.let { LottieFrameCache.open(it, size.width, size.height, count) }
        var writer = if (reader == null && file != null) LottieFrameCache.writer(file, size.width, size.height) else null
        var recorded = 0
        val canvas = Canvas()
        try {
            while (currentCoroutineContext().isActive && !stopped) {
                val bitmap = takeSpare()
                if (bitmap == null) {
                    spareReady.receive()
                    continue
                }
                if (shown && AnimationPause.paused) {
                    val stoppedAt = SystemClock.uptimeMillis()
                    synchronized(lock) { spares.addFirst(bitmap) }
                    AnimationPause.awaitResumed()
                    startedAt += SystemClock.uptimeMillis() - stoppedAt
                    continue
                }
                shown = true
                val began = SystemClock.uptimeMillis()
                val elapsed = (began - startedAt).toFloat()
                val cached = reader
                val recording = writer
                when {
                    cached != null -> {
                        if (!cached.read(((elapsed / frameMs).toInt()) % count, bitmap)) {
                            cached.close()
                            reader = null
                            file?.delete()
                            draw(bitmap, canvas, (elapsed % durationMs) / durationMs)
                        }
                    }
                    recording != null -> {
                        draw(bitmap, canvas, recorded.toFloat() / count)
                        if (runCatching { recording.append(bitmap) }.isFailure) {
                            recording.abort()
                            writer = null
                            startedAt = SystemClock.uptimeMillis() - (recorded * frameMs).toLong()
                        } else {
                            recorded++
                            if (recorded == count) {
                                writer = null
                                if (recording.finish() && file != null) reader = LottieFrameCache.open(file, size.width, size.height, count)
                                startedAt = SystemClock.uptimeMillis()
                            }
                        }
                    }
                    else -> draw(
                        bitmap,
                        canvas,
                        when {
                            !key.playing -> 0f
                            key.loop -> (elapsed % durationMs) / durationMs
                            else -> (elapsed / durationMs).coerceAtMost(1f)
                        },
                    )
                }
                synchronized(lock) {
                    pending?.let(spares::addLast)
                    pending = bitmap
                }
                LottieTracks.publish(this)
                if (!key.playing || (!key.loop && elapsed >= durationMs)) {
                    LottieTracks.post { finished = true }
                    return
                }
                delay((frameMs - (SystemClock.uptimeMillis() - began)).toLong().coerceAtLeast(1L))
            }
        } finally {
            writer?.abort()
            reader?.close()
        }
    }

    /** Renders the vector animation at [progress]; the drawable is built here, on the render thread, the first time. */
    private fun draw(bitmap: Bitmap, canvas: Canvas, progress: Float) {
        val lottie = drawable ?: LottieDrawable().apply {
            setComposition(key.composition)
            setBounds(0, 0, size.width, size.height)
        }.also { drawable = it }
        bitmap.eraseColor(0)
        canvas.setBitmap(bitmap)
        lottie.progress = progress
        lottie.draw(canvas)
        canvas.setBitmap(null)
    }

    private fun takeSpare(): Bitmap? = synchronized(lock) {
        spares.removeFirstOrNull() ?: if (allocated < BUFFERS) {
            allocated++
            Bitmap.createBitmap(size.width, size.height, Bitmap.Config.ARGB_8888)
        } else {
            null
        }
    }

    fun flip() {
        if (stopped) return
        synchronized(lock) {
            val next = pending ?: return
            pending = null
            retiring?.let(spares::addLast)
            retiring = front
            front = next
        }
        frame.intValue++
        spareReady.trySend(Unit)
    }

    private companion object {
        const val BUFFERS = 3
    }
}
