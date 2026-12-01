package io.lightine.tessera.mrz.camera

import io.lightine.tessera.types.ExperimentalTesseraCameraApi

/**
 * A camera read in progress, as the app sees it: it can be cancelled, and it says whether it ended.
 * [MrzCameraRead.start] hands one back.
 *
 * The read's updates and its one ending go to the [MrzCameraReadObserver] given when it started.
 * Exactly one ending comes. Without a timeout it comes only when frames agree, the camera fails or the app
 * cancels, so call [cancel] when the read is no longer wanted. After the ending the handle keeps nothing of
 * the read: not the observer, not the scanner, no reading.
 *
 * Experimental: see [ExperimentalTesseraCameraApi].
 *
 * @since 1.2.0
 */
@ExperimentalTesseraCameraApi
public interface MrzCameraReadHandle {
    /**
     * `true` once the read's ending is decided. The observer's `onEnding` is called in the same
     * step, so it is `true` from inside that call on. It is `false` between a call to [cancel] and the
     * moment the read acts on it.
     */
    public val isEnded: Boolean

    /**
     * Asks the read to end as [MrzCameraReadEnding.Cancelled]. The read acts on it in its own order
     * on its own thread, after every result it already has: a reading that was complete before the
     * call still ends the read as [MrzCameraReadEnding.Complete]. Safe to call more than once and
     * from any thread; a read that already ended stays as it ended.
     */
    public fun cancel()
}
