package io.lightine.tessera.mrz.camera

import io.lightine.tessera.types.ExperimentalTesseraCameraApi

/**
 * Receives a camera read's updates and its one ending.
 *
 * Calls never overlap and come in order: every [onUpdate], then exactly one [onEnding], then nothing
 * more. All of them come from the dispatcher the read was started with
 * ([MrzCameraRead.start]), the main thread for the platform entry points; none comes before `start`
 * has returned when `start` is called on that thread. Return fast: the read waits for each call.
 *
 * Updates and endings hold no document values in their `toString()`. An [MrzCameraReadEnding.Complete]
 * and an [MrzCameraReadEnding.Partial] carry the reading itself, for the app to use; handle them
 * like any document data. An exception thrown by the observer is ignored and never changes the read.
 *
 * Experimental: see [ExperimentalTesseraCameraApi].
 *
 * @since 1.2.0
 */
@ExperimentalTesseraCameraApi
public interface MrzCameraReadObserver {
    /**
     * Progress of the read: a frame was analysed, or an error that did not end the session came.
     *
     * @param update Where the read is. It holds no document value.
     */
    public fun onUpdate(update: MrzCameraReadUpdate)

    /**
     * How the read ended. Called exactly once per read, after the last [onUpdate]. When it is called
     * the read has already stopped its scanner, so the app may start the scanner again, or start a new
     * read on it, from inside this call.
     *
     * @param ending The ending, with the reading when there is one.
     */
    public fun onEnding(ending: MrzCameraReadEnding)
}
