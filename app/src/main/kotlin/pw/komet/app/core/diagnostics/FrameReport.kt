package pw.komet.app.core.diagnostics

import kotlin.math.ceil
import kotlinx.serialization.Serializable

internal const val NS_PER_MS = 1_000_000.0
internal const val ACTIVE_GAP_NS = 100_000_000L

/** FrameMetrics values are copied before Android reuses the callback's metrics object. */
internal data class FrameSample(
    val start: Long, val duration: Long, val deadline: Long, val refreshHz: Float,
    val segment: Int, val dropped: Int, val firstDraw: Boolean,
    val unknownDelay: Long, val input: Long, val animation: Long, val layout: Long,
    val draw: Long, val sync: Long, val command: Long, val swap: Long, val gpu: Long,
)

internal data class TraceMark(val time: Long, val screen: String, val interaction: String)

@Serializable
internal data class TraceStats(
    val screen: String, val frames: Int, val activeFps: Double?, val cadenceIntervals: Int,
    val meanFrameMs: Double, val p95FrameMs: Double, val worstFrameMs: Double,
    val lateFrames: Int, val meanOverrunMs: Double, val maxOverrunMs: Double,
)

@Serializable
internal data class TraceEvent(
    val atMs: Double, val screen: String, val interaction: String, val refreshHz: Float,
    val durationMs: Double, val budgetMs: Double, val estimatedBudget: Boolean, val overrunMs: Double,
    val frameIntervalMs: Double?, val cadenceGap: Boolean, val firstDraw: Boolean,
    val startDelayMs: Double?, val inputMs: Double?, val animationMs: Double?, val layoutMs: Double?,
    val drawMs: Double?, val syncMs: Double?, val commandIssueMs: Double?, val swapMs: Double?, val gpuMs: Double?,
)

@Serializable
internal data class ScreenVisit(val atMs: Double, val screen: String)

/** Times on the same monotonic clock as TraceEvent.atMs. Consecutive inputs form one range. */
@Serializable
internal data class TraceAction(val control: String, val phase: String, val atMs: Double, val lastAtMs: Double)

internal class TraceActions(private val started: Long) {
    private val entries = mutableListOf<TraceAction>()

    fun add(control: String, phase: String, time: Long) {
        val atMs = (time - started) / NS_PER_MS
        val last = entries.lastOrNull()
        if (phase == "input" && last?.control == control && last.phase == phase) {
            entries[entries.lastIndex] = last.copy(lastAtMs = atMs)
        } else {
            entries.add(TraceAction(control, phase, atMs, atMs))
        }
    }

    fun snapshot(): List<TraceAction> = entries.toList()
}

@Serializable
internal data class FrameSecond(val second: Int, val frames: Int, val meanFrameMs: Double, val peakFrameMs: Double)

@Serializable
internal data class FrameReport(
    val schemaVersion: Int = 1, val startedAtEpochMs: Long, val durationMs: Long,
    val device: String, val androidApi: Int, val appVersion: String, val fpsOverlayEnabled: Boolean,
    val stopReason: String, val droppedMetricReports: Int, val omittedEvents: Int,
    val framesByDisplayHz: Map<String, Int>, val total: TraceStats, val screens: List<TraceStats>, val visits: List<ScreenVisit>,
    val events: List<TraceEvent>, val seconds: List<FrameSecond> = emptyList(),
    val actions: List<TraceAction> = emptyList(),
)

private class Totals {
    val durations = ArrayList<Long>()
    var late = 0
    var extra = 0L
    var worstExtra = 0L
    var intervals = 0
    var activeNs = 0L

    fun add(duration: Long, overrun: Long, interval: Long?) {
        durations.add(duration)
        if (overrun > 0) late++
        extra += overrun
        worstExtra = maxOf(worstExtra, overrun)
        if (interval != null) {
            intervals++
            activeNs += interval
        }
    }

    fun stats(screen: String): TraceStats {
        durations.sort()
        val n = durations.size
        val p95 = if (n == 0) 0L else durations[ceil(n * .95).toInt() - 1]
        return TraceStats(screen, n, if (activeNs > 0) intervals * 1e9 / activeNs else null, intervals,
            durations.sum() / NS_PER_MS / n.coerceAtLeast(1), p95 / NS_PER_MS,
            (durations.lastOrNull() ?: 0L) / NS_PER_MS, late, extra / NS_PER_MS / n.coerceAtLeast(1), worstExtra / NS_PER_MS)
    }
}

