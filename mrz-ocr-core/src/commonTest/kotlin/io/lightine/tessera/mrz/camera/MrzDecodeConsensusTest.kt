package io.lightine.tessera.mrz.camera

import io.lightine.tessera.mrz.parsing.MrzParser
import io.lightine.tessera.mrz.parsing.ParseResult
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.time.Instant

/**
 * Host tests for [MrzDecodeConsensus] — the frame-agreement gate that removes transient OCR misreads by
 * requiring the same parsed document on [threshold][MrzDecodeConsensus.threshold] frames before a reading is
 * confirmed. Synthetic MRZ only (the project's specimen); the "misread" fixture flips one filler
 * `<` in the name to `K`, reproducing the checksum-invisible `MORGAN<` → `MORGANK` misread the gate exists for.
 */
class MrzDecodeConsensusTest {
    private val referenceTime = Instant.parse("2026-05-04T12:00:00Z")

    // A well-formed TD3, and the same document with one filler in the given-name field misread as a letter.
    // The name is not covered by any check digit, so both parse to Success — indistinguishable except by
    // their (different) documents, which is exactly what consensus keys on.
    private val td3Line2 = "T220001293UTO9003152F3403141S98765432<<<<<20"
    private val td3Line1 = "P<UTOSPECIMEN<<ALEX<MORGAN<<<<<<<<<<<<<<<<<<"
    private val goodDecode = decode(td3Line1, td3Line2)
    private val misreadDecode = decode(td3Line1.replace("MORGAN<", "MORGANK"), td3Line2)

    private fun decode(
        line1: String,
        line2: String,
    ): MrzScanResult.Decoded =
        MrzScanResult.Decoded(
            parse = MrzParser.parse(listOf(line1, line2), referenceTime),
            recognizedText = RecognizedText(listOf(RecognizedLine(line1, null), RecognizedLine(line2, null))),
            quality = ScanQuality(mrzRegionFound = true, ocrConfidence = null, recognizedLineCount = 2),
        )

    @Test
    fun a_single_decode_does_not_confirm_under_the_default_threshold() {
        val verdict = MrzDecodeConsensus().offer(goodDecode)

        assertEquals(ConsensusVerdict.Gathering(agreement = 1, threshold = 2), verdict)
    }

    @Test
    fun the_threshold_th_agreeing_frame_confirms_that_reading() {
        val consensus = MrzDecodeConsensus(threshold = 3)

        assertIs<ConsensusVerdict.Gathering>(consensus.offer(goodDecode))
        assertIs<ConsensusVerdict.Gathering>(consensus.offer(goodDecode))
        val third = consensus.offer(goodDecode)

        val confirmed = assertIs<ConsensusVerdict.Confirmed>(third)
        assertEquals(goodDecode, confirmed.decoded)
        assertEquals(3, confirmed.agreement)
        assertEquals(1, confirmed.distinctReadings)
    }

    @Test
    fun a_transient_misread_between_correct_reads_never_wins() {
        val consensus = MrzDecodeConsensus(threshold = 3)

        // Correct, a one-off misread, then two more correct: the correct reading reaches 3 while the misread
        // stays a minority of one — the confirmed reading is the correct document, not MORGANK-style noise.
        consensus.offer(goodDecode)
        consensus.offer(misreadDecode)
        consensus.offer(goodDecode)
        val verdict = consensus.offer(goodDecode)

        val confirmed = assertIs<ConsensusVerdict.Confirmed>(verdict)
        assertEquals(goodDecode, confirmed.decoded)
        assertEquals(3, confirmed.agreement)
        assertEquals(2, confirmed.distinctReadings)
    }

    @Test
    fun threshold_one_confirms_the_first_decode() {
        val verdict = MrzDecodeConsensus(threshold = 1).offer(goodDecode)

        assertEquals(ConsensusVerdict.Confirmed(goodDecode, agreement = 1, distinctReadings = 1), verdict)
    }

    @Test
    fun reset_starts_a_new_round() {
        val consensus = MrzDecodeConsensus(threshold = 3)
        consensus.offer(goodDecode)
        consensus.offer(misreadDecode)

        consensus.reset()
        assertEquals(ConsensusVerdict.Gathering(agreement = 1, threshold = 3), consensus.offer(goodDecode))
        assertEquals(ConsensusVerdict.Gathering(agreement = 2, threshold = 3), consensus.offer(goodDecode))
        val afterReset = consensus.offer(goodDecode)

        assertEquals(ConsensusVerdict.Confirmed(goodDecode, agreement = 3, distinctReadings = 1), afterReset)
    }

    @Test
    fun once_confirmed_a_later_frame_still_reports_the_settled_reading() {
        val consensus = MrzDecodeConsensus(threshold = 1)
        consensus.offer(goodDecode)

        // A different reading offered after settling does not overturn or re-count it (the caller's own latch
        // normally stops offering, but the gate is idempotent regardless).
        val afterSettle = consensus.offer(misreadDecode)

        assertEquals(ConsensusVerdict.Confirmed(goodDecode, agreement = 1, distinctReadings = 1), afterSettle)
    }

    @Test
    fun a_failure_decode_carries_no_document_and_does_not_advance() {
        val failure = decode("GARBAGE", "NOT-AN-MRZ")
        assertIs<ParseResult.Failure>(failure.parse)
        val consensus = MrzDecodeConsensus(threshold = 3)

        consensus.offer(goodDecode)
        val verdict = consensus.offer(failure)

        // The failure did not count: the leading reading is still at one vote, not confirmed.
        assertEquals(ConsensusVerdict.Gathering(agreement = 1, threshold = 3), verdict)
    }

    @Test
    fun partial_success_decodes_of_one_document_agree_and_confirm() {
        // The document number's check digit (line 2, position 10) changed: the parse is a PartialSuccess
        // with a validation failure, and it still carries a document, so its frames count.
        val partial = decode(td3Line1, td3Line2.replaceRange(9, 10, "0"))
        assertIs<ParseResult.PartialSuccess>(partial.parse)
        val consensus = MrzDecodeConsensus()

        assertIs<ConsensusVerdict.Gathering>(consensus.offer(partial))
        val confirmed = assertIs<ConsensusVerdict.Confirmed>(consensus.offer(partial))
        assertEquals(partial, confirmed.decoded)
    }

    @Test
    fun a_non_positive_threshold_is_rejected() {
        assertFailsWith<IllegalArgumentException> { MrzDecodeConsensus(threshold = 0) }
    }
}
