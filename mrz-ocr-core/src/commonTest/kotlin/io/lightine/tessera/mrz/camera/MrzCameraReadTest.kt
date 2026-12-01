package io.lightine.tessera.mrz.camera

import io.lightine.tessera.mrz.generation.GenerationResult
import io.lightine.tessera.mrz.generation.MrzGenerator
import io.lightine.tessera.mrz.parsing.MrzParser
import io.lightine.tessera.mrz.parsing.ParseResult
import io.lightine.tessera.types.ExperimentalTesseraCameraApi
import io.lightine.tessera.types.vocabulary.DocumentCategory
import io.lightine.tessera.types.vocabulary.Sex
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/**
 * The shared engine of the one-call camera read, with a fake scanner and virtual time. Every document comes
 * from the SDK's own generator (the project's fictional specimen, issuer UTO); nothing here is real data.
 */
@OptIn(ExperimentalTesseraCameraApi::class, ExperimentalCoroutinesApi::class)
class MrzCameraReadTest {
    // ---------------------------------------------------------------------------------------------------
    // Fixtures
    // ---------------------------------------------------------------------------------------------------

    private val referenceTime = Instant.parse("2026-05-04T12:00:00Z")
    private val specimenNumber = "T42000137"
    private val otherNumber = "T42000145"

    private fun passportLines(number: String = specimenNumber): List<String> =
        assertIs<GenerationResult.Success>(
            MrzGenerator.generateTD3(
                documentType = "P",
                issuingState = "UTO",
                documentNumber = number,
                primaryIdentifier = "SPECIMEN",
                secondaryIdentifier = "ALEX MORGAN",
                nationality = "UTO",
                dateOfBirth = LocalDate(1990, 3, 15),
                sex = Sex.FEMALE,
                dateOfExpiry = LocalDate(2034, 3, 14),
                personalNumber = "",
            ),
        ).mrz

    private fun td1Lines(documentType: String): List<String> =
        assertIs<GenerationResult.Success>(
            MrzGenerator.generateTD1(
                documentType = documentType,
                issuingState = "UTO",
                documentNumber = specimenNumber,
                primaryIdentifier = "SPECIMEN",
                secondaryIdentifier = "ALEX MORGAN",
                nationality = "UTO",
                dateOfBirth = LocalDate(1990, 3, 15),
                sex = Sex.FEMALE,
                dateOfExpiry = LocalDate(2034, 3, 14),
                optionalData1 = "",
                optionalData2 = "",
            ),
        ).mrz

    private val quality = ScanQuality(mrzRegionFound = true, ocrConfidence = 0.9f, recognizedLineCount = 2)

    private fun decoded(lines: List<String>): MrzScanResult.Decoded =
        MrzScanResult.Decoded(
            parse = MrzParser.parse(lines, referenceTime = referenceTime),
            recognizedText = RecognizedText(lines.map { RecognizedLine(it, null) }),
            quality = quality,
        )

    private val passport = decoded(passportLines())
    private val otherPassport = decoded(passportLines(otherNumber))
    private val idCard = decoded(td1Lines("I"))
    private val uncategorized = decoded(td1Lines("1"))

    // The document number's check digit (line 2, column 10) is wrong: the reading parses with a validation failure.
    private val partialPassport =
        run {
            val lines = passportLines().toMutableList()
            val line2 = lines[1]
            lines[1] = line2.substring(0, 9) + (if (line2[9] == '1') '2' else '1') + line2.substring(10)
            decoded(lines)
        }

    private val failedParse = decoded(listOf("not an mrz line", "still not one"))
    private val noMrz = MrzScanResult.NoMrzFound(RecognizedText(listOf(RecognizedLine("some text", null))), quality)
    private val ocrFailed = MrzScanResult.CaptureError(CameraError.OcrFailed("engine"), quality)
    private val cameraInUse = MrzScanResult.CaptureError(CameraError.CameraInUse("other app"), quality, endsSession = false)
    private val permissionDenied = MrzScanResult.CaptureError(CameraError.PermissionDenied("no"), quality, endsSession = true)
    private val cameraGone = MrzScanResult.CaptureError(CameraError.CameraUnavailable("gone"), quality, endsSession = true)

    // ---------------------------------------------------------------------------------------------------
    // Fakes
    // ---------------------------------------------------------------------------------------------------

