package pw.komet.app.frontend.widgets

import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import pw.komet.app.core.diagnostics.FrameTracer

/** Follow the foreground rendering window when a Compose dialog owns its own renderer. */
@Composable
internal fun TraceOverlay(name: String) {
    if (FrameTracer.status != FrameTracer.Status.Recording) return
    val window = (LocalView.current.parent as? DialogWindowProvider)?.window
    DisposableEffect(window, name) {
        val release = FrameTracer.overlay(name, window)
        onDispose(release)
    }
}

/** The state remains active through a fling after the finger leaves the screen. */
@Composable
internal fun TraceScroll(name: String, state: ScrollableState) {
    if (FrameTracer.status != FrameTracer.Status.Recording || !state.isScrollInProgress || LocalScreenHidden.current.value) return
    DisposableEffect(name, state) {
        val release = FrameTracer.scrolling(name)
        onDispose(release)
    }
}
