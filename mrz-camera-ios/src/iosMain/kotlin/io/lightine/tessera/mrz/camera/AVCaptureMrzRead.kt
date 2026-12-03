package io.lightine.tessera.mrz.camera

import io.lightine.tessera.types.ExperimentalTesseraCameraApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import platform.Foundation.NSThread
import kotlin.concurrent.Volatile

/**
 * Reads an MRZ with the camera on iPhone in one call: the iOS entry of [MrzCameraRead]. It starts the
 * read, waits until enough frames agree on one document, and tells your [MrzCameraReadObserver] how it
 * went. What a read does, and every one of its endings, is in [MrzCameraRead]; this page holds only what
 * is iOS's.
 *
 * Two forms:
 * - [start] with a scanner you made yourself, for example an [AVCaptureMrzScanner]. The read runs it and
 *   stops it at the ending, and never closes it: you made it, you close it.
 * - [start] with only an observer. The read makes its own [AVCaptureMrzScanner], runs it, and closes it at
 *   the ending. This is the shortest read, and the one most apps need.
 *
 * Both forms must be called on the main thread, once the app holds camera access. The read never asks for
 * it: a missing permission ends the read as [MrzCameraReadEnding.CameraFailed] with
 * [CameraError.PermissionDenied]. The read runs on the main thread, and so does every call to your observer;
 * none comes before `start` has returned, because the read begins on the next turn of the main queue.
 * [MrzCameraReadHandle.cancel] may be called from any thread.
 *
 * There is no lifecycle owner on iOS, so nothing ends the read when your screen goes away: call
 * [MrzCameraReadHandle.cancel] yourself, for example in `viewWillDisappear` or when the SwiftUI view
 * disappears. Dropping the handle does not stop the read.
 *
 * Experimental: see [ExperimentalTesseraCameraApi].
 *
 * @since 1.2.0
 */
@ExperimentalTesseraCameraApi
public object AVCaptureMrzRead {
    /**
     * Starts a camera read on a scanner your app made. Call it on the main thread.
     *
     * The read starts the scanner and stops it once at the ending, before the observer hears the ending,
     * and it never closes it. So your ending code can start the scanner again, or start a new read on it.
     * Use one read per scanner at a time.
     *
     * @throws IllegalStateException when called off the main thread; nothing has started then.
     *
     * @param scanner the scanner to run, for example an [AVCaptureMrzScanner]. Call its `enablePreview`
     *   and the like yourself, before or after this call.
     * @param observer receives the updates and the one ending, on the main thread.
     * @param settings how the read behaves; the default suits an ordinary app.
     * @return the handle of the read, to cancel it or ask whether it ended.
     * @since 1.2.0
     */
    public fun start(
        scanner: MrzCameraScanner,
        observer: MrzCameraReadObserver,
        settings: MrzCameraReadSettings = MrzCameraReadSettings(),
    ): MrzCameraReadHandle {
        // Checked before anything starts: a wrong-thread call must not leave a camera running that nothing watches.
        checkMainThread()
        return MrzCameraRead.start(scanner, observer, settings, Dispatchers.Main)
    }

    /**
     * Starts a camera read with a scanner of its own. Call it on the main thread.
     *
     * The read makes an [AVCaptureMrzScanner] with [ParsingMode.LENIENT] and every other constructor value at
     * its default, and closes it at the ending: first the scanner is closed, then the observer hears the
     * ending, so an exception from the close never stops the observer from hearing it. The scanner is not
     * yours to close. [AVCaptureMrzReadHandle.scanner] gives it to you for the live preview, the torch and
     * focus, until the read ends.
     *
     * LENIENT is the choice of this form, not of the scanner: the text recognizer can put a space inside an
     * MRZ line, and a space is never part of an MRZ, so the lenient mode removes it before it matches the line
     * shape, as the ready-made scanner screen does. A scanner you make yourself keeps its own mode (strict by
     * default); use the first form for that.
     *
     * There is no lifecycle owner on iOS: call [AVCaptureMrzReadHandle.cancel] when your screen goes away.
     * After the ending, the handle holds none of the scanner and the observer.
     *
     * If the scanner cannot be made, the read ends as [MrzCameraReadEnding.CameraFailed] with
     * [CameraError.CameraUnavailable], through the observer, like every other ending; this function does not
     * throw for it.
     *
     * @throws IllegalStateException when called off the main thread; nothing has started then.
     *
     * @param observer receives the updates and the one ending, on the main thread.
     * @param settings how the read behaves; the default suits an ordinary app.
     * @return the handle of the read: cancel it, ask whether it ended, or reach its scanner.
     * @since 1.2.0
     */
    public fun start(
        observer: MrzCameraReadObserver,
        settings: MrzCameraReadSettings = MrzCameraReadSettings(),
    ): AVCaptureMrzReadHandle = startOwned(observer, settings, AVCaptureScannerMaker)
}

