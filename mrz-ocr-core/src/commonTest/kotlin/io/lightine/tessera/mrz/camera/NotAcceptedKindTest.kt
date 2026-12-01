package io.lightine.tessera.mrz.camera

import io.lightine.tessera.mrz.generation.GenerationResult
import io.lightine.tessera.mrz.generation.MrzGenerator
import io.lightine.tessera.mrz.parsing.MrzParser
import io.lightine.tessera.mrz.parsing.ParseResult
import io.lightine.tessera.types.ExperimentalTesseraCameraApi
import io.lightine.tessera.types.vocabulary.DocumentCategory
import io.lightine.tessera.types.vocabulary.Sex
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

/**
 * The app's intake rule, [notAcceptedKind]. Fixtures are built with the SDK's own generator from the
 * project's fictional specimen person (issuer UTO): a TD3 passport, a TD1 ID card, and a TD1 whose type code
 * starts with a digit, which has no broad category.
 */
@OptIn(ExperimentalTesseraCameraApi::class)
class NotAcceptedKindTest {
    private val referenceTime = Instant.parse("2026-05-04T12:00:00Z")
    private val all = DocumentCategory.entries.toSet()
    private val passportOnly = setOf(DocumentCategory.PASSPORT)

    private fun td1(documentType: String): List<String> =
        assertIs<GenerationResult.Success>(
            MrzGenerator.generateTD1(
                documentType = documentType,
                issuingState = "UTO",
                documentNumber = "T42000137",
                primaryIdentifier = "SPECIMEN",
                secondaryIdentifier = "ALEX MORGAN",
                nationality = "UTO",
                dateOfBirth = LocalDate(1990, 3, 15),
                sex = Sex.FEMALE,
                dateOfExpiry = LocalDate(2034, 3, 14),
                optionalData1 = "",
                optionalData2 = "",
            ),
        ).mrz

    private fun decoded(lines: List<String>): MrzScanResult.Decoded =
        MrzScanResult.Decoded(
            parse = MrzParser.parse(lines, referenceTime = referenceTime),
            recognizedText = RecognizedText(lines.map { RecognizedLine(it, null) }),
            quality = ScanQuality(mrzRegionFound = true, ocrConfidence = null, recognizedLineCount = lines.size),
        )

    private val idCard get() = decoded(td1("I"))
    private val uncategorized get() = decoded(td1("1"))

    @Test
    fun fixtures_have_the_kinds_the_tests_rely_on() {
        assertIs<ParseResult.Success>(idCard.parse)
        assertIs<ParseResult.Success>(uncategorized.parse)
    }

    @Test
    fun a_reading_that_did_not_parse_gives_no_refusal_under_any_set() {
        val failed = decoded(listOf("not an mrz line", "still not one"))
        assertIs<ParseResult.Failure>(failed.parse)
        assertNull(notAcceptedKind(failed, passportOnly))
        assertNull(notAcceptedKind(failed, all))
    }

    @Test
    fun a_category_in_the_set_is_accepted() {
        assertNull(notAcceptedKind(idCard, setOf(DocumentCategory.IDENTITY_CARD)))
        assertNull(notAcceptedKind(idCard, all))
    }

    @Test
    fun a_category_outside_the_set_is_refused_with_that_category() {
        val refusal = notAcceptedKind(idCard, passportOnly)
        assertEquals(NotAcceptedKind.OfCategory(DocumentCategory.IDENTITY_CARD), refusal)
    }

    @Test
    fun an_unknown_kind_is_refused_when_the_app_limits_the_set() {
        assertEquals(NotAcceptedKind.Unknown, notAcceptedKind(uncategorized, passportOnly))
        assertEquals(NotAcceptedKind.Unknown, notAcceptedKind(uncategorized, all - DocumentCategory.OTHER))
    }

    @Test
    fun an_unknown_kind_passes_when_every_category_is_accepted() {
        assertNull(notAcceptedKind(uncategorized, all))
    }

    @Test
    fun a_partial_success_is_judged_by_the_document_it_holds() {
        // A wrong check digit on the document number line: the reading parses with findings, not as a failure.
        val lines = td1("I")
        val broken = lines.toMutableList()
        val last = broken[1]
        broken[1] = last.substring(0, 5) + (if (last[5] == '1') '2' else '1') + last.substring(6)
        val partial = decoded(broken)
        assertTrue(partial.parse is ParseResult.PartialSuccess, "fixture must be a partial success: ${partial.parse}")
        assertEquals(NotAcceptedKind.OfCategory(DocumentCategory.IDENTITY_CARD), notAcceptedKind(partial, passportOnly))
        assertNull(notAcceptedKind(partial, setOf(DocumentCategory.IDENTITY_CARD)))
    }

    @Test
    fun the_refusal_types_compare_by_value_and_print_no_document_value() {
        assertEquals(NotAcceptedKind.OfCategory(DocumentCategory.VISA), NotAcceptedKind.OfCategory(DocumentCategory.VISA))
        assertEquals(
            NotAcceptedKind.OfCategory(DocumentCategory.VISA).hashCode(),
            NotAcceptedKind.OfCategory(DocumentCategory.VISA).hashCode(),
        )
        assertTrue(NotAcceptedKind.OfCategory(DocumentCategory.VISA) != NotAcceptedKind.OfCategory(DocumentCategory.OTHER))
        assertEquals("OfCategory(category=VISA)", NotAcceptedKind.OfCategory(DocumentCategory.VISA).toString())
        assertEquals("Unknown", NotAcceptedKind.Unknown.toString())
    }
}