    /** A scanner with a hot stream that replays nothing, a session latch like the real ones, and call counters. */
    private class FakeScanner(
        stream: Flow<MrzScanResult>? = null,
        val events: MutableList<String> = mutableListOf(),
    ) : MrzCameraScanner {
        val shared = MutableSharedFlow<MrzScanResult>(extraBufferCapacity = 16)
        override val results: Flow<MrzScanResult> = stream ?: shared
        var starts = 0
        var effectiveStarts = 0
        var stops = 0
        var closes = 0
        var running = false
        var startFailure: Throwable? = null
        var stopFailure: Throwable? = null
        var subscribersWhenStarted = -1
        var whenStarted: (() -> Unit)? = null

        override fun start() {
            starts++
            events += "start"
            subscribersWhenStarted = shared.subscriptionCount.value
            startFailure?.let { throw it }
            if (!running) {
                running = true
                effectiveStarts++
            }
            whenStarted?.invoke()
        }

        override fun stop() {
            stops++
            events += "stop"
            running = false
            stopFailure?.let { throw it }
        }

        @Suppress("unused")
        fun close() {
            closes++
        }

        fun send(vararg results: MrzScanResult) {
            for (r in results) assertTrue(shared.tryEmit(r))
        }
    }

    private class Recorder(
        val events: MutableList<String> = mutableListOf(),
    ) : MrzCameraReadObserver {
        val updates = mutableListOf<MrzCameraReadUpdate>()
        val endings = mutableListOf<MrzCameraReadEnding>()
        var throwInUpdate = false
        var throwInEnding = false
        var inEnding: ((MrzCameraReadEnding) -> Unit)? = null

        override fun onUpdate(update: MrzCameraReadUpdate) {
            updates += update
            events += "update"
            if (throwInUpdate) throw IllegalStateException("the app's observer failed")
        }

        override fun onEnding(ending: MrzCameraReadEnding) {
            endings += ending
            events += "ending"
            inEnding?.invoke(ending)
            if (throwInEnding) throw IllegalStateException("the app's observer failed")
        }

        val ending: MrzCameraReadEnding get() = endings.single()
    }

    private class Rig(
        val scanner: FakeScanner,
        val observer: Recorder,
        val handle: MrzCameraReadHandle,
        val dispatcher: CoroutineDispatcher,
    )

    private fun TestScope.dispatcher(): CoroutineDispatcher = StandardTestDispatcher(testScheduler)

    /** Starts a read and lets it subscribe and start the scanner. */
    private fun TestScope.begin(
        settings: MrzCameraReadSettings = MrzCameraReadSettings(),
        scanner: FakeScanner = FakeScanner(),
        observer: Recorder = Recorder(scanner.events),
    ): Rig {
        val dispatcher = dispatcher()
        val handle = MrzCameraRead.start(scanner, observer, settings, dispatcher)
        runCurrent()
        return Rig(scanner, observer, handle, dispatcher)
    }

    private fun TestScope.feed(
        rig: Rig,
        vararg results: MrzScanResult,
    ) {
        rig.scanner.send(*results)
        runCurrent()
    }

    // ---------------------------------------------------------------------------------------------------
    // Endings
    // ---------------------------------------------------------------------------------------------------

    @Test
    fun the_read_completes_when_two_frames_agree_and_holds_the_document() =
        runTest {
            val rig = begin()
            feed(rig, passport)
            assertEquals(0, rig.observer.endings.size)
            feed(rig, passport)

            val ending = assertIs<MrzCameraReadEnding.Complete>(rig.observer.ending)
            assertEquals(passport, ending.decoded)
            assertEquals((passport.parse as ParseResult.Success).document, ending.document)
            assertTrue(rig.handle.isEnded)
        }

    @Test
    fun the_read_waits_for_as_many_agreeing_frames_as_the_settings_ask() =
        runTest {
            val rig = begin(MrzCameraReadSettings(agreeingFrames = 3))
            feed(rig, passport, passport)
            assertEquals(0, rig.observer.endings.size)
            feed(rig, passport)
            assertIs<MrzCameraReadEnding.Complete>(rig.observer.ending)
        }

    @Test
    fun one_frame_is_enough_when_the_settings_ask_for_one() =
        runTest {
            val rig = begin(MrzCameraReadSettings(agreeingFrames = 1))
            feed(rig, passport)
            assertIs<MrzCameraReadEnding.Complete>(rig.observer.ending)
        }

    @Test
    fun a_reading_with_a_validation_failure_ends_as_partial_with_its_document() =
        runTest {
            val rig = begin()
            feed(rig, partialPassport, partialPassport)

            val ending = assertIs<MrzCameraReadEnding.Partial>(rig.observer.ending)
            assertEquals((partialPassport.parse as ParseResult.PartialSuccess).document, ending.document)
            assertEquals(partialPassport, ending.decoded)
        }

