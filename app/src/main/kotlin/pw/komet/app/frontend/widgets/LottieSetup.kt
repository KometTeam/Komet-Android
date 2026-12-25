package pw.komet.app.frontend.widgets

import pw.komet.app.data.media.LottieFrameCache
import android.content.Context
import android.os.Process
import com.airbnb.lottie.LottieCompositionFactory
import com.airbnb.lottie.LottieTask
import java.util.concurrent.Executors

/**
 * Lottie's process-wide defaults, set once at start. Its composition cache holds 20 entries,
 * fewer than one screen of the emoji panel, so every reopening and every scroll back parsed
 * the same JSON again (and broke the sharing of renderers, which is keyed by composition); and
 * it parses on an unbounded pool at normal priority, so opening the panel started dozens of
 * parser threads competing with the UI.
 */
object LottieSetup {
    fun install(context: Context) {
        LottieFrameCache.install(context)
        LottieCompositionFactory.setMaxCacheSize(COMPOSITIONS)
        LottieTask.EXECUTOR = Executors.newFixedThreadPool(PARSERS) { task ->
            Thread({
                Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
                task.run()
            }, "lottie-parse").apply { isDaemon = true }
        }
    }

    private const val COMPOSITIONS = 200
    private const val PARSERS = 2
}