internal fun buildFrameReport(
    samples: List<FrameSample>, marks: List<TraceMark>, started: Long, ended: Long, epochMs: Long,
    device: String, api: Int, version: String, overlay: Boolean, reason: String, dropped: Int,
    eventLimit: Int = 1500, actions: List<TraceAction> = emptyList(),
): FrameReport {
    val all = Totals()
    val displayRates = mutableMapOf<String, Int>()
    val byScreen = mutableMapOf<String, Totals>()
    val events = ArrayDeque<TraceEvent>()
    val visits = mutableListOf<ScreenVisit>()
    val seconds = mutableListOf<FrameSecond>()
    var second = -1
    var count = 0
    var sum = 0L
    var peak = 0L
    fun finishSecond() {
        if (count > 0) seconds.add(FrameSecond(second, count, sum / NS_PER_MS / count, peak / NS_PER_MS))
    }
    var omitted = 0
    var markIndex = 0
    var previous: FrameSample? = null
    var previousMark: TraceMark? = null
    for (mark in marks) {
        if (mark.screen != visits.lastOrNull()?.screen) visits.add(ScreenVisit((mark.time - started) / NS_PER_MS, mark.screen))
    }
    for (frame in samples.sortedBy { it.start }) {
        if (frame.start !in started..ended || frame.duration <= 0) continue
        while (markIndex < marks.lastIndex && marks[markIndex + 1].time <= frame.start) markIndex++
        val mark = marks[markIndex]
        val prev = previous
        val interval = if (prev != null && prev.segment == frame.segment && frame.dropped == 0 &&
            frame.start > prev.start && api >= 26) frame.start - prev.start else null
        // Sparse redraws (e.g. a blinking cursor) are not a stream. Retain long gaps when
        // the preceding frame was still busy, or both ends belong to the same drag.
        val active = interval?.takeIf { it <= ACTIVE_GAP_NS || it <= (prev!!.duration + 1e9 / prev.refreshHz) ||
            (mark === previousMark && (mark.interaction == "drag" || mark.interaction == "scroll")) }
        val screenInterval = active?.takeIf { previousMark?.screen == mark.screen }
        val displayRate = frame.refreshHz.toString()
        displayRates[displayRate] = (displayRates[displayRate] ?: 0) + 1
        val period = (1e9 / frame.refreshHz).toLong()
        val budget = frame.deadline.takeIf { it > 0 } ?: period
        val overrun = (frame.duration - budget).coerceAtLeast(0)
        val frameSecond = ((frame.start - started) / 1_000_000_000L).toInt()
        if (frameSecond != second) {
            finishSecond()
            second = frameSecond
            count = 0
            sum = 0L
            peak = 0L
        }
        count++
        sum += frame.duration
        peak = maxOf(peak, frame.duration)
        all.add(frame.duration, overrun, active)
        byScreen.getOrPut(mark.screen, ::Totals).add(frame.duration, overrun, screenInterval)
        val gap = active != null && active > period * 1.5
        if (overrun > 0 || gap) {
            if (events.size == eventLimit) { events.removeFirst(); omitted++ }
            fun ms(ns: Long) = ns.takeIf { it >= 0 }?.div(NS_PER_MS)
            events.addLast(TraceEvent((frame.start - started) / NS_PER_MS, mark.screen, mark.interaction, frame.refreshHz,
                frame.duration / NS_PER_MS, budget / NS_PER_MS, frame.deadline <= 0, overrun / NS_PER_MS,
                interval?.div(NS_PER_MS), gap, frame.firstDraw, ms(frame.unknownDelay), ms(frame.input),
                ms(frame.animation), ms(frame.layout), ms(frame.draw), ms(frame.sync), ms(frame.command), ms(frame.swap), ms(frame.gpu)))
        }
        previous = frame
        previousMark = mark
    }
    finishSecond()
    val ranked = byScreen.map { (name, totals) -> totals.stats(name) }.sortedWith(
        compareByDescending<TraceStats> { it.meanOverrunMs }.thenByDescending { it.meanFrameMs }.thenBy { it.screen })
    return FrameReport(schemaVersion = 3, startedAtEpochMs = epochMs, durationMs = ((ended - started) / 1_000_000L),
        device = device, androidApi = api, appVersion = version, fpsOverlayEnabled = overlay, stopReason = reason,
        droppedMetricReports = dropped, omittedEvents = omitted, framesByDisplayHz = displayRates, total = all.stats("All"), screens = ranked,
        visits = visits, events = events.toList(), seconds = seconds, actions = actions)
}