    @Test
    fun a_misread_frame_does_not_win_and_does_not_undo_the_agreement_of_the_frames_around_it() =
        runTest {
            // The agreement counts the same document over all frames since the last reset, so a wrong frame in
            // between neither completes the read nor takes away a vote: the design's "wrong frame resets" is not so.
            val rig = begin()
            feed(rig, passport, otherPassport)
            assertEquals(0, rig.observer.endings.size)
            assertEquals(
                1,
                rig.observer.updates
                    .last()
                    .agreement,
            )
            feed(rig, passport)

            val ending = assertIs<MrzCameraReadEnding.Complete>(rig.observer.ending)
            assertEquals(passport, ending.decoded)
        }

    @Test
    fun a_frame_that_did_not_parse_neither_counts_nor_changes_the_agreement() =
        runTest {
            val rig = begin()
            feed(rig, passport, failedParse)
            val update = rig.observer.updates.last()
            assertEquals(2, update.framesAnalysed)
            assertEquals(1, update.agreement)
            assertEquals(0, rig.observer.endings.size)
            feed(rig, passport)
            assertIs<MrzCameraReadEnding.Complete>(rig.observer.ending)
        }

    @Test
    fun a_final_error_ends_the_read_as_camera_failed() =
        runTest {
            val rig = begin()
            feed(rig, cameraGone)

            val ending = assertIs<MrzCameraReadEnding.CameraFailed>(rig.observer.ending)
            assertEquals(CameraError.CameraUnavailable("gone"), ending.error)
            assertEquals(0, rig.observer.updates.size, "an error that ends the session is an ending, not an update")
        }

    @Test
    fun a_missing_permission_ends_the_read_as_camera_failed_with_permission_denied() =
        runTest {
            val rig = begin()
            feed(rig, permissionDenied)
            assertEquals(CameraError.PermissionDenied("no"), assertIs<MrzCameraReadEnding.CameraFailed>(rig.observer.ending).error)
        }

    @Test
    fun an_error_that_did_not_end_the_session_is_an_update_and_the_read_goes_on_to_complete() =
        runTest {
            val rig = begin()
            feed(rig, cameraInUse)
            assertEquals(0, rig.observer.endings.size)
            assertEquals(
                CameraError.CameraInUse("other app"),
                rig.observer.updates
                    .single()
                    .error,
            )
            feed(rig, passport, passport)
            assertIs<MrzCameraReadEnding.Complete>(rig.observer.ending)
        }

    @Test
    fun a_custom_scanners_final_error_made_with_the_two_argument_constructor_does_not_end_the_read_but_a_timeout_does() =
        runTest {
            val rig = begin(MrzCameraReadSettings(timeoutMillis = 5_000))
            // The old constructor says endsSession = false, even if the scanner meant it.
            feed(rig, MrzScanResult.CaptureError(CameraError.CameraUnavailable("final in the scanner's mind"), quality))
            assertEquals(0, rig.observer.endings.size)
            assertEquals(
                CameraError.CameraUnavailable("final in the scanner's mind"),
                rig.observer.updates
                    .single()
                    .error,
            )

            advanceTimeBy(4_999)
            runCurrent()
            assertEquals(0, rig.observer.endings.size)
            advanceTimeBy(1)
            runCurrent()
            assertIs<MrzCameraReadEnding.TimedOut>(rig.observer.ending)
        }

    // ---------------------------------------------------------------------------------------------------
    // Timeout
    // ---------------------------------------------------------------------------------------------------

    @Test
    fun the_read_times_out_after_exactly_the_timeout_of_elapsed_time() =
        runTest {
            val rig = begin(MrzCameraReadSettings(timeoutMillis = 10_000))
            advanceTimeBy(9_999)
            runCurrent()
            assertEquals(0, rig.observer.endings.size)
            assertFalse(rig.handle.isEnded)
            advanceTimeBy(1)
            runCurrent()

            assertIs<MrzCameraReadEnding.TimedOut>(rig.observer.ending)
            assertEquals(10_000, currentTime)
            assertTrue(rig.handle.isEnded)
        }

    @Test
    fun without_a_timeout_the_read_waits_however_long_it_takes() =
        runTest {
            val rig = begin()
            advanceTimeBy(24L * 60 * 60 * 1000)
            runCurrent()
            assertEquals(0, rig.observer.endings.size)
            assertFalse(rig.handle.isEnded)
        }

