package io.lightine.tessera.mrz.camera

import io.lightine.tessera.mrz.parsing.ParseResult
import io.lightine.tessera.types.ExperimentalTesseraCameraApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.concurrent.Volatile
import kotlin.coroutines.coroutineContext
import kotlin.jvm.JvmOverloads
import kotlin.jvm.JvmStatic

/**
 * Reads an MRZ with the camera in one call: runs a [MrzCameraScanner], waits until enough frames
 * agree on one document, and tells the app how it went through a [MrzCameraReadObserver]. The
 * platform entry points that make the scanner for you follow; this is their shared engine, and it
 * works with any scanner.
 *
 * What a read does:
 * - It listens to [MrzCameraScanner.results] first, then calls [MrzCameraScanner.start], so no first
 *   result or error is lost.
 * - It ends exactly once, as one of [MrzCameraReadEnding]. Anything that arrives after the ending is
 *   dropped.
 * - At the ending it calls [MrzCameraScanner.stop] once, before the observer is told. It never closes the
 *   scanner: whoever made it closes it. So the app can call `start` on the scanner again, or start a new
 *   read on it, from inside [MrzCameraReadObserver.onEnding].
 * - A [MrzScanResult.CaptureError] whose `endsSession` is `true` ends the read as
 *   [MrzCameraReadEnding.CameraFailed]; any other one is an update and the read goes on. A custom scanner
 *   that reports a final error with the two-argument constructor says "not final": the read waits, and
 *   only [MrzCameraReadSettings.timeoutMillis] or [MrzCameraReadHandle.cancel] ends it.
 * - If [MrzCameraScanner.start] throws, or the result stream fails or finishes by itself, the read ends
 *   as [MrzCameraReadEnding.CameraFailed] with [CameraError.CameraUnavailable].
 * - It never asks for the camera permission: a missing permission is the scanner's
 *   [CameraError.PermissionDenied].
 * - It judges nothing about the document: frames agree on a parsed document, and the kinds the app does
 *   not accept ([MrzCameraReadSettings.acceptedDocumentTypes]) do not end the read.
 *
 * Use one read per scanner at a time. The scanner interface cannot tell whether a scanner is in use, and
 * the ending of a second read would stop the first one's session.
 *
 * Experimental: see [ExperimentalTesseraCameraApi].
 *
 * @since 1.2.0
 */
@ExperimentalTesseraCameraApi
public object MrzCameraRead {
    /**
     * Starts a camera read on [scanner].
     *
     * The read runs on [dispatcher], one step at a time, and every observer call comes from it, one at a
     * time. The platform entry points pass the main thread. Pass a dispatcher that queues its work,
     * not an immediate one such as `Dispatchers.Main.immediate`, so that no observer call comes before
     * this function has returned. The dispatcher must be able to run work until the read has ended; on one
     * that is closed, no ending can come. The caller must hold the camera permission first.
     *
     * Call [MrzCameraReadHandle.cancel] when the app no longer wants the read, for example when its screen
     * goes away. Dropping the handle does not stop the read: the camera goes on, and the read keeps the
     * observer alive until it ends.
     *
     * Swift code cannot make a dispatcher: it uses the Swift entry point of the platform package.
     *
     * @param scanner the scanner to run. It is started and stopped, never closed.
     * @param observer receives the updates and the one ending.
     * @param settings how the read behaves; the default suits an ordinary app.
     * @param dispatcher where the read runs and where the observer is called.
     * @return the handle of the read, to cancel it or ask whether it ended. Callable from any thread.
     */
    @JvmStatic
    @JvmOverloads
    public fun start(
        scanner: MrzCameraScanner,
        observer: MrzCameraReadObserver,
        settings: MrzCameraReadSettings = MrzCameraReadSettings(),
        dispatcher: CoroutineDispatcher,
    ): MrzCameraReadHandle = MrzCameraReadEngine(scanner, observer, settings, dispatcher).also { it.begin() }
}

