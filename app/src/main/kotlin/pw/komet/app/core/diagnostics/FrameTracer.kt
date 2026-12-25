package pw.komet.app.core.diagnostics

import android.annotation.SuppressLint
import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.AtomicFile
import android.view.FrameMetrics
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.Window
import androidx.annotation.RequiresApi
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import pw.komet.app.BuildConfig
import pw.komet.app.core.config.DevSettings

internal object FrameTracer {
    const val ROUTE = "FrameTrace"
    enum class Status { Idle, Recording, Saving, SaveFailed }
    var status by mutableStateOf(Status.Idle)
        private set
    var report by mutableStateOf<FrameReport?>(null)
        private set
    private var capture: Capture? = null
    private val main = Handler(Looper.getMainLooper())
    private val timeout = Runnable { stop("time_limit") }
    private val fileLock = Any()
    val json = Json { encodeDefaults = true }
    private fun file(context: Context) = AtomicFile(File(context.filesDir, "frame-trace.json"))

    suspend fun load(context: Context) {
        if (report != null) return
        val saved = withContext(Dispatchers.IO) {
            synchronized(fileLock) {
                try { json.decodeFromString<FrameReport>(file(context).readFully().decodeToString()) }
                catch (_: IOException) { null }
                catch (_: IllegalArgumentException) { null }
            }
        }
        if (report == null) report = saved
    }

    @RequiresApi(24)
    fun start(window: Window) {
        if (status == Status.Recording || status == Status.Saving) return
        capture = Capture(window)
        status = Status.Recording
        main.postDelayed(timeout, 120_000L)
    }

    @SuppressLint("NewApi")
    fun stop(reason: String = "manual") {
        val session = capture ?: return
        capture = null
        main.removeCallbacks(timeout)
        status = Status.Saving
        session.finish(reason) { result ->
            val saved = try {
                synchronized(fileLock) {
                    val store = file(session.context)
                    val stream = store.startWrite()
                    try {
                        stream.write(json.encodeToString(result).encodeToByteArray())
                        store.finishWrite(stream)
                    } catch (failure: Exception) {
                        store.failWrite(stream)
                        throw failure
                    }
                }
                true
            } catch (_: IOException) { false }
            main.post {
                report = result
                status = if (saved) Status.Idle else Status.SaveFailed
            }
        }
    }

    @SuppressLint("NewApi")
    fun leaving(window: Window) { if (capture?.owner === window) stop("background") }

    @SuppressLint("NewApi")
    fun screen(name: String) { capture?.screen(name) }

    @SuppressLint("NewApi")
    fun action(control: String, phase: String) { capture?.actions?.add(control, phase, System.nanoTime()) }

    @SuppressLint("NewApi")
    fun scrolling(name: String): () -> Unit = capture?.scrolling(name) ?: {}

    @SuppressLint("NewApi")
    fun touch(event: MotionEvent) { capture?.touch(event) }

    @SuppressLint("NewApi")
    fun overlay(name: String, window: Window?): () -> Unit = capture?.overlay(name, window) ?: {}
}