    @Test
    fun a_frame_that_arrives_in_the_tick_the_timeout_is_due_is_handled_in_queue_order_and_one_ending_is_kept() =
        runTest {
            // The timer's wake-up is queued first, but its resume goes through the dispatcher again, behind a frame
            // that was queued in that tick: the frame wins. Either way, one ending and one stop.
            val rig = begin(MrzCameraReadSettings(timeoutMillis = 1_000))
            feed(rig, passport)
            advanceTimeBy(1_000)
            rig.scanner.send(passport)
            runCurrent()
            advanceTimeBy(10_000)
            runCurrent()

            assertIs<MrzCameraReadEnding.Complete>(rig.observer.ending)
            assertEquals(1, rig.scanner.stops)
        }

    @Test
    fun an_agreeing_frame_after_the_timeout_is_dropped() =
        runTest {
            val rig = begin(MrzCameraReadSettings(timeoutMillis = 1_000))
            feed(rig, passport)
            advanceTimeBy(1_001)
            runCurrent()
            feed(rig, passport)

            assertIs<MrzCameraReadEnding.TimedOut>(rig.observer.ending)
            assertEquals(1, rig.scanner.stops)
        }

    @Test
    fun a_success_just_before_the_timeout_wins_and_the_late_timer_is_dropped() =
        runTest {
            val rig = begin(MrzCameraReadSettings(timeoutMillis = 1_000))
            advanceTimeBy(999)
            feed(rig, passport, passport)
            advanceTimeBy(5_000)
            runCurrent()

            assertIs<MrzCameraReadEnding.Complete>(rig.observer.ending)
            assertEquals(1, rig.scanner.stops)
        }

    @Test
    fun the_ending_cancels_the_timer_so_no_timer_work_is_left_in_virtual_time() =
        runTest {
            val rig = begin(MrzCameraReadSettings(timeoutMillis = 60_000))
            feed(rig, passport, passport)
            val timeAtEnding = currentTime
            advanceUntilIdle()

            assertEquals(timeAtEnding, currentTime, "a timer that was not cancelled would move the virtual clock to its due time")
        }

    // ---------------------------------------------------------------------------------------------------
    // Cancel
    // ---------------------------------------------------------------------------------------------------

    @Test
    fun cancel_before_the_first_frame_ends_the_read_as_cancelled() =
        runTest {
            val rig = begin()
            rig.handle.cancel()
            runCurrent()

            assertIs<MrzCameraReadEnding.Cancelled>(rig.observer.ending)
            assertTrue(rig.handle.isEnded)
        }

    @Test
    fun cancel_called_twice_gives_one_ending() =
        runTest {
            val rig = begin()
            rig.handle.cancel()
            rig.handle.cancel()
            runCurrent()
            rig.handle.cancel()
            runCurrent()

            assertEquals(1, rig.observer.endings.size)
            assertEquals(1, rig.scanner.stops)
        }

    @Test
    fun cancel_after_the_ending_changes_nothing() =
        runTest {
            val rig = begin()
            feed(rig, passport, passport)
            rig.handle.cancel()
            runCurrent()

            assertIs<MrzCameraReadEnding.Complete>(rig.observer.ending)
        }

    @Test
    fun cancel_asked_before_the_agreeing_frame_wins_and_the_frame_is_dropped() =
        runTest {
            val rig = begin()
            feed(rig, passport)
            rig.handle.cancel()
            rig.scanner.send(passport)
            runCurrent()

            assertIs<MrzCameraReadEnding.Cancelled>(rig.observer.ending)
        }

    @Test
    fun the_agreeing_frame_that_was_already_there_wins_over_a_cancel_asked_after_it() =
        runTest {
            val rig = begin()
            feed(rig, passport)
            rig.scanner.send(passport)
            rig.handle.cancel()
            runCurrent()

            assertIs<MrzCameraReadEnding.Complete>(rig.observer.ending)
            assertEquals(1, rig.scanner.stops)
        }

    @Test
    fun cancel_works_from_a_thread_other_than_the_reads_and_isEnded_can_be_read_there() =
        runTest {
            // The handle is only a flag read and a post to the read's own dispatcher: nothing else is shared.
            val rig = begin()
            assertFalse(rig.handle.isEnded)
            rig.handle.cancel()
            assertFalse(rig.handle.isEnded, "the read acts on a cancel in its own order, on its own thread")
            runCurrent()
            assertTrue(rig.handle.isEnded)
        }