/** The state machine of one read. Everything but [isEnded] and [cancel] runs on [scope], one step at a time. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
@ExperimentalTesseraCameraApi
private class MrzCameraReadEngine(
    scanner: MrzCameraScanner,
    observer: MrzCameraReadObserver,
    private val settings: MrzCameraReadSettings,
    dispatcher: CoroutineDispatcher,
) : MrzCameraReadHandle {
    private val scope = CoroutineScope(SupervisorJob() + dispatcher.limitedParallelism(1))
    private val consensus = MrzDecodeConsensus(settings.agreeingFrames)

    // Cleared at the ending: an app may keep the handle, and the handle must not keep its screen, the scanner
    // or a reading alive.
    private var scanner: MrzCameraScanner? = scanner
    private var observer: MrzCameraReadObserver? = observer

    @Volatile
    private var ended = false
    private var timer: Job? = null
    private var collector: Job? = null
    private var framesAnalysed = 0
    private var agreement = 0

    override val isEnded: Boolean get() = ended

    override fun cancel() {
        if (ended) return
        scope.launch { finish(MrzCameraReadEnding.Cancelled()) }
    }

    fun begin() {
        scope.launch {
            if (settings.timeoutMillis != MrzCameraReadSettings.NO_LIMIT) {
                timer =
                    launch {
                        delay(settings.timeoutMillis)
                        finish(MrzCameraReadEnding.TimedOut())
                    }
            }
            // Subscribe before the camera starts: the stream replays nothing, so the other order can lose the first result.
            collector = launch(start = CoroutineStart.UNDISPATCHED) { collectResults() }
            if (ended) return@launch
            try {
                scanner?.start()
            } catch (failure: Throwable) {
                finish(unavailable(failure.message ?: "the camera could not be started"))
            }
        }
    }

    private suspend fun collectResults() {
        try {
            val results = scanner?.results ?: return
            results.collect { result -> onResult(result) }
        } catch (cancellation: CancellationException) {
            // Our own cancellation (the read ended) is no failure; a cancellation that comes out of the stream
            // while the read is still running means the stream is gone.
            if (coroutineContext.isActive) finish(unavailable("the result stream was cancelled"))
            throw cancellation
        } catch (failure: Throwable) {
            finish(unavailable(failure.message ?: "the result stream failed"))
            return
        }
        finish(unavailable("the result stream finished"))
    }

    private fun unavailable(message: String) = MrzCameraReadEnding.CameraFailed(CameraError.CameraUnavailable(message))

    private fun onResult(result: MrzScanResult) {
        if (ended) return
        when (result) {
            is MrzScanResult.Decoded -> {
                onDecoded(result)
            }

            is MrzScanResult.NoMrzFound -> {
                framesAnalysed++
                update(result.quality, error = null, notAccepted = null, agreement = agreement)
            }

            is MrzScanResult.CaptureError -> {
                if (result.endsSession) {
                    finish(MrzCameraReadEnding.CameraFailed(result.error))
                } else {
                    if (result.error is CameraError.OcrFailed) framesAnalysed++
                    update(result.quality, error = result.error, notAccepted = null, agreement = agreement)
                }
            }
        }
    }

    private fun onDecoded(decoded: MrzScanResult.Decoded) {
        framesAnalysed++
        if (decoded.parse is ParseResult.Failure) {
            update(decoded.quality, error = null, notAccepted = null, agreement = agreement)
            return
        }
        when (val verdict = consensus.offer(decoded)) {
            is ConsensusVerdict.Gathering -> {
                // A frame of a kind the app does not accept shows no progress: agreement is 0 while it gathers.
                agreement = if (notAcceptedKind(decoded, settings.acceptedDocumentTypes) != null) 0 else verdict.agreement
                update(decoded.quality, error = null, notAccepted = null, agreement = agreement)
            }

            is ConsensusVerdict.Confirmed -> {
                val refused = notAcceptedKind(verdict.decoded, settings.acceptedDocumentTypes)
                if (refused != null) {
                    consensus.reset()
                    agreement = 0
                    update(decoded.quality, error = null, notAccepted = refused, agreement = 0)
                } else {
                    finish(endingFor(verdict.decoded))
                }
            }
        }
    }

    private fun endingFor(decoded: MrzScanResult.Decoded): MrzCameraReadEnding =
        when (val parse = decoded.parse) {
            is ParseResult.Success -> MrzCameraReadEnding.Complete(parse.document, decoded)

            is ParseResult.PartialSuccess -> MrzCameraReadEnding.Partial(parse.document, decoded)

            // The agreement never confirms a failed parse; this keeps the type total.
            is ParseResult.Failure -> unavailable("a reading without a document was confirmed")
        }

    private fun update(
        quality: ScanQuality?,
        error: CameraError?,
        notAccepted: NotAcceptedKind?,
        agreement: Int,
    ) {
        val update = MrzCameraReadUpdate(framesAnalysed, agreement, settings.agreeingFrames, quality, error, notAccepted)
        try {
            observer?.onUpdate(update)
        } catch (ignored: Throwable) {
            // An exception in the app's observer never changes the read.
        }
    }

    /** The one place a read ends: later calls do nothing. */
    private fun finish(ending: MrzCameraReadEnding) {
        if (ended) return
        ended = true
        val scanner = scanner
        val observer = observer
        this.scanner = null
        this.observer = null
        timer?.cancel()
        timer = null
        collector?.cancel()
        collector = null
        consensus.reset()
        try {
            scanner?.stop()
        } catch (ignored: Throwable) {
            // A scanner that fails to stop cannot change how the read ended.
        }
        try {
            observer?.onEnding(ending)
        } catch (ignored: Throwable) {
            // As above: the observer cannot change the read.
        }
        scope.cancel()
    }
}