@RequiresApi(24)
private class Capture(val owner: Window) {
    val context: Context = owner.context.applicationContext
    private val start = System.nanoTime()
    val actions = TraceActions(start)
    private val epoch = System.currentTimeMillis()
    private val fpsOverlay = DevSettings.fpsOverlay
    private val worker = HandlerThread("Komet frame metrics").apply { start() }
    private val handler = Handler(worker.looper)
    private val samples = ArrayList<FrameSample>()
    private var dropped = 0
    private val marks = mutableListOf(TraceMark(start, FrameTracer.ROUTE, "none"))
    private var base = FrameTracer.ROUTE
    private val overlays = mutableListOf<Overlay>()
    private class Overlay(val name: String, val window: Window?)
    private val scrolls = mutableMapOf<Any, String>()
    private var gesture = "none"
    private var downX = 0f
    private var downY = 0f
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private lateinit var observed: Window
    private lateinit var listener: Window.OnFrameMetricsAvailableListener
    private var segment = 0
    private var finished = false
    private val displays = context.getSystemService(DisplayManager::class.java)
    @Volatile private var hz = rate(owner)
    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(id: Int) = Unit
        override fun onDisplayRemoved(id: Int) = Unit
        override fun onDisplayChanged(id: Int) {
            if (observed.decorView.display?.displayId == id) hz = rate(observed)
        }
    }

    init {
        attach(owner)
        displays.registerDisplayListener(displayListener, Handler(Looper.getMainLooper()))
    }

    private fun rate(window: Window) = window.decorView.display?.refreshRate?.takeIf { it.isFinite() && it > 0 } ?: 60f

    private fun attach(window: Window) {
        observed = window
        hz = rate(window)
        val id = ++segment
        listener = Window.OnFrameMetricsAvailableListener { _, metrics, lost ->
            dropped += lost
            fun m(key: Int) = metrics.getMetric(key)
            val total = m(FrameMetrics.TOTAL_DURATION)
            if (total <= 0) return@OnFrameMetricsAvailableListener
            val vsync = if (Build.VERSION.SDK_INT >= 26) m(FrameMetrics.INTENDED_VSYNC_TIMESTAMP) else -1
            samples.add(FrameSample(if (vsync > 0) vsync else System.nanoTime() - total, total,
                if (Build.VERSION.SDK_INT >= 31) m(FrameMetrics.DEADLINE) else -1, hz, id, lost,
                m(FrameMetrics.FIRST_DRAW_FRAME) == 1L, m(FrameMetrics.UNKNOWN_DELAY_DURATION),
                m(FrameMetrics.INPUT_HANDLING_DURATION), m(FrameMetrics.ANIMATION_DURATION), m(FrameMetrics.LAYOUT_MEASURE_DURATION),
                m(FrameMetrics.DRAW_DURATION), m(FrameMetrics.SYNC_DURATION), m(FrameMetrics.COMMAND_ISSUE_DURATION),
                m(FrameMetrics.SWAP_BUFFERS_DURATION), if (Build.VERSION.SDK_INT >= 31) m(FrameMetrics.GPU_DURATION) else -1))
        }
        window.addOnFrameMetricsAvailableListener(listener, handler)
    }

    fun screen(name: String) { base = name; mark() }

    fun scrolling(name: String): () -> Unit {
        val token = Any()
        scrolls[token] = name
        mark()
        return {
            if (!finished) {
                scrolls.remove(token)
                mark()
            }
        }
    }

    fun overlay(name: String, window: Window?): () -> Unit {
        val entry = Overlay(name, window)
        overlays.add(entry)
        selectWindow()
        return {
            if (!finished && overlays.remove(entry)) selectWindow()
        }
    }

    private fun selectWindow() {
        val next = overlays.lastOrNull { it.window != null }?.window ?: owner
        if (next !== observed) {
            observed.removeOnFrameMetricsAvailableListener(listener)
            attach(next)
            gesture = "none"
        }
        mark()
    }

    fun touch(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = event.x; downY = event.y; gesture = "touch" }
            MotionEvent.ACTION_MOVE -> {
                if (gesture != "touch" || (kotlin.math.abs(event.x - downX) < slop && kotlin.math.abs(event.y - downY) < slop)) return
                gesture = "drag"
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> gesture = "none"
            else -> return
        }
        mark()
    }

    private fun mark() {
        val name = overlays.lastOrNull()?.name ?: base
        val activity = if (name in scrolls.values) "scroll" else gesture
        val previous = marks.last()
        if (previous.screen != name || previous.interaction != activity) marks.add(TraceMark(System.nanoTime(), name, activity))
    }

    fun finish(reason: String, save: (FrameReport) -> Unit) {
        finished = true
        val end = System.nanoTime()
        observed.removeOnFrameMetricsAvailableListener(listener)
        displays.unregisterDisplayListener(displayListener)
        handler.post {
            try {
                save(buildFrameReport(samples, marks, start, end, epoch, Build.MODEL, Build.VERSION.SDK_INT,
                    "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})", fpsOverlay, reason, dropped,
                    actions = actions.snapshot()))
            } finally { worker.quitSafely() }
        }
    }
}