    // ---------------------------------------------------------------------------------------------------
    // Order, stop and the scanner's life
    // ---------------------------------------------------------------------------------------------------

    @Test
    fun nothing_happens_before_start_returns_and_the_read_listens_before_it_starts_the_scanner() =
        runTest {
            val scanner = FakeScanner()
            val observer = Recorder(scanner.events)
            MrzCameraRead.start(scanner, observer, dispatcher = dispatcher())

            assertEquals(0, scanner.starts, "start() queues the work: the scanner is not started inside the call")
            assertEquals(emptyList(), scanner.events)
            runCurrent()
            assertEquals(1, scanner.starts)
            assertEquals(1, scanner.subscribersWhenStarted, "the read was already listening when the scanner started")
        }

    @Test
    fun a_result_the_scanner_emits_while_it_starts_is_not_lost() =
        runTest {
            val scanner = FakeScanner()
            scanner.whenStarted = { scanner.send(cameraInUse) }
            val rig = begin(scanner = scanner)

            assertEquals(
                CameraError.CameraInUse("other app"),
                rig.observer.updates
                    .single()
                    .error,
            )
        }

    @Test
    fun the_scanner_is_stopped_once_before_the_observer_hears_the_ending_and_never_closed() =
        runTest {
            val rig = begin()
            feed(rig, passport, passport)

            assertEquals(listOf("start", "update", "stop", "ending"), rig.observer.events)
            assertEquals(1, rig.scanner.stops)
            assertEquals(0, rig.scanner.closes)
        }

    @Test
    fun every_kind_of_ending_stops_the_scanner_once() =
        runTest {
            val ends: List<(Rig) -> Unit> =
                listOf(
                    { rig -> feed(rig, passport, passport) },
                    { rig -> feed(rig, partialPassport, partialPassport) },
                    { rig -> feed(rig, cameraGone) },
                    { rig ->
                        rig.handle.cancel()
                        runCurrent()
                    },
                    { _ -> advanceTimeBy(1_000) },
                )
            for (end in ends) {
                val rig = begin(MrzCameraReadSettings(timeoutMillis = 1_000))
                end(rig)
                runCurrent()
                assertEquals(1, rig.observer.endings.size)
                assertEquals(1, rig.scanner.stops, "ending ${rig.observer.endings.single()}")
                assertEquals(0, rig.scanner.closes)
            }
        }

    @Test
    fun the_read_stops_listening_at_the_ending() =
        runTest {
            val rig = begin()
            assertEquals(1, rig.scanner.shared.subscriptionCount.value)
            feed(rig, passport, passport)
            assertEquals(0, rig.scanner.shared.subscriptionCount.value)
        }

    @Test
    fun results_that_arrive_after_the_ending_are_dropped() =
        runTest {
            // A stream that hands over everything it has, even after the read cancelled it: the shape of results that
            // were buffered before stop().
            val everything = listOf(passport, passport, passport, noMrz, ocrFailed, cameraGone)
            val unruly =
                object : Flow<MrzScanResult> {
                    override suspend fun collect(collector: FlowCollector<MrzScanResult>) {
                        for (r in everything) collector.emit(r)
                    }
                }
            val scanner = FakeScanner(stream = unruly)
            val rig = begin(scanner = scanner)
            // `unruly` completed by itself after the last result, which comes after the ending: no second ending.
            assertIs<MrzCameraReadEnding.Complete>(rig.observer.ending)
            assertEquals(1, rig.observer.updates.size, "the first frame only: later results are dropped")
            assertEquals(1, scanner.stops)
        }

    @Test
    fun a_late_result_after_a_cancel_is_dropped() =
        runTest {
            val rig = begin()
            rig.handle.cancel()
            runCurrent()
            rig.scanner.send(passport, passport, cameraGone)
            runCurrent()

            assertIs<MrzCameraReadEnding.Cancelled>(rig.observer.ending)
            assertEquals(0, rig.observer.updates.size)
        }

