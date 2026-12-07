package io.lightine.tessera.mrz.parsing

import io.lightine.tessera.mrz.Specimens
import io.lightine.tessera.mrz.formats.Td3FormatSpec
import io.lightine.tessera.mrz.overwrite
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.time.Instant

class ParseResultDocumentOrNullTest {
    private val referenceTime = Instant.parse("2026-05-04T12:00:00Z")

    @Test
    fun success_returns_its_document() {
        val result = assertIs<ParseResult.Success>(MrzParser.parseTD3(Specimens.TD3, referenceTime = referenceTime))

        assertEquals(result.document, result.documentOrNull())
    }

    @Test
    fun partial_success_returns_its_document() {
        val tampered = Specimens.TD3.overwrite(Td3FormatSpec.documentNumberCheckDigit, "0")
        val result = assertIs<ParseResult.PartialSuccess>(MrzParser.parseTD3(tampered, referenceTime = referenceTime))

        assertEquals(result.document, result.documentOrNull())
    }

    @Test
    fun failure_returns_null() {
        val result =
            assertIs<ParseResult.Failure>(
                MrzParser.parse(listOf("not an mrz", "no format fits this"), referenceTime = referenceTime),
            )

        assertNull(result.documentOrNull())
    }
}
