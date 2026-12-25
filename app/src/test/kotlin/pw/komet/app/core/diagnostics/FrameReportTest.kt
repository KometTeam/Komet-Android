package pw.komet.app.core.diagnostics

import org.junit.Assert.*
import org.junit.Test

class FrameReportTest {
    private val ms = 1_000_000L
    private fun frame(start: Long, duration: Long = 5, budget: Long = 12, hz: Float = 120f,
                      segment: Int = 1, lost: Int = 0) = FrameSample(
        start * ms, duration * ms, budget * ms, hz, segment, lost, false, 0, 0, 0, 0, 0, 0, 0, 0, -1)

    private fun report(frames: List<FrameSample>, marks: List<TraceMark> = listOf(TraceMark(0, "Chats", "none")),
                       limit: Int = 10, api: Int = 33) =
        buildFrameReport(frames, marks, 0, 10_000 * ms, 0, "test", api, "test", false, "manual",
            frames.sumOf { it.dropped }, limit)

    @Test fun activeCadenceExcludesIdleAndMissingReports() {
        val result = report(listOf(frame(0), frame(10), frame(1000), frame(1020, lost = 3), frame(1030)))
        assertEquals(2, result.total.cadenceIntervals)
        assertEquals(100.0, result.total.activeFps!!, .001)
        assertEquals(3, result.droppedMetricReports)
        assertEquals(5.0, result.total.meanFrameMs, .001)
    }

    @Test fun ranksByMeanExcessUsingEachFramesOwnDeadline() {
        val marks = listOf(TraceMark(0, "Chats", "none"), TraceMark(8 * ms, "Appearance", "scroll"))
        val result = report(listOf(frame(0, 10, 8), frame(9, 24, 16, 60f), frame(25, 16, 16, 60f)), marks)
        assertEquals(listOf("Appearance", "Chats"), result.screens.map { it.screen })
        assertEquals(4.0, result.screens.first().meanOverrunMs, .001)
        assertEquals(24.0, result.total.p95FrameMs, .001)
        assertEquals(2, result.total.lateFrames)
        assertEquals("scroll", result.events.first { it.screen == "Appearance" }.interaction)
        assertEquals(2, result.framesByDisplayHz.size)
    }

    @Test fun gapAndDeadlineMissAreIndependentAndScrollingKeepsAStall() {
        val result = report(listOf(frame(0), frame(180), frame(190, segment = 2)),
            listOf(TraceMark(0, "Chat", "scroll")))
        assertEquals(0, result.total.lateFrames)
        assertEquals(180.0, result.events.single().frameIntervalMs!!, .001)
        assertTrue(result.events.single().cadenceGap)
        assertEquals(1, result.total.cadenceIntervals)
    }

    @Test fun oldDevicesAndBoundedLogPreserveTotals() {
        val result = report(listOf(frame(0, 20, -1), frame(10, 30, -1), frame(20, 40, -1)), limit = 1, api = 24)
        assertNull(result.total.activeFps)
        assertEquals(2, result.omittedEvents)
        assertEquals(3, result.total.lateFrames)
        assertEquals(40.0, result.total.worstFrameMs, .001)
        assertEquals(1000.0 / 120, result.events.single().budgetMs, .001)
        assertTrue(result.events.single().estimatedBudget)
        assertNull(result.events.single().gpuMs)
        assertNull(report(emptyList()).total.activeFps)
    }

    @Test fun timelineIncludesOnTimeFramesAcrossScreensAndKeepsIdleSecondsEmpty() {
        val marks = listOf(TraceMark(0, "Settings", "none"), TraceMark(8 * ms, "Chats", "none"))
        val result = report(listOf(frame(3000, 20), frame(4, 6), frame(999, 10), frame(1000, 4)), marks, limit = 1)
        assertEquals(3, result.schemaVersion)
        assertEquals(listOf(FrameSecond(0, 2, 8.0, 10.0), FrameSecond(1, 1, 4.0, 4.0),
            FrameSecond(3, 1, 20.0, 20.0)), result.seconds)
        assertEquals(result.total.frames, result.seconds.sumOf { it.frames })
    }

    @Test fun reportsFromBeforeTheTimelineCanStillBeRead() {
        val json = kotlinx.serialization.json.Json { encodeDefaults = true }
        val result = report(listOf(frame(5, 24)))
        val fields = json.encodeToJsonElement(FrameReport.serializer(), result) as kotlinx.serialization.json.JsonObject
        val oldJson = kotlinx.serialization.json.JsonObject(fields - "seconds" - "actions" + ("schemaVersion" to kotlinx.serialization.json.JsonPrimitive(1)))
        val old = json.decodeFromJsonElement(FrameReport.serializer(), oldJson)
        assertEquals(1, old.schemaVersion)
        assertTrue(old.seconds.isEmpty())
        assertTrue(old.actions.isEmpty())
        assertEquals(result.events, old.events)
    }

    @Test fun actionsRetainLastInputAndSeparateCommitsOnTheFrameClock() {
        val actions = TraceActions(100 * ms)
        actions.add("Appearance.accent", "input", 102 * ms)
        actions.add("Appearance.accent", "input", 112 * ms)
        actions.add("Appearance.accent", "apply", 462 * ms)
        actions.add("Appearance.surfaceTint", "input", 500 * ms)
        actions.add("Appearance.surfaceTint", "apply", 501 * ms)
        val result = buildFrameReport(listOf(frame(460, 50)), listOf(TraceMark(100 * ms, "Appearance", "none")),
            100 * ms, 1000 * ms, 0, "test", 36, "test", false, "manual", 0, actions = actions.snapshot())
        assertEquals(listOf(TraceAction("Appearance.accent", "input", 2.0, 12.0),
            TraceAction("Appearance.accent", "apply", 362.0, 362.0),
            TraceAction("Appearance.surfaceTint", "input", 400.0, 400.0),
            TraceAction("Appearance.surfaceTint", "apply", 401.0, 401.0)), result.actions)
        assertEquals(360.0, result.events.single().atMs, .001)
        val json = kotlinx.serialization.json.Json
        assertEquals(result, json.decodeFromString(FrameReport.serializer(), json.encodeToString(FrameReport.serializer(), result)))
    }
}
