package io.lightine.tessera.mrz.camera

import androidx.camera.core.CameraState
import io.lightine.tessera.telemetry.NoOpTelemetrySink
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Whether a [MrzScanResult.CaptureError] from the Android scanner ended the session: a failed camera
 * stream does, a recoverable camera state that CameraX retries does not.
 */
class CaptureErrorEndsSessionTest {
    @Test
    fun a_failed_camera_stream_ends_the_session() =
        runBlocking {
            val analyzer = MrzFrameAnalyzer<Unit>(recognizer = { RecognizedText(emptyList()) }, telemetry = NoOpTelemetrySink)
            val failing = flow<Unit> { throw IllegalStateException("camera could not be opened") }

            val results =
                analyzer
                    .scan(failing, captureErrorFor = { CameraError.CameraUnavailable(it.message ?: it.toString()) })
                    .toList()

            assertTrue(assertIs<MrzScanResult.CaptureError>(results.single()).endsSession)
        }

    @Test
    fun a_recoverable_camera_state_does_not_end_the_session() {
        val codes = listOf(CameraState.ERROR_CAMERA_IN_USE, CameraState.ERROR_MAX_CAMERAS_IN_USE, CameraState.ERROR_OTHER_RECOVERABLE_ERROR)
        for (code in codes) {
            val decision = assertIs<CameraStateDecision.Recoverable>(classifyCameraState(code, hasCameraPermission = true))

            val result = recoverableCaptureError(decision)

            assertFalse(result.endsSession, "code $code is retried by CameraX, so the session stays bound")
            assertEquals(decision.error, result.error)
            assertFalse(result.quality.mrzRegionFound)
        }
    }
}
