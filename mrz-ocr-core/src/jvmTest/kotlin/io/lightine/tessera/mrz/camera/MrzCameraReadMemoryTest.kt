package io.lightine.tessera.mrz.camera

import io.lightine.tessera.types.ExperimentalTesseraCameraApi
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import java.lang.ref.WeakReference
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** An app may keep the handle of a read that ended; the handle must not keep the observer or the scanner. */
@OptIn(ExperimentalTesseraCameraApi::class, ExperimentalCoroutinesApi::class)
class MrzCameraReadMemoryTest {
    private class Scanner : MrzCameraScanner {
        override val results = MutableSharedFlow<MrzScanResult>()

        override fun start() = Unit

        override fun stop() = Unit
    }

    private class Observer : MrzCameraReadObserver {
        override fun onUpdate(update: MrzCameraReadUpdate) = Unit

        override fun onEnding(ending: MrzCameraReadEnding) = Unit
    }

    private class Started(
        val handle: MrzCameraReadHandle,
        val scanner: WeakReference<Scanner>,
        val observer: WeakReference<Observer>,
    )

    private fun startRead(scheduler: TestCoroutineScheduler): Started {
        val scanner = Scanner()
        val observer = Observer()
        val handle = MrzCameraRead.start(scanner, observer, dispatcher = StandardTestDispatcher(scheduler))
        return Started(handle, WeakReference(scanner), WeakReference(observer))
    }

    private fun collectGarbage(done: () -> Boolean) {
        repeat(50) {
            if (done()) return
            System.gc()
            Thread.sleep(20)
        }
    }

    @Test
    fun a_kept_handle_holds_neither_the_observer_nor_the_scanner_after_the_ending() {
        val scheduler = TestCoroutineScheduler()
        val started = startRead(scheduler)
        scheduler.runCurrent()
        collectGarbage { started.observer.get() == null }
        assertNotNull(started.observer.get(), "a running read keeps its observer")

        started.handle.cancel()
        scheduler.runCurrent()
        assertTrue(started.handle.isEnded)
        collectGarbage { started.observer.get() == null && started.scanner.get() == null }

        assertNull(started.observer.get(), "the ended read let go of the observer")
        assertNull(started.scanner.get(), "the ended read let go of the scanner")
        assertTrue(started.handle.isEnded, "the handle itself is still in use here")
    }
}
