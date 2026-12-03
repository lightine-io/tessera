package io.lightine.tessera.mrz.camera

import android.content.Context
import android.os.Looper
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import io.lightine.tessera.types.ExperimentalTesseraCameraApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlin.jvm.JvmOverloads
import kotlin.jvm.JvmStatic

/**
 * Reads an MRZ with the camera on Android in one call: the Android entry of [MrzCameraRead]. It starts
 * the read, waits until enough frames agree on one document, and tells your [MrzCameraReadObserver]
 * how it went. What a read does, and every one of its endings, is in [MrzCameraRead]; this page
 * holds only what is Android's.
 *
 * Two forms:
 * - [start] with a [CameraXMrzScanner] you made yourself. The read runs it and stops it at the ending, and
 *   never closes it: you made it, you close it.
 * - [start] with a [Context] and a [LifecycleOwner]. The read makes its own [CameraXMrzScanner], runs it, and
 *   closes it at the ending. This is the shortest read, and the one most apps need.
 *
 * Both forms must be called on the main thread, once the app holds the `CAMERA` permission. The read never asks
 * for it: a missing permission ends the read as [MrzCameraReadEnding.CameraFailed] with
 * [CameraError.PermissionDenied]. The read runs on the main thread, and so does every call to your observer;
 * none comes before `start` has returned, because the read begins on the next turn of the main loop.
 * [MrzCameraReadHandle.cancel] may be called from any thread.
 *
 * Experimental: see [ExperimentalTesseraCameraApi].
 *
 * @since 1.2.0
 */
@ExperimentalTesseraCameraApi
public object CameraXMrzRead {
    /**
     * Starts a camera read on a scanner your app made. Call it on the main thread.
     *
     * The read starts the scanner and stops it once at the ending, before the observer hears the ending,
     * and it never closes it. So your ending code can start the scanner again, or start a new read on it.
     * Use one read per scanner at a time.
     *
     * @param scanner the scanner to run, for example a [CameraXMrzScanner]. Call its `enablePreview`,
     *   `setTorchEnabled` and the like yourself, before or after this call.
     * @param observer receives the updates and the one ending, on the main thread.
     * @param settings how the read behaves; the default suits an ordinary app.
     * @return the handle of the read, to cancel it or ask whether it ended.
     * @since 1.2.0
     */
    @JvmStatic
    @JvmOverloads
    public fun start(
        scanner: MrzCameraScanner,
        observer: MrzCameraReadObserver,
        settings: MrzCameraReadSettings = MrzCameraReadSettings(),
    ): MrzCameraReadHandle = MrzCameraRead.start(scanner, observer, settings, Dispatchers.Main)

