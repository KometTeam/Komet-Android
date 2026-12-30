package pw.komet.app.core.calls

import androidx.camera.core.CameraState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(JUnit4::class)
class CallCameraErrorsTest {
    @Test
    fun criticalErrorsStopImmediatelyAndIdentifyTheCameraState() = runTest {
        val failures = mutableListOf<CallCameraError>()
        val errors = CallCameraErrors(this, failures::add)
        errors.update(CameraState.ERROR_CAMERA_DISABLED)
        errors.update(CameraState.ERROR_CAMERA_FATAL_ERROR)
        errors.update(CameraState.ERROR_DO_NOT_DISTURB_MODE_ENABLED)
        errors.update(CameraState.ERROR_STREAM_CONFIG)
        assertEquals(
            listOf(
                CallCameraError.ERROR_CAMERA_DISABLED,
                CallCameraError.ERROR_CAMERA_FATAL_ERROR,
                CallCameraError.ERROR_DO_NOT_DISTURB_MODE_ENABLED,
                CallCameraError.ERROR_STREAM_CONFIG,
            ),
            failures,
        )
    }

    @Test
    fun noFramesOrRecoverableErrorsDoNotStopCapture() = runTest {
        val errors = CallCameraErrors(this) { error("Unexpected stop: $it") }
        errors.update(null)
        advanceTimeBy(30_000)
        errors.update(CameraState.ERROR_OTHER_RECOVERABLE_ERROR)
        advanceTimeBy(30_000)
        errors.update(Int.MAX_VALUE)
        advanceTimeBy(30_000)
    }

    @Test
    fun ongoingContentionUsesOneDeadlineEvenWhenTheBusyCodeChanges() = runTest {
        val failures = mutableListOf<CallCameraError>()
        val errors = CallCameraErrors(this, failures::add)
        errors.update(CameraState.ERROR_CAMERA_IN_USE)
        advanceTimeBy(3_000)
        errors.update(CameraState.ERROR_MAX_CAMERAS_IN_USE)
        advanceTimeBy(1_999)
        assertTrue(failures.isEmpty())
        advanceTimeBy(1)
        runCurrent()
        assertEquals(listOf(CallCameraError.ERROR_MAX_CAMERAS_IN_USE), failures)
    }

    @Test
    fun recoveryClearsTheDeadlineAndLaterContentionGetsAFreshFiveSeconds() = runTest {
        val failures = mutableListOf<CallCameraError>()
        val errors = CallCameraErrors(this, failures::add)
        errors.update(CameraState.ERROR_MAX_CAMERAS_IN_USE)
        advanceTimeBy(4_999)
        errors.update(null)
        advanceTimeBy(5_001)
        errors.update(CameraState.ERROR_CAMERA_IN_USE)
        advanceTimeBy(2_000)
        errors.update(CameraState.ERROR_OTHER_RECOVERABLE_ERROR)
        advanceTimeBy(4_000)
        errors.update(CameraState.ERROR_CAMERA_IN_USE)
        advanceTimeBy(4_999)
        assertTrue(failures.isEmpty())
        advanceTimeBy(2)
        assertEquals(listOf(CallCameraError.ERROR_CAMERA_IN_USE), failures)
    }

    @Test
    fun aFatalErrorDoesNotWaitForAnExistingBusyTimer() = runTest {
        val failures = mutableListOf<CallCameraError>()
        val errors = CallCameraErrors(this, failures::add)
        errors.update(CameraState.ERROR_CAMERA_IN_USE)
        advanceTimeBy(1_000)
        errors.update(CameraState.ERROR_CAMERA_DISABLED)
        assertEquals(listOf(CallCameraError.ERROR_CAMERA_DISABLED), failures)
        advanceTimeBy(6_000)
        assertEquals(1, failures.size)
    }

    @Test
    fun closingTheCaptureScopeCancelsItsBusyTimer() = runTest {
        val capture = launch {
            coroutineScope {
                CallCameraErrors(this) { error("Stale stop: $it") }.update(CameraState.ERROR_CAMERA_IN_USE)
            }
        }
        advanceTimeBy(2_000)
        capture.cancel()
        advanceTimeBy(5_000)
    }
}