    @Test
    fun the_app_can_start_the_scanner_and_a_new_read_from_inside_the_ending() =
        runTest {
            val scanner = FakeScanner()
            val first = Recorder(scanner.events)
            val second = Recorder(scanner.events)
            var secondHandle: MrzCameraReadHandle? = null
            val dispatcher = dispatcher()
            first.inEnding = {
                scanner.start()
                secondHandle = MrzCameraRead.start(scanner, second, dispatcher = dispatcher)
            }
            MrzCameraRead.start(scanner, first, dispatcher = dispatcher)
            runCurrent()
            scanner.send(passport, passport)
            runCurrent()

            assertIs<MrzCameraReadEnding.Complete>(first.ending)
            assertEquals(2, scanner.effectiveStarts, "the start in the ending was not ignored by a session that was still running")
            scanner.send(otherPassport, otherPassport)
            runCurrent()
            assertIs<MrzCameraReadEnding.Complete>(second.ending)
            assertEquals(otherPassport, (second.ending as MrzCameraReadEnding.Complete).decoded)
            assertTrue(secondHandle!!.isEnded)
            assertEquals(1, first.endings.size)
        }

    @Test
    fun a_scanner_that_fails_to_stop_does_not_change_the_ending() =
        runTest {
            val scanner = FakeScanner().also { it.stopFailure = IllegalStateException("stop failed") }
            val rig = begin(scanner = scanner)
            feed(rig, passport, passport)

            assertIs<MrzCameraReadEnding.Complete>(rig.observer.ending)
            assertEquals(1, scanner.stops)
        }

    // ---------------------------------------------------------------------------------------------------
    // The scanner failing
    // ---------------------------------------------------------------------------------------------------

    @Test
    fun a_scanner_whose_start_throws_ends_the_read_as_camera_unavailable() =
        runTest {
            val scanner = FakeScanner().also { it.startFailure = IllegalStateException("no camera") }
            val rig = begin(scanner = scanner)

            val ending = assertIs<MrzCameraReadEnding.CameraFailed>(rig.observer.ending)
            assertEquals(CameraError.CameraUnavailable("no camera"), ending.error)
            assertEquals(1, scanner.stops)
        }

    @Test
    fun a_result_stream_that_fails_ends_the_read_as_camera_unavailable() =
        runTest {
            val channel = Channel<MrzScanResult>(Channel.BUFFERED)
            val scanner = FakeScanner(stream = channel.receiveAsFlow())
            val rig = begin(scanner = scanner)
            channel.close(IllegalStateException("stream broke"))
            runCurrent()

            val ending = assertIs<MrzCameraReadEnding.CameraFailed>(rig.observer.ending)
            assertEquals(CameraError.CameraUnavailable("stream broke"), ending.error)
            assertEquals(1, scanner.stops)
        }

    @Test
    fun a_result_stream_that_finishes_by_itself_ends_the_read_as_camera_unavailable() =
        runTest {
            val channel = Channel<MrzScanResult>(Channel.BUFFERED)
            val scanner = FakeScanner(stream = channel.receiveAsFlow())
            val rig = begin(scanner = scanner)
            channel.close()
            runCurrent()

            assertIs<CameraError.CameraUnavailable>(assertIs<MrzCameraReadEnding.CameraFailed>(rig.observer.ending).error)
            assertEquals(1, scanner.stops)
        }

    @Test
    fun a_cancel_of_the_read_is_not_a_failure_of_the_stream() =
        runTest {
            val rig = begin()
            rig.handle.cancel()
            runCurrent()
            assertIs<MrzCameraReadEnding.Cancelled>(rig.observer.ending)
        }

    // ---------------------------------------------------------------------------------------------------
    // The app's observer
    // ---------------------------------------------------------------------------------------------------

    @Test
    fun an_observer_that_throws_in_an_update_does_not_change_the_read() =
        runTest {
            val scanner = FakeScanner()
            val observer = Recorder(scanner.events).also { it.throwInUpdate = true }
            val rig = begin(scanner = scanner, observer = observer)
            feed(rig, passport, passport)

            assertEquals(1, observer.updates.size)
            assertIs<MrzCameraReadEnding.Complete>(observer.ending)
            assertEquals(1, scanner.stops)
        }

    @Test
    fun an_observer_that_throws_in_the_ending_does_not_change_the_read_however_it_ended() =
        runTest {
            // Ended by a frame (in the stream's own coroutine), by a cancel and by the timer (in the read's own
            // coroutines): an exception that got out of the observer would reach the thread's handler in the last two.
            val ends: List<(Rig) -> Unit> =
                listOf(
                    { rig -> feed(rig, passport, passport) },
                    { rig ->
                        rig.handle.cancel()
                        runCurrent()
                    },
                    { _ -> advanceTimeBy(1_000) },
                )
            for (end in ends) {
                val scanner = FakeScanner()
                val observer = Recorder(scanner.events).also { it.throwInEnding = true }
                val rig = begin(MrzCameraReadSettings(timeoutMillis = 1_000), scanner, observer)
                end(rig)
                runCurrent()
                rig.handle.cancel()
                runCurrent()

                assertEquals(1, observer.endings.size)
                assertTrue(rig.handle.isEnded)
                assertEquals(1, scanner.stops)
                assertEquals(0, scanner.shared.subscriptionCount.value)
            }
        }

