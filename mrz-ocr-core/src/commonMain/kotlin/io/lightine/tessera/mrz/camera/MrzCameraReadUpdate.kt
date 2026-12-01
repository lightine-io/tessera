package io.lightine.tessera.mrz.camera

import io.lightine.tessera.types.ExperimentalTesseraCameraApi

/**
 * One step of a camera read: a frame was analysed, or an error that did not end the session came.
 * It holds no document value, and neither does its `toString()`.
 *
 * May gain members in a later release.
 *
 * Experimental: see [ExperimentalTesseraCameraApi].
 *
 * @property framesAnalysed How many results of frames the read has seen so far: a decoded frame, a
 *   frame with no MRZ found, and a frame the recognizer failed on all count. A capture error that is
 *   not about one frame (a camera that is in use by another app, for example) does not.
 * @property agreement How many frames agree on the leading reading so far, as of this update; 0
 *   before any frame parsed, and 0 on the update of a frame whose own reading is of a kind the app does
 *   not accept (see [notAccepted]). A number for showing progress: one misread frame can make it drop for
 *   one update.
 * @property threshold How many agreeing frames end the read: the setting [MrzCameraReadSettings.agreeingFrames].
 * @property quality The quality signals of the frame this update is about.
 * @property error The error of this update, when it did not end the session. An error that ends the
 *   session is an [MrzCameraReadEnding.CameraFailed], never an update.
 * @property notAccepted Set only on the update where frames agreed on a reading of a kind the app does
 *   not accept ([MrzCameraReadSettings.acceptedDocumentTypes]). The agreement starts again after it
 *   and the read goes on.
 * @since 1.2.0
 */
@ExperimentalTesseraCameraApi
public class MrzCameraReadUpdate internal constructor(
    public val framesAnalysed: Int,
    public val agreement: Int,
    public val threshold: Int,
    public val quality: ScanQuality?,
    public val error: CameraError?,
    public val notAccepted: NotAcceptedKind?,
) {
    /** Counts, quality signals and the error's code; never a document value. */
    override fun toString(): String =
        "MrzCameraReadUpdate(framesAnalysed=$framesAnalysed, agreement=$agreement/$threshold, quality=$quality, " +
            "error=${error?.code}, notAccepted=$notAccepted)"
}
