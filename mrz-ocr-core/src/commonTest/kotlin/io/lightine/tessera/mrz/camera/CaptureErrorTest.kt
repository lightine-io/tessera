package io.lightine.tessera.mrz.camera

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** [MrzScanResult.CaptureError.endsSession] and the older two-argument forms kept for compatibility. */
class CaptureErrorTest {
    private val quality = ScanQuality(mrzRegionFound = false, ocrConfidence = null, recognizedLineCount = 0)
    private val error = CameraError.CameraUnavailable("gone")

    @Test
    fun the_two_argument_constructor_says_the_session_did_not_end() {
        assertFalse(MrzScanResult.CaptureError(error, quality).endsSession)
    }

    @Test
    fun the_explicit_flag_is_kept() {
        assertTrue(MrzScanResult.CaptureError(error, quality, endsSession = true).endsSession)
        assertFalse(MrzScanResult.CaptureError(error, quality, endsSession = false).endsSession)
    }

    @Test
    fun copy_keeps_the_flag_and_the_old_copy_form_still_works() {
        val ended = MrzScanResult.CaptureError(error, quality, endsSession = true)
        val other = CameraError.CameraInUse("held")

        val changed = ended.copy(error = other)
        assertEquals(other, changed.error)
        assertTrue(changed.endsSession, "the two-argument copy keeps the flag")

        val flipped = ended.copy(endsSession = false)
        assertFalse(flipped.endsSession)
        assertEquals(error, flipped.error)
        assertEquals(quality, flipped.quality)
    }

    @Test
    fun equality_and_hash_code_include_the_flag() {
        val ended = MrzScanResult.CaptureError(error, quality, endsSession = true)
        assertEquals(ended, MrzScanResult.CaptureError(error, quality, endsSession = true))
        assertEquals(ended.hashCode(), MrzScanResult.CaptureError(error, quality, endsSession = true).hashCode())
        assertNotEquals(ended, MrzScanResult.CaptureError(error, quality, endsSession = false))
        assertNotEquals(ended, MrzScanResult.CaptureError(error, quality))
    }

    @Test
    fun the_components_are_error_quality_and_the_flag() {
        val (e, q, ends) = MrzScanResult.CaptureError(error, quality, endsSession = true)
        assertEquals(error, e)
        assertEquals(quality, q)
        assertTrue(ends)
    }
}