    /**
     * Starts a camera read with a scanner of its own, bound to [lifecycleOwner]. Call it on the main thread.
     *
     * The read makes a [CameraXMrzScanner] from `context.applicationContext` and [lifecycleOwner], with
     * [ParsingMode.LENIENT] and every other constructor value at its default, and closes it at the
     * ending: first the scanner is closed, then the observer hears the ending, so an exception from the
     * close never stops the observer from hearing it. The scanner is not yours to close.
     * [CameraXMrzReadHandle.scanner] gives it to you for the live preview, the torch and focus, until the
     * read ends.
     *
     * LENIENT is the choice of this form, not of the scanner: the text recognizer can put a space inside
     * an MRZ line, and a space is never part of an MRZ, so the lenient mode removes it before it matches the
     * line shape, as the ready-made scanner screen does. A scanner you make yourself keeps its own
     * mode (strict by default); use the first form for that.
     *
     * The lifecycle:
     * - When [lifecycleOwner] is destroyed, the read is cancelled, so there is no need to cancel it in `onDestroy`.
     *   It ends as [MrzCameraReadEnding.Cancelled], unless a reading that already agreed is still on its way: then
     *   it ends as `Complete`. The observer hears the ending on the next turn of the main loop, after the destroy. If it is destroyed already when you call this function, the read ends as
     *   `Cancelled` too, and the camera never starts. The read stops watching the lifecycle at its ending.
     * - When the lifecycle goes to the background, the read does nothing: CameraX pauses the camera by
     *   itself and the read goes on when the screen comes back. A time limit in [settings] goes on in the
     *   background (see [MrzCameraReadSettings.timeoutMillis]).
     * - After the ending, the handle holds none of the lifecycle owner, the scanner and the observer.
     *
     * If the scanner cannot be made, the read ends as [MrzCameraReadEnding.CameraFailed] with
     * [CameraError.CameraUnavailable], through the observer, like every other ending; this function does not throw for it.
     *
     * @throws IllegalStateException when called off the main thread; nothing has started then.
     *
     * @param context any context; the read uses its application context.
     * @param lifecycleOwner the screen the camera belongs to, usually an activity or a fragment's view lifecycle.
     * @param observer receives the updates and the one ending, on the main thread.
     * @param settings how the read behaves; the default suits an ordinary app.
     * @return the handle of the read: cancel it, ask whether it ended, or reach its scanner.
     * @since 1.2.0
     */
    @JvmStatic
    @JvmOverloads
    public fun start(
        context: Context,
        lifecycleOwner: LifecycleOwner,
        observer: MrzCameraReadObserver,
        settings: MrzCameraReadSettings = MrzCameraReadSettings(),
    ): CameraXMrzReadHandle = startOwned(context, lifecycleOwner, observer, settings, CameraXScannerMaker)
}

/** Starts the short form with a given maker of the scanner: the seam the tests use. */
@ExperimentalTesseraCameraApi
internal fun startOwned(
    context: Context,
    lifecycleOwner: LifecycleOwner,
    observer: MrzCameraReadObserver,
    settings: MrzCameraReadSettings,
    maker: OwnedScannerMaker,
): CameraXMrzReadHandle {
    // Checked before anything starts: a wrong-thread call must not leave a camera running that nothing watches.
    check(Looper.myLooper() == Looper.getMainLooper()) { "CameraXMrzRead.start must be called on the main thread" }
    return CameraXMrzReadHandle().also { it.begin(context.applicationContext, lifecycleOwner, observer, settings, maker) }
}

/**
 * A camera read that has its own scanner, from [CameraXMrzRead.start] with a context and a lifecycle owner. It is the
 * [MrzCameraReadHandle] of the read, plus [scanner], so the preview, the torch and the focus stay reachable.
 *
 * After the ending the handle holds nothing of the read: [scanner] is `null`, and neither the
 * observer nor the lifecycle owner is kept alive by it, so an app may keep the handle.
 *
 * Experimental: see [ExperimentalTesseraCameraApi].
 *
 * @since 1.2.0
 */
@ExperimentalTesseraCameraApi
public class CameraXMrzReadHandle internal constructor() : MrzCameraReadHandle {
    // The read's engine; set once, in begin, before start returns.
    @Volatile private var engine: MrzCameraReadHandle? = null

    // Everything below is let go at the ending. It is touched on the main thread only, except [ownedScanner].
    @Volatile private var ownedScanner: MrzCameraScanner? = null
    private var owner: LifecycleOwner? = null
    private var lifecycleObserver: LifecycleEventObserver? = null
    private var userObserver: MrzCameraReadObserver? = null
    private var maker: OwnedScannerMaker? = null

    /**
     * The scanner this read made and runs, for [CameraXMrzScanner.enablePreview], [CameraXMrzScanner.setTorchEnabled] and
     * the like; `null` once the read has ended, or when the scanner could not be made.
     *
     * The read begins on the next turn of the main loop, not inside `start`, and calls the scanner's `start` only
     * then. So, on the main thread, a call to `enablePreview` right after `start` returns is early enough.
     * Arm the preview only when your screen draws [CameraXMrzScanner.surfaceRequest]: the camera waits for that
     * surface, and no frame is analysed until it has one. Do not close the scanner: the read does, at the ending.
     */
    public val scanner: CameraXMrzScanner? get() = ownedScanner as? CameraXMrzScanner