    // ---------------------------------------------------------------------------------------------------
    // Accepted kinds
    // ---------------------------------------------------------------------------------------------------

    private val passportsOnly = MrzCameraReadSettings(acceptedDocumentTypes = setOf(DocumentCategory.PASSPORT))

    @Test
    fun frames_that_agree_on_a_kind_the_app_does_not_accept_are_reported_and_the_read_goes_on() =
        runTest {
            val rig = begin(passportsOnly)
            feed(rig, idCard)
            assertNull(
                rig.observer.updates
                    .last()
                    .notAccepted,
                "one frame is not yet an agreement",
            )
            feed(rig, idCard)

            val update = rig.observer.updates.last()
            assertEquals(NotAcceptedKind.OfCategory(DocumentCategory.IDENTITY_CARD), update.notAccepted)
            assertEquals(0, update.agreement)
            assertEquals(0, rig.observer.endings.size)
            assertFalse(rig.handle.isEnded)
        }

    @Test
    fun while_a_kind_the_app_does_not_accept_is_still_gathering_the_agreement_is_zero() =
        runTest {
            val rig = begin(MrzCameraReadSettings(agreeingFrames = 3, acceptedDocumentTypes = setOf(DocumentCategory.PASSPORT)))
            feed(rig, idCard, idCard)
            assertEquals(listOf(0, 0), rig.observer.updates.map { it.agreement })
            assertTrue(rig.observer.updates.all { it.notAccepted == null })
        }

    @Test
    fun the_agreement_starts_again_after_a_refusal() =
        runTest {
            val rig = begin(passportsOnly)
            feed(rig, idCard, idCard) // refused, the agreement is cleared
            feed(rig, idCard)
            assertNull(
                rig.observer.updates
                    .last()
                    .notAccepted,
                "one new frame is not an agreement again",
            )
            feed(rig, idCard)
            assertEquals(
                NotAcceptedKind.OfCategory(DocumentCategory.IDENTITY_CARD),
                rig.observer.updates
                    .last()
                    .notAccepted,
            )
        }

    @Test
    fun a_later_document_of_an_accepted_kind_completes_the_read_after_a_refusal() =
        runTest {
            val rig = begin(passportsOnly)
            feed(rig, idCard, idCard, passport)
            assertEquals(0, rig.observer.endings.size)
            assertEquals(
                1,
                rig.observer.updates
                    .last()
                    .agreement,
            )
            feed(rig, passport)

            assertEquals(passport, assertIs<MrzCameraReadEnding.Complete>(rig.observer.ending).decoded)
        }

    @Test
    fun a_reading_of_unknown_kind_is_refused_when_the_app_limits_the_kinds() =
        runTest {
            val rig = begin(passportsOnly)
            feed(rig, uncategorized, uncategorized)

            assertEquals(
                NotAcceptedKind.Unknown,
                rig.observer.updates
                    .last()
                    .notAccepted,
            )
            assertEquals(0, rig.observer.endings.size)
        }

    @Test
    fun a_reading_of_unknown_kind_completes_the_read_when_every_kind_is_accepted() =
        runTest {
            val rig = begin()
            feed(rig, uncategorized, uncategorized)

            assertIs<MrzCameraReadEnding.Complete>(rig.observer.ending)
            assertTrue(rig.observer.updates.all { it.notAccepted == null })
        }

    @Test
    fun a_partial_reading_of_a_kind_the_app_does_not_accept_is_refused_too() =
        runTest {
            val rig = begin(MrzCameraReadSettings(acceptedDocumentTypes = setOf(DocumentCategory.IDENTITY_CARD)))
            feed(rig, partialPassport, partialPassport)

            assertEquals(
                NotAcceptedKind.OfCategory(DocumentCategory.PASSPORT),
                rig.observer.updates
                    .last()
                    .notAccepted,
            )
            assertEquals(0, rig.observer.endings.size)
        }

    // ---------------------------------------------------------------------------------------------------
    // Updates
    // ---------------------------------------------------------------------------------------------------

