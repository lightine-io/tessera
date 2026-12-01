package io.lightine.tessera.mrz.camera

import io.lightine.tessera.mrz.parsing.ParseResult
import io.lightine.tessera.types.ExperimentalTesseraCameraApi
import io.lightine.tessera.types.vocabulary.DocumentCategory

/**
 * A reading refused under an app's intake rule (the set of [DocumentCategory] the app accepts): either the
 * reading is of a kind outside the set, or its kind could not be told at all. It carries no document value,
 * only which of the two refusals happened. [notAcceptedKind] returns `null` when there is no refusal.
 *
 * The SDK does not judge the document. This reports an observation about the kind of the reading against a
 * set the app chose; what to do about it is the app's decision.
 *
 * May gain members in a later release: an exhaustive `when` over it then stops compiling until the new
 * member is handled.
 *
 * Experimental: see [ExperimentalTesseraCameraApi].
 *
 * @since 1.2.0
 */
@ExperimentalTesseraCameraApi
public sealed interface NotAcceptedKind {
    /**
     * The reading is of [category], a kind the accepted set does not include.
     *
     * Two values are equal when their [category] is equal.
     *
     * @property category the broad category the reading was identified as.
     * @since 1.2.0
     */
    public class OfCategory(
        public val category: DocumentCategory,
    ) : NotAcceptedKind {
        override fun equals(other: Any?): Boolean = other is OfCategory && other.category == category

        override fun hashCode(): Int = category.hashCode()

        /** The category only; never a document value. */
        override fun toString(): String = "OfCategory(category=$category)"
    }

    /**
     * The SDK could not tell what kind of document this is (its broad category is `null`), and the app
     * limits the kinds it accepts, so the reading is refused like a kind outside the set. Never produced when
     * every [DocumentCategory] is accepted: such a reading is not filtered.
     *
     * @since 1.2.0
     */
    public object Unknown : NotAcceptedKind {
        override fun toString(): String = "Unknown"
    }
}

/**
 * The refusal of [decoded] under [acceptedDocumentTypes], or `null` when there is none.
 *
 * - A reading that did not parse ([ParseResult.Failure]) gives `null`: that is a read failure, not a kind.
 * - A reading whose category is not in [acceptedDocumentTypes] gives [NotAcceptedKind.OfCategory].
 * - A reading whose kind cannot be told (its broad category is `null`) gives [NotAcceptedKind.Unknown] when
 *   the app limits the kinds it accepts, and `null` when [acceptedDocumentTypes] holds every
 *   [DocumentCategory] (the SDK filters only on a kind it can name).
 * - A partial parse is judged like a full one, by the document it still holds.
 *
 * @param decoded the reading to judge.
 * @param acceptedDocumentTypes the categories the app accepts.
 * @return the refusal, or `null` when the reading is accepted or did not parse.
 * Experimental: see [ExperimentalTesseraCameraApi].
 *
 * @since 1.2.0
 */
@ExperimentalTesseraCameraApi
public fun notAcceptedKind(
    decoded: MrzScanResult.Decoded,
    acceptedDocumentTypes: Set<DocumentCategory>,
): NotAcceptedKind? {
    val document =
        when (val parse = decoded.parse) {
            is ParseResult.Success -> parse.document
            is ParseResult.PartialSuccess -> parse.document
            is ParseResult.Failure -> return null
        }
    val category = document.commonFields.documentType.broadCategory
    if (category != null) {
        return if (category in acceptedDocumentTypes) null else NotAcceptedKind.OfCategory(category)
    }
    // The camera can misread the first letter of the document code, and such a reading has no category: a
    // passports-only app must not let it through. With every category accepted there is nothing to compare.
    return if (acceptedDocumentTypes == DocumentCategory.entries.toSet()) null else NotAcceptedKind.Unknown
}
