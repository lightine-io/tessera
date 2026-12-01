package io.lightine.tessera.mrz.camera

import io.lightine.tessera.mrz.model.MrzDocument
import io.lightine.tessera.types.ExperimentalTesseraCameraApi

/**
 * How a camera read ended. Every read has exactly one ending.
 *
 * [Complete] and [Partial] say that frames agreed on a reading and how it parsed; they say nothing
 * about whether the document is genuine, and the SDK makes no such claim. The others say that the
 * camera failed, the app cancelled, or the time ran out. No ending's `toString()` carries document
 * values.
 *
 * May gain members in a later release: an exhaustive `when` over it then stops compiling until the new
 * member is handled. An `else` branch keeps it compiling without handling the new member.
 *
 * Experimental: see [ExperimentalTesseraCameraApi].
 *
 * @since 1.2.0
 */
@ExperimentalTesseraCameraApi
public sealed class MrzCameraReadEnding {
    /**
     * The required number of frames agreed on a reading that parsed, and the validator found no
     * validation failure in it (a parse result of [io.lightine.tessera.mrz.parsing.ParseResult.Success]).
     * The document is as read, verbatim.
     *
     * @property document The agreed document, as the parser read it.
     * @property decoded The frame that completed the agreement, with the parse and the recognized text.
     * @since 1.2.0
     */
    public class Complete internal constructor(
        public val document: MrzDocument,
        public val decoded: MrzScanResult.Decoded,
    ) : MrzCameraReadEnding() {
        /** `Complete(...)` with the parse variant and quality only; never a document value. */
        override fun toString(): String = "Complete($decoded)"
    }

    /**
     * The required number of frames agreed on a reading that parsed, but the validator found at least
     * one validation failure in it (a check digit that does not match, for example): a parse result of
     * [io.lightine.tessera.mrz.parsing.ParseResult.PartialSuccess]. The document is as read; the
     * failures are in the metadata of [decoded]'s parse.
     *
     * @property document The agreed document, as the parser read it.
     * @property decoded The frame that completed the agreement, with the parse and the recognized text.
     * @since 1.2.0
     */
    public class Partial internal constructor(
        public val document: MrzDocument,
        public val decoded: MrzScanResult.Decoded,
    ) : MrzCameraReadEnding() {
        /** `Partial(...)` with the parse variant and quality only; never a document value. */
        override fun toString(): String = "Partial($decoded)"
    }

    /**
     * The camera session ended with an error, or the result stream failed or finished by itself.
     *
     * @property error What failed. [CameraError] says what each member means; a result stream that
     *   failed or finished is reported as [CameraError.CameraUnavailable].
     * @since 1.2.0
     */
    public class CameraFailed internal constructor(
        public val error: CameraError,
    ) : MrzCameraReadEnding() {
        /** `CameraFailed(...)` with the error's code. */
        override fun toString(): String = "CameraFailed(${error.code})"
    }

    /**
     * The app cancelled the read by [MrzCameraReadHandle.cancel].
     *
     * @since 1.2.0
     */
    public class Cancelled internal constructor() : MrzCameraReadEnding() {
        override fun toString(): String = "Cancelled"
    }

    /**
     * The time limit of [MrzCameraReadSettings.timeoutMillis] passed before frames agreed.
     *
     * @since 1.2.0
     */
    public class TimedOut internal constructor() : MrzCameraReadEnding() {
        override fun toString(): String = "TimedOut"
    }
}