    @Test
    fun the_update_counters_count_decoded_no_mrz_and_ocr_failed_frames_but_not_other_errors() =
        runTest {
            val rig = begin(MrzCameraReadSettings(agreeingFrames = 5))
            feed(rig, passport)
            feed(rig, noMrz)
            feed(rig, ocrFailed)
            feed(rig, cameraInUse)
            feed(rig, failedParse)

            assertEquals(listOf(1, 2, 3, 3, 4), rig.observer.updates.map { it.framesAnalysed })
            assertEquals(listOf(1, 1, 1, 1, 1), rig.observer.updates.map { it.agreement })
            assertTrue(rig.observer.updates.all { it.threshold == 5 })
        }

    @Test
    fun an_update_carries_the_quality_of_its_frame_and_the_error_only_of_its_own_step() =
        runTest {
            val other = ScanQuality(mrzRegionFound = false, ocrConfidence = null, recognizedLineCount = 0)
            val rig = begin(MrzCameraReadSettings(agreeingFrames = 5))
            feed(rig, MrzScanResult.NoMrzFound(RecognizedText(emptyList()), other))
            feed(rig, passport)
            feed(rig, ocrFailed)
            feed(rig, passport)

            assertEquals(other, rig.observer.updates[0].quality)
            assertEquals(quality, rig.observer.updates[1].quality)
            assertEquals(listOf(null, null, CameraError.OcrFailed("engine"), null), rig.observer.updates.map { it.error })
        }

    @Test
    fun the_agreement_grows_with_each_frame_of_the_same_document() =
        runTest {
            val rig = begin(MrzCameraReadSettings(agreeingFrames = 4))
            feed(rig, passport, passport, passport)
            assertEquals(listOf(1, 2, 3), rig.observer.updates.map { it.agreement })
            assertEquals(listOf(4, 4, 4), rig.observer.updates.map { it.threshold })
        }

    // ---------------------------------------------------------------------------------------------------
    // No document values
    // ---------------------------------------------------------------------------------------------------

    @Test
    fun no_update_and_no_ending_prints_a_document_value() =
        runTest {
            val forbidden = listOf("SPECIMEN", "ALEX", "MORGAN", specimenNumber, otherNumber, "900315", "340314", "UTO") + passportLines()
            val prints = mutableListOf<String>()

            val rig = begin()
            feed(rig, passport, noMrz, ocrFailed, cameraInUse, partialPassport)
            feed(rig, passport)
            prints += rig.observer.updates.map { it.toString() }
            prints += rig.observer.ending.toString()

            val partial = begin(passportsOnly.toBuilder().agreeingFrames(2).build())
            feed(partial, idCard, idCard)
            prints += partial.observer.updates.map { it.toString() }

            val partialRig = begin()
            feed(partialRig, partialPassport, partialPassport)
            prints += partialRig.observer.ending.toString()
            prints += MrzCameraReadEnding.CameraFailed(CameraError.CameraUnavailable("x")).toString()
            prints += MrzCameraReadEnding.Cancelled().toString()
            prints += MrzCameraReadEnding.TimedOut().toString()

            assertTrue(prints.size > 8)
            for (text in prints) {
                for (value in forbidden) assertFalse(value in text, "\"$text\" holds a document value")
            }
            assertNotNull(prints.firstOrNull { it.startsWith("Complete(") })
            assertNotNull(prints.firstOrNull { it.startsWith("Partial(") })
        }

    @Test
    fun on_real_threads_a_cancel_racing_a_success_and_a_timeout_gives_exactly_one_ending() =
        runTest(timeout = 60.seconds) {
            withContext(Dispatchers.Default) {
                repeat(300) { round ->
                    val scanner = FakeScanner()
                    val endings = MutableStateFlow(0)
                    val observer =
                        object : MrzCameraReadObserver {
                            override fun onUpdate(update: MrzCameraReadUpdate) = Unit

                            override fun onEnding(ending: MrzCameraReadEnding) {
                                endings.update { it + 1 }
                            }
                        }
                    val settings = MrzCameraReadSettings(agreeingFrames = 1, timeoutMillis = 1L + round % 3)
                    val read = MrzCameraRead.start(scanner, observer, settings, Dispatchers.Default)
                    coroutineScope {
                        launch { repeat(5) { scanner.shared.tryEmit(passport) } }
                        launch { read.cancel() }
                        launch { read.cancel() }
                    }
                    withTimeout(5.seconds) { endings.first { it > 0 } }
                    delay(5)
                    assertEquals(1, endings.value, "round $round")
                    assertTrue(read.isEnded)
                    assertEquals(1, scanner.stops, "round $round")
                }
            }
        }
}
