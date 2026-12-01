package io.lightine.tessera.mrz.camera

import io.lightine.tessera.types.ExperimentalTesseraCameraApi
import io.lightine.tessera.types.vocabulary.DocumentCategory
import kotlin.jvm.JvmOverloads

/**
 * How a camera read behaves. Every value has a default that suits an ordinary app: create it with
 * no arguments, or do not pass one at all.
 *
 * Kotlin callers use the constructor with named arguments; Java callers can use [Builder], which
 * also changes one value of an existing settings object without naming the others ([toBuilder]).
 *
 * Experimental: see [ExperimentalTesseraCameraApi].
 *
 * @property agreeingFrames How many frames in total must decode the same document before the read
 *   ends with it, at least 1; the default is 2 (the same as [MrzDecodeConsensus.DEFAULT_THRESHOLD]).
 *   The frames need not follow each other.
 * @property timeoutMillis How long the read may take, in milliseconds of plain elapsed time from
 *   `start`, after which it ends as [MrzCameraReadEnding.TimedOut]. The time goes on while the app
 *   is in the background; an app the system has suspended gets the ending when it runs again, and
 *   the time a sleeping device spends may not count. Positive; the default is [NO_LIMIT]: no timer.
 * @property acceptedDocumentTypes The kinds of document the app accepts, not empty; the default is
 *   every [DocumentCategory]. Frames that agree on a reading of another kind do not end the read:
 *   the update says so ([MrzCameraReadUpdate.notAccepted]) and the read goes on. A reading whose kind
 *   cannot be told is refused too, unless every category is accepted (see [notAcceptedKind]). The
 *   set is copied when the settings are made.
 * @throws IllegalArgumentException when [agreeingFrames] is less than 1, [timeoutMillis] is not
 *   positive, or [acceptedDocumentTypes] is empty.
 * @since 1.2.0
 */
@ExperimentalTesseraCameraApi
public class MrzCameraReadSettings
    @JvmOverloads
    @Throws(IllegalArgumentException::class)
    constructor(
        public val agreeingFrames: Int = MrzDecodeConsensus.DEFAULT_THRESHOLD,
        public val timeoutMillis: Long = NO_LIMIT,
        acceptedDocumentTypes: Set<DocumentCategory> = DocumentCategory.entries.toSet(),
    ) {
        /** The accepted kinds: a copy of the set that was passed in. */
        public val acceptedDocumentTypes: Set<DocumentCategory> = acceptedDocumentTypes.toSet()

        init {
            require(agreeingFrames >= 1) { "agreeingFrames must be at least 1, was $agreeingFrames" }
            require(timeoutMillis > 0) { "timeoutMillis must be positive, was $timeoutMillis" }
            require(this.acceptedDocumentTypes.isNotEmpty()) { "acceptedDocumentTypes must not be empty" }
        }

        /** The values, never document data. */
        override fun toString(): String =
            "MrzCameraReadSettings(agreeingFrames=$agreeingFrames, timeoutMillis=$timeoutMillis, " +
                "acceptedDocumentTypes=${this.acceptedDocumentTypes})"

        /**
         * A builder that starts from these values, so one value can change without naming the
         * others: `settings.toBuilder().agreeingFrames(3).build()`.
         *
         * @since 1.2.0
         */
        public fun toBuilder(): Builder =
            Builder()
                .agreeingFrames(agreeingFrames)
                .timeoutMillis(timeoutMillis)
                .acceptedDocumentTypes(acceptedDocumentTypes)

        /**
         * Builds [MrzCameraReadSettings] step by step, with the constructor's defaults.
         *
         * @since 1.2.0
         */
        @ExperimentalTesseraCameraApi
        public class Builder {
            private var agreeingFrames: Int = MrzDecodeConsensus.DEFAULT_THRESHOLD
            private var timeoutMillis: Long = NO_LIMIT
            private var acceptedDocumentTypes: Set<DocumentCategory> = DocumentCategory.entries.toSet()

            /** How many frames in total must decode the same document. */
            public fun agreeingFrames(count: Int): Builder = apply { agreeingFrames = count }

            /** How long the read may take, in milliseconds from its start. */
            public fun timeoutMillis(millis: Long): Builder = apply { timeoutMillis = millis }

            /** Removes the time limit: the same as [NO_LIMIT], which is the default. */
            public fun noTimeout(): Builder = apply { timeoutMillis = NO_LIMIT }

            /** The kinds of document the app accepts; the set is copied. */
            public fun acceptedDocumentTypes(types: Set<DocumentCategory>): Builder = apply { acceptedDocumentTypes = types.toSet() }

            /**
             * The settings.
             *
             * @throws IllegalArgumentException as the [MrzCameraReadSettings] constructor does.
             */
            @Throws(IllegalArgumentException::class)
            public fun build(): MrzCameraReadSettings = MrzCameraReadSettings(agreeingFrames, timeoutMillis, acceptedDocumentTypes)
        }

        /** The default values. */
        public companion object {
            /** The value of [timeoutMillis] that means no limit: [Long.MAX_VALUE]. */
            public const val NO_LIMIT: Long = Long.MAX_VALUE
        }
    }