    /** What the tests see of [scanner], whatever the scanner is. */
    internal val owned: MrzCameraScanner? get() = ownedScanner

    /** The lifecycle observer a test can fire, or `null` when none is registered. */
    internal val registeredLifecycleObserver: LifecycleEventObserver? get() = lifecycleObserver

    override val isEnded: Boolean get() = engine?.isEnded ?: false

    override fun cancel() {
        engine?.cancel()
    }

    internal fun begin(
        appContext: Context,
        lifecycleOwner: LifecycleOwner,
        observer: MrzCameraReadObserver,
        settings: MrzCameraReadSettings,
        scannerMaker: OwnedScannerMaker,
    ) {
        userObserver = observer
        maker = scannerMaker
        val destroyed = lifecycleOwner.lifecycle.currentState == Lifecycle.State.DESTROYED
        val scanner: MrzCameraScanner =
            if (destroyed) {
                // The camera never starts: the read runs on a scanner that does nothing, and is cancelled below.
                IdleScanner
            } else {
                try {
                    scannerMaker.make(appContext, lifecycleOwner, ParsingMode.LENIENT).also { ownedScanner = it }
                } catch (failure: Exception) {
                    // The read reports it as an ending, through the observer: start() never throws for it.
                    FailingScanner(failure.message ?: "the camera scanner could not be made")
                }
            }
        engine = MrzCameraRead.start(scanner, Forwarder(), settings, Dispatchers.Main)
        if (destroyed) {
            engine?.cancel()
        } else {
            val watcher =
                LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_DESTROY) onDestroyed()
                }
            owner = lifecycleOwner
            lifecycleObserver = watcher
            lifecycleOwner.lifecycle.addObserver(watcher)
        }
    }

    // The screen is gone: stop watching it and end the read. A second event finds nothing to do.
    private fun onDestroyed() {
        stopWatching()
        engine?.cancel()
    }

    private fun stopWatching() {
        val watcher = lifecycleObserver
        val watched = owner
        lifecycleObserver = null
        owner = null
        if (watcher != null) watched?.lifecycle?.removeObserver(watcher)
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
            stopWatching()
            ownedScanner = null
            userObserver = null
            maker = null
            try {
                if (made != null) scannerMaker?.close(made)
            } catch (ignored: Throwable) {
                // A scanner that fails to close cannot change how the read ended, or keep the app from hearing it.
            }
            app?.onEnding(ending)
        }
    }
}

/** Makes and closes the scanner of the short form: the seam that lets a host test use a fake. */
internal interface OwnedScannerMaker {
    fun make(
        appContext: Context,
        lifecycleOwner: LifecycleOwner,
        mode: ParsingMode,
    ): MrzCameraScanner

    fun close(scanner: MrzCameraScanner)
}

/** The real maker: a [CameraXMrzScanner] with the given mode and every other value at its default. */
internal object CameraXScannerMaker : OwnedScannerMaker {
    override fun make(
        appContext: Context,
        lifecycleOwner: LifecycleOwner,
        mode: ParsingMode,
    ): MrzCameraScanner = CameraXMrzScanner(appContext, lifecycleOwner, mode = mode)

    override fun close(scanner: MrzCameraScanner) {
        (scanner as? AutoCloseable)?.close()
    }
}

// Stands in for a scanner that is never made (the lifecycle is already destroyed): it starts nothing, and its
// stream stays open until the read is cancelled.
private object IdleScanner : MrzCameraScanner {
    override val results: Flow<MrzScanResult> = MutableSharedFlow()

    override fun start() = Unit

    override fun stop() = Unit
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