private fun checkMainThread() {
    check(NSThread.isMainThread) { "AVCaptureMrzRead.start must be called on the main thread" }
}

/** Starts the short form with a given maker of the scanner: the seam the tests use. */
@ExperimentalTesseraCameraApi
internal fun startOwned(
    observer: MrzCameraReadObserver,
    settings: MrzCameraReadSettings,
    maker: OwnedScannerMaker,
): AVCaptureMrzReadHandle {
    // Checked before anything is made or started.
    checkMainThread()
    return AVCaptureMrzReadHandle().also { it.begin(observer, settings, maker) }
}

/**
 * A camera read that has its own scanner, from [AVCaptureMrzRead.start] with an observer only. It is the
 * [MrzCameraReadHandle] of the read, plus [scanner], so the preview, the torch and the focus stay reachable.
 *
 * After the ending the handle holds nothing of the read: [scanner] is `null`, and the observer is not kept
 * alive by it, so an app may keep the handle.
 *
 * Experimental: see [ExperimentalTesseraCameraApi].
 *
 * @since 1.2.0
 */
@ExperimentalTesseraCameraApi
public class AVCaptureMrzReadHandle internal constructor() : MrzCameraReadHandle {
    // The read's engine; set once, in begin, before start returns.
    @Volatile private var engine: MrzCameraReadHandle? = null

    // Let go at the ending. Touched on the main thread only, except [ownedScanner].
    @Volatile private var ownedScanner: MrzCameraScanner? = null
    private var userObserver: MrzCameraReadObserver? = null
    private var maker: OwnedScannerMaker? = null

    /**
     * The scanner this read made and runs, for [AVCaptureMrzScanner.enablePreview] and the like; `null` once
     * the read has ended, or when the scanner could not be made.
     *
     * The read begins on the next turn of the main queue, not inside `start`, and calls the scanner's `start`
     * only then. So, on the main thread, a call to `enablePreview` right after `start` returns is early
     * enough. Do not close the scanner: the read does, at the ending.
     */
    public val scanner: AVCaptureMrzScanner? get() = ownedScanner as? AVCaptureMrzScanner

    /** What the tests see of [scanner], whatever the scanner is. */
    internal val owned: MrzCameraScanner? get() = ownedScanner

    override val isEnded: Boolean get() = engine?.isEnded ?: false

    override fun cancel() {
        engine?.cancel()
    }

    internal fun begin(
        observer: MrzCameraReadObserver,
        settings: MrzCameraReadSettings,
        scannerMaker: OwnedScannerMaker,
    ) {
        userObserver = observer
        maker = scannerMaker
        val scanner: MrzCameraScanner =
            try {
                scannerMaker.make(ParsingMode.LENIENT).also { ownedScanner = it }
            } catch (failure: Exception) {
                // The read reports it as an ending, through the observer: start() never throws for it.
                FailingScanner(failure.message ?: "the camera scanner could not be made")
            }
        engine = MrzCameraRead.start(scanner, Forwarder(), settings, Dispatchers.Main)
    }

    /** Sits between the engine and the app: closes the scanner, then lets the app hear the ending. */
    private inner class Forwarder : MrzCameraReadObserver {
        override fun onUpdate(update: MrzCameraReadUpdate) {
            userObserver?.onUpdate(update)
        }

        override fun onEnding(ending: MrzCameraReadEnding) {
            val app = userObserver
            val scannerMaker = maker
            val made = ownedScanner
            ownedScanner = null
            userObserver = null
            maker = null
            try {
                if (made != null) scannerMaker?.close(made)
            } catch (ignored: Exception) {
                // A scanner that fails to close cannot change how the read ended, or keep the app from hearing it.
            }
            app?.onEnding(ending)
        }
    }
}

/** Makes and closes the scanner of the short form: the seam that lets a test use a fake. */
internal interface OwnedScannerMaker {
    fun make(mode: ParsingMode): MrzCameraScanner

    fun close(scanner: MrzCameraScanner)
}

/** The real maker: an [AVCaptureMrzScanner] with the given mode and every other value at its default. */
@OptIn(ExperimentalForeignApi::class)
internal object AVCaptureScannerMaker : OwnedScannerMaker {
    override fun make(mode: ParsingMode): MrzCameraScanner = AVCaptureMrzScanner(mode = mode)

    override fun close(scanner: MrzCameraScanner) {
        (scanner as? AutoCloseable)?.close()
    }
}

// Stands in for a scanner that could not be made: starting it throws, which the read reports as
// CameraFailed with CameraUnavailable.
private class FailingScanner(
    private val message: String,
) : MrzCameraScanner {
    override val results: Flow<MrzScanResult> = MutableSharedFlow()

    override fun start(): Unit = throw IllegalStateException(message)

    override fun stop() = Unit
}
