package io.lightine.tessera.mrz.camera

import io.lightine.tessera.telemetry.NoOpTelemetrySink
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Whether a [MrzScanResult.CaptureError] from the iOS scanner ended the session: a closed capture session
 * does, a "camera in use" interruption that AVFoundation recovers from does not.
 */
class CaptureErrorEndsSessionTest {
    @Test
    fun a_closed_capture_session_ends_the_session() =
        runBlocking {
            val frames = Channel<Int>(capacity = 1)
            frames.close(IllegalStateException("the capture session reported a runtime error"))
            val analyzer = MrzFrameAnalyzer<Int>(recognizer = { RecognizedText(emptyList()) }, telemetry = NoOpTelemetrySink)

            val results =
                withTimeoutOrNull(5_000L) {
                    analyzer
                        .scan(
                            flow { emitFrames(frames) { } },
                            captureErrorFor = { CameraError.CameraUnavailable(it.message ?: it.toString()) },
                        ).toList()
                }

            assertNotNull(results, "the scan ends instead of waiting forever")
            assertTrue(assertIs<MrzScanResult.CaptureError>(results.last()).endsSession)
        }

    @Test
    fun a_camera_in_use_interruption_does_not_end_the_session() {
        val result = cameraInUseInterruptionResult()

        assertFalse(result.endsSession)
        assertIs<CameraError.CameraInUse>(result.error)
        assertEquals(false, result.quality.mrzRegionFound)
    }
}
