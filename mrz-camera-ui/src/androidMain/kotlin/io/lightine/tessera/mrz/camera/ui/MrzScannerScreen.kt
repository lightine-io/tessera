// @Composable functions are PascalCase by Compose convention, which ktlint's standard function-naming
// rule flags. Suppressed at file scope (the idiomatic per-Compose-file exemption) rather than repo-wide:
// Spotless's ktlint step does not reliably pass the editorconfig `ignore_when_annotated_with` value
// through, and forcing it via editorConfigOverride perturbs the code-style baseline for other modules.
@file:Suppress("ktlint:standard:function-naming")
@file:OptIn(ExperimentalTesseraCameraApi::class)

package io.lightine.tessera.mrz.camera.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.util.Rational
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.compose.CameraXViewfinder
import androidx.camera.core.ViewPort
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import io.lightine.tessera.mrz.camera.CameraError
import io.lightine.tessera.mrz.camera.CameraXMrzScanner
import io.lightine.tessera.mrz.camera.MlKitMrzTextRecognizer
import io.lightine.tessera.mrz.camera.MrzDecodeConsensus
import io.lightine.tessera.mrz.camera.MrzScanResult
import io.lightine.tessera.mrz.camera.NotAcceptedKind
import io.lightine.tessera.mrz.camera.ParsingMode
import io.lightine.tessera.mrz.camera.SavedImageMrzReader
import io.lightine.tessera.mrz.camera.SavedImageReadingAcknowledgement
import io.lightine.tessera.mrz.camera.mlKitSavedImageRecognizer
import io.lightine.tessera.mrz.camera.notAcceptedKind
import io.lightine.tessera.mrz.parsing.ParseResult
import io.lightine.tessera.types.ExperimentalTesseraCameraApi
import io.lightine.tessera.types.vocabulary.DocumentCategory
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.ceil
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/**
 * Shows the default Android MRZ scanner and reports the outcome through [onResult].
 *
 * Offers the reading methods in [MrzScannerConfig.enabledMethods]. Reports
 * [MrzScannerResult.Confirmed] when the user accepts a reading (or at once under
 * [ReviewMode.INSTANT_RETURN]), otherwise [MrzScannerResult.Cancelled]. It never requests the
 * `CAMERA` permission; it calls [MrzScannerConfig.onRequestPermission]. Override its text by
 * defining the same `tessera_scanner_*` string keys in your app. The keys
 * `tessera_scanner_grant_permission` and `tessera_scanner_permission_rationale` are in the module
 * but never read, so overriding them changes nothing.
 *
 * The configuration is read when the scanner opens; changes while it is open apply the next time it opens.
 *
 * The screen sends `mrz.camera.frame` events to the sink registered in `TelemetrySinkRegistry`; the
 * default sink drops them.
 *
 * @param config Options for the screen; see [MrzScannerConfig].
 * @param onResult Receives the outcome when the flow ends.
 */
@Composable
public fun MrzScannerScreen(
    config: MrzScannerConfig,
    onResult: (MrzScannerResult) -> Unit,
) {
    // TES-123: fixed per presentation. Everything below reads only this captured copy, never `config`
    // directly; see OpenedConfig.kt.
    val openedConfig = rememberOpenedConfig(config)
    TesseraScannerTheme(theme = openedConfig.theme) {
        Surface(modifier = Modifier.fillMaxSize().testTag(SCANNER_ROOT_TEST_TAG)) {
            ScannerFlow(config = openedConfig, onResult = onResult)
        }
    }
}

/** A stable semantics anchor for the screen's root, used by the host-side Compose tests. Not user-facing. */
internal const val SCANNER_ROOT_TEST_TAG: String = "tessera-mrz-scanner-root"

/** Semantics anchor for the live camera viewfinder. Not user-facing. */
internal const val VIEWFINDER_TEST_TAG: String = "tessera-mrz-viewfinder"

/** Semantics anchor for the torch (flashlight) toggle over the live preview. Matches the iOS identifier. Not user-facing. */
internal const val TORCH_TEST_TAG: String = "tessera-mrz-torch"

/** Semantics anchor for the MRZ framing-guide hint under the dashed frame. Matches the iOS identifier. Not user-facing. */
internal const val GUIDE_HINT_TEST_TAG: String = "tessera-mrz-guide-hint"

/** Semantics anchor for the camera-initializing loading state (mockup 01b). Not user-facing. */
internal const val INITIALIZING_TEST_TAG: String = "tessera-mrz-initializing"

/** Semantics anchor for the review screen (parsed fields + observations). Not user-facing. */
internal const val REVIEW_TEST_TAG: String = "tessera-mrz-review"

/** Semantics anchor for the review screen's expanded all-fields + raw-MRZ view. Not user-facing. */
internal const val REVIEW_EXPANDED_TEST_TAG: String = "tessera-mrz-review-expanded"

/** Semantics anchor for the "couldn't read this MRZ" screen. Not user-facing. */
internal const val READ_FAILED_TEST_TAG: String = "tessera-mrz-read-failed"

/** Semantics anchor for the struggling hint overlaid on the live preview (mockup 02). Not user-facing. */
internal const val STRUGGLING_TEST_TAG: String = "tessera-mrz-struggling"

/** Semantics anchor for the "hold steady" gathering cue overlaid on the live preview. Not user-facing. */
internal const val GATHERING_TEST_TAG: String = "tessera-mrz-gathering"

/** How long the "hold steady" cue lingers after the last decoded frame before a miss clears it (anti-strobe). */
private const val GATHERING_CUE_LINGER_MS: Long = 600L

/**
 * The space [MrzGuideOverlay]'s guidance region (framing hint / gathering / struggling) reserves at the
 * bottom of the live preview for the ALWAYS-pinned "What's the MRZ?" link below it (TES-95) - enough for that
 * link's own touch target plus a comfortable gap, so the guidance region's height cap ([MrzGuideOverlay])
 * never computes a height that would still let the two overlap.
 */
internal val GuidanceBottomReserved: Dp = 64.dp

/** The height of the MRZ guide window in [MrzGuideOverlay]: the dashed box the person lines the MRZ up in. */
internal val GuideBandHeight: Dp = 96.dp

/**
 * The share of the analysis crop's height the live recognizer reads: the centred band of
 * `MlKitMrzTextRecognizer.restrictToMrzBand` (its `MRZ_BAND_HEIGHT_FRACTION`, internal to mrz-camera, so copied
 * here). [OcrBandCoversGuideTest] writes the same value out and fails if this copy drifts.
 */
internal const val OCR_BAND_HEIGHT_FRACTION: Float = 0.18f

/**
 * The shortest analysis crop, in preview units, whose OCR band ([OCR_BAND_HEIGHT_FRACTION]) is as tall as the guide
 * box ([GuideBandHeight]): about 533dp. See [rememberPreviewViewport] (TES-342).
 */
internal val MinAnalysisCropHeight: Dp = GuideBandHeight / OCR_BAND_HEIGHT_FRACTION

/** The gap between the torch toggle ([TorchButton]) and the top and end edges of the live preview. */
internal val TorchEdgePadding: Dp = 16.dp

/** Semantics anchor for the "analyzing photo" screen (mockup 07c). Not user-facing. */
internal const val SAVED_IMAGE_ANALYZING_TEST_TAG: String = "tessera-mrz-saved-image-analyzing"

/** Semantics anchor for the "no MRZ found in this photo" screen (mockup 07b). Not user-facing. */
internal const val SAVED_IMAGE_EMPTY_TEST_TAG: String = "tessera-mrz-saved-image-empty"

/**
 * Holds the current [ScannerUiState] and, via [ScannerScaffold] + [ScannerBody], dispatches the matching
 * screen under the shared chrome (the top-bar ✕ cancel + the method switcher, TES-71). The screen is a
 * one-shot flow: a reading method decodes an MRZ, which routes to the review or read-failed screen (or
 * straight back to the host under [`INSTANT_RETURN`][ReviewMode.INSTANT_RETURN]); a cancel anywhere (the top
 * bar's ✕, or a screen's own back) reports [`Cancelled(USER_DISMISSED)`][DismissReason.USER_DISMISSED]. The
 * start screen is [initialState] over [`enabledMethods`][MrzScannerConfig.enabledMethods], and the switcher
 * flips between the enabled methods (camera → [`Scanning`][ScannerUiState.Scanning], photo → the photo picker
 * via [`AwaitingSavedImagePick`][ScannerUiState.AwaitingSavedImagePick], type →
 * [`ManualRaw`][ScannerUiState.ManualRaw]).
 *
 * The scanner's per-frame result stream drives the state continuously through the pure [reduceCameraResult]
 * reducer (applied in `onCameraResult` below): a decode routes on (guarded by a one-shot latch so a running
 * stream fires only once), a [`CameraInUse`][ScannerUiState.CameraInUse] notice replaces the live preview (the
 * scanner is torn down under it, see [CameraInUseContent]) and recovers only on the next `ON_RESUME` - not
 * from any later frame, since none are flowing - and a [`CameraUnavailable`][ScannerUiState.CameraUnavailable]
 * notice is terminal. After the configured [`struggleTimeout`][MrzScannerConfig.struggleTimeout] with no
 * decode, the preview overlays a neutral "still looking / type it instead" hint (mockup 02). The
 * permission-mode states in [ScannerUiState] are handled inside [CameraCapture], not dispatched here.
 */
@Composable
private fun ScannerFlow(
    config: MrzScannerConfig,
    onResult: (MrzScannerResult) -> Unit,
) {
    // The flow starts on the method [initialState] derives from the consumer's enabledMethods (camera first,
    // else manual entry, else saved image; empty → camera defensively) rather than always camera, so a
    // consumer who disabled camera lands on a working entry point (TES-71).
    //
    // TES-240: the flow state survives a configuration change (rotation, font-scale, locale) IN MEMORY only -
    // a retained holder, never saved instance state - so document data (a reading under review, recognized
    // lines, typed text) never leaves the app's memory. After process death the flow comes back on the start
    // screen of the method in use, from a saved form that holds no document data. See ScannerFlowState.kt
    // (the two layers) and ScannerUiStateSaver.kt (what each variant comes back as). TES-102 first made this
    // state survive a configuration change, through saved instance state; TES-240 moved the document data out
    // of it. The saved fallback is built from config.enabledMethods so its restore gate, gateRestoredState,
    // only lets a restored state through when its method is enabled. Since TES-123 `config` here is the
    // config captured when the screen opened (rememberOpenedConfig, which itself survives the recreation):
    // one config for the whole presentation.
    //
    // By deliberate contrast, the session-scoped helpers declared right below (decodeRouted, the consensus
    // tally) stay plain remember: they describe the LIVE camera session
    // — a latch over a stream, a frame-agreement tally, per-session flags — which restarts fresh after a
    // recreation along with the camera itself, so persisting them would describe a session that no longer
    // exists.
    val flowState = rememberScannerFlowState(config.enabledMethods)
    var uiState: ScannerUiState by flowState::uiState

    // A one-shot latch: once a decode has routed on (to review / read-failed / straight back), later decoded
    // frames from the still-running stream must not re-fire. Kept as flow state (not inside the collector) so
    // it survives the state transitions the collector drives — e.g. a CameraInUse → Scanning transition on
    // the next ON_RESUME.
    var decodeRouted by remember { mutableStateOf(false) }

    // Frame-agreement gate over the live decode stream: a decode routes on only once consensusReads frames
    // read the SAME document, so a transient OCR misread the MRZ checksums cannot catch (e.g. a filler `<`
    // read as a letter in the name field) cannot win on one bad frame. Reset alongside decodeRouted whenever
    // a fresh live session begins. Saved-image / manual entry are one-shot and route without this gate.
    val consensus = remember(config.consensusReads) { MrzDecodeConsensus(config.consensusReads) }

    // Starts a fresh live session: re-arms the decode latch and clears the consensus tally. One place, so
    // the two never drift apart across the call sites that begin a session (resume, pick, method switch,
    // rescan, back to camera).
    val resetLiveSession = {
        decodeRouted = false
        consensus.reset()
    }

    // Wall-clock of the last frame that decoded an MRZ, so the "hold steady" cue lingers briefly instead of
    // strobing: detection flickers frame-to-frame even on a steady card (a miss between two decodes is normal),
    // so the cue is cleared only after GATHERING_CUE_LINGER_MS with no decode — long enough to bridge the
    // gaps, short enough to drop promptly once the document actually leaves. A 1-element holder (not Compose
    // state) so updating it never triggers recomposition. `elapsedRealtime` is monotonic (no wall-clock jumps).
    val lastDecodeAtMs = remember { longArrayOf(0L) }

    // TES-103: wall-clock of the last frame that read a document the app does not accept, so the live notice
    // stays while that document is in view and drops NOT_ACCEPTED_NOTICE_LINGER_MS after it leaves. Same
    // non-state holder as lastDecodeAtMs.
    val lastNotAcceptedAtMs = remember { longArrayOf(0L) }

    // TES-93: the in-progress manual-entry text, hoisted here (survives the flow's lifetime) rather than
    // living only inside ScannerUiState.ManualRaw — which onSelectMethod / rescan used to rebuild from scratch
    // (an empty ManualRaw()), silently discarding whatever the user had typed on a Manual→other→Manual
    // round trip. TES-240: typed text is document data, so it lives in the same retained in-memory holder as
    // the flow state - it survives a configuration change, never process death (it was rememberSaveable).
    var manualDraft: String by flowState::manualDraft

    // A short confirming haptic when a live-camera read is accepted — the hands-free "it scanned" cue. Honours
    // the device's system haptic setting; opt-out via config.hapticFeedback. Camera path only (manual/saved
    // image get their own tap/selection feedback).
    val haptics = LocalHapticFeedback.current

    // Which permission face (grant / permanently-denied) the camera area is currently showing, or null when
    // the permission is granted or the camera screen is not up. Reported by CameraCapture (the permission
    // state is computed there, from live signals — it is deliberately not a ScannerUiState variant), hoisted
    // here only so the cancel below can carry an honest reason (TES-115). Transient by design: recomputed by
    // CameraCapture on every ON_RESUME, so it needs no saver.
    var permissionFace by remember { mutableStateOf<PermissionScreenState?>(null) }

    // TES-115: the ✕ (and Back at the root — the BackHandler reuses this exact lambda) reports WHY the flow
    // ended, not just that it did: closed from the terminal camera-error screen → CAMERA_UNAVAILABLE; closed
    // from a permission face → PERMISSION_DENIED; any other screen → USER_DISMISSED. The decision is the pure
    // dismissReasonFor so it is host-testable.
    val onCancel = { onResult(MrzScannerResult.Cancelled(dismissReasonFor(uiState, permissionFace))) }

    // The session-level scan-timeout deadline (TES-124) ends the flow as Cancelled(TIMED_OUT). Distinct reason
    // from USER_DISMISSED — the host can tell "the user gave up" apart from "my time budget elapsed".
    val onTimedOut = { onResult(MrzScannerResult.Cancelled(DismissReason.TIMED_OUT)) }

    // Routing the moment the reader decodes an MRZ, delegated to the pure decision in routeDecode: a parse
    // failure shows the "couldn't read" screen, instant-return hands the decode straight back, and review
    // mode parks it on the review screen. Kept pure (no camera, no Compose) so it is host-unit-testable.
    //
    // TES-103: a reading the app does not accept (config.acceptedDocumentTypes) - a kind outside the set, or a
    // kind that could not be told under a limited set - is never reviewed or returned; each method states it
    // in its own place and lets the person go on: the photo method shows its not-accepted screen, manual
    // entry stays on the entry screen with a note, and the camera shows a notice over the preview (the camera
    // path filters before it gets here, in stepLiveDecode, so the CAMERA branch is only a fallback).
    val routeDecoded = { decoded: MrzScanResult.Decoded, source: ScanMethod ->
        when (val route = routeDecode(decoded, config.reviewMode, config.acceptedDocumentTypes)) {
            is DecodeRoute.ShowReadFailed -> {
                uiState = ScannerUiState.ReadFailed(route.capturedText)
            }

            is DecodeRoute.ReturnConfirmed -> {
                onResult(MrzScannerResult.Confirmed(route.decoded))
            }

            is DecodeRoute.ShowReview -> {
                uiState = ScannerUiState.Review(route.decoded, source)
            }

            is DecodeRoute.NotAccepted -> {
                uiState = notAcceptedStateFor(source, route.read, uiState, manualDraft)
            }
        }
    }

    // The continuous state reducer over the scanner's result stream. Every per-frame result runs through the
    // pure reduceCameraResult and the resulting CameraFlowEffect is applied to uiState here — so the flow's
    // reaction to each result kind (decode, camera-in-use, camera-unavailable, transient miss) is a pure,
    // host-testable decision, and this callback only applies it. CameraInUse is NOT recovered from here: the
    // notice replaces the live preview (CameraInUseContent, see ScannerBody), so the scanner is torn down and
    // no further results reach this callback while it is showing — recovery is the ON_RESUME observer below,
    // the only path back to Scanning. Repeated GoDecoded frames are guarded by the decodeRouted latch (route
    // only the first).
    val onCameraResult = { result: MrzScanResult ->
        when (val effect = reduceCameraResult(result)) {
            is CameraFlowEffect.GoDecoded -> {
                // Live camera is continuous: a parse Failure is a transient bad frame (blurred/garbled OCR —
                // e.g. a chevron misread), not a verdict. Keep scanning and wait for a clean frame rather than
                // committing the flow to a read-failed screen on one bad read (TES-86). Only a parseable read
                // (Success / PartialSuccess — a check-digit mismatch still routes to review, Principle 1)
                // routes on; the struggle hint + manual-entry escape cover persistent trouble. Manual entry
                // and saved-image are one-shot, so they still surface a failure via read-failed (their own path
                // in ScannerBody). The latch only trips on a routed read, so a later clean frame still decodes.
                //
                // A parseable frame is offered to the consensus gate rather than routed on sight: it routes
                // only once consensusReads frames agree on the same document, so a transient misread the MRZ
                // has no check digit for (a filler `<` read as a letter in the name — MORGAN<→MORGANK) can't win
                // on one frame. Gathering → keep scanning; Confirmed → route once (the latch stops repeats).
                //
                // TES-103: the pure stepLiveDecode also applies the app's intake rule. A reading the frames agree
                // on but the app does not accept never trips the latch and never counts as the confirmed reading:
                // the consensus is reset, the preview shows a notice, and the session keeps scanning, so a later
                // document of an accepted kind still routes. With every kind accepted (the default) it behaves
                // exactly as before.
                when (
                    val step =
                        stepLiveDecode(
                            decoded = effect.decoded,
                            alreadyRouted = decodeRouted,
                            consensus = consensus,
                            acceptedDocumentTypes = config.acceptedDocumentTypes,
                        )
                ) {
                    LiveDecodeStep.Ignore -> {}

                    is LiveDecodeStep.Route -> {
                        decodeRouted = true
                        if (config.hapticFeedback) haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                        routeDecoded(step.decoded, ScanMethod.CAMERA)
                    }

                    // Frames are agreeing but the threshold isn't met yet — surface the "hold steady" cue so
                    // the consensus wait reads as active feedback. Only while actually scanning, and getting a
                    // decode means we're making progress, so it supersedes any struggling hint.
                    LiveDecodeStep.Gathering -> {
                        lastDecodeAtMs[0] = SystemClock.elapsedRealtime()
                        val current = uiState
                        if (current is ScannerUiState.Scanning && (!current.gathering || current.notAccepted != null)) {
                            // copy() so a struggling flag already latched is preserved UNDER the gathering
                            // cue — the two are render-precedence, not mutually exclusive; the one-shot
                            // struggle timer never re-fires, so overwriting it here would kill the "still
                            // looking / Enter details manually" escape for the rest of the session. A new
                            // reading gathering also replaces a not-accepted notice (TES-103).
                            uiState = current.copy(gathering = true, notAccepted = null)
                        }
                    }

                    // TES-103: a not-accepted document is still in view. No "hold steady" cue (it is not heading
                    // for review); only keep the notice alive while it shows.
                    is LiveDecodeStep.NotAcceptedGathering -> {
                        lastNotAcceptedAtMs[0] = SystemClock.elapsedRealtime()
                    }

                    is LiveDecodeStep.NotAccepted -> {
                        lastNotAcceptedAtMs[0] = SystemClock.elapsedRealtime()
                        val next = showNotAcceptedNotice(uiState, step.read)
                        if (next != uiState) uiState = next
                    }
                }
            }

            CameraFlowEffect.GoCameraInUse -> {
                uiState = ScannerUiState.CameraInUse
            }

            CameraFlowEffect.GoCameraUnavailable -> {
                uiState = ScannerUiState.CameraUnavailable
            }

            // A transient miss (NoMrzFound / OcrFailed). No routing. This can only be observed while the live
            // preview is actually running (Scanning), never while a CameraInUse notice is showing — that notice
            // replaces the preview and tears the scanner down, so this callback is not invoked at all until the
            // next ON_RESUME re-mounts it (see the DisposableEffect below). The one clean-up here is the "hold
            // steady" cue: it drops if it was showing, because the MRZ has left the frame and the cue must not
            // linger over an empty preview. The consensus tally is kept (a brief occlusion shouldn't lose
            // progress); it resets only on confirm / rescan / method switch.
            is CameraFlowEffect.StayScanning -> {
                val current = uiState
                if (current is ScannerUiState.Scanning) {
                    var next = current
                    // Clear the cue only after the linger window with no decode, so a single miss between two
                    // decodes (normal even on a steady card) does not strobe it; a document that has actually
                    // left the frame stops producing decodes and clears within GATHERING_CUE_LINGER_MS.
                    if (next.gathering && SystemClock.elapsedRealtime() - lastDecodeAtMs[0] > GATHERING_CUE_LINGER_MS) {
                        next = next.copy(gathering = false)
                    }
                    // TES-103: the not-accepted notice drops a while after that document left the view, so the
                    // framing guide (or the struggling hint) comes back.
                    if (next.notAccepted != null &&
                        SystemClock.elapsedRealtime() - lastNotAcceptedAtMs[0] > NOT_ACCEPTED_NOTICE_LINGER_MS
                    ) {
                        next = next.copy(notAccepted = null)
                    }
                    if (next != current) uiState = next
                }
            }
        }
    }

    val onManualEntry = { uiState = ScannerUiState.ManualRaw(text = manualDraft) }

    // Retry the camera when the app returns to the foreground while stuck on the camera-in-use notice. That
    // notice replaces the live preview (CameraInUseContent), so the scanner is torn down — and CameraX does
    // NOT auto-retry after ERROR_CAMERA_DISCONNECTED (device-observed: willAttemptRetry=false when another app
    // grabbed the camera). So the "recover on the next clean frame" path can never fire: no scanner, no frames.
    // On ON_RESUME we instead flip back to Scanning, which re-mounts CameraPreview with a fresh scanner and a
    // fresh camera-open attempt; if the camera is free now it streams, and if it is still held it re-errors to
    // CameraInUse and the next resume retries. Only from CameraInUse (recoverable) — CameraUnavailable stays.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME && uiState is ScannerUiState.CameraInUse) {
                    resetLiveSession()
                    uiState = ScannerUiState.Scanning()
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // Route a picked saved image through the SavedImageMrzReader, entirely on-device, then apply the pure
    // mapSavedImageResult: a single decode → routeDecode (identical to a camera decode); nothing readable →
    // the empty screen. The reader is built, used, and closed per pick (it owns the ML Kit recognizer's
    // lifetime). Saved-image reading is opt-in and off by default — reaching this flow at all means the
    // consumer enabled ScanMethod.SAVED_IMAGE, which IS the acknowledgement (ADR-023), so the
    // SavedImageReadingAcknowledgement is constructed here internally with no separate user screen. Arm the
    // decode latch afresh so a fresh single-decode route fires.
    val readPickedImage = { uri: Uri ->
        uiState = ScannerUiState.SavedImageAnalyzing
        scope.launch {
            val acknowledgement = SavedImageReadingAcknowledgement()
            val result =
                SavedImageMrzReader(
                    acknowledgement = acknowledgement,
                    recognizer = mlKitSavedImageRecognizer(acknowledgement, context),
                    // LENIENT strips whitespace before shape-matching, exactly as the live camera does (TES-86):
                    // ML Kit routinely injects spaces into MRZ lines (device-observed — e.g. a 30-char TD1 line
                    // read as 32 with two stray spaces), and under STRICT those lines fail their fixed width so
                    // the MRZ band is never detected and any real photo reads as "No MRZ found". Whitespace is
                    // never meaningful in an MRZ, so stripping it is safe.
                    mode = ParsingMode.LENIENT,
                    // Single read, like the live camera — no tolerant candidate enumeration and no "Choose the
                    // reading" screen. A photo takes its one best read straight to review; if OCR misread an
                    // ambiguous glyph, the review's check-digit observations surface it (‼) and the user rescans,
                    // the same safety net the camera has. (Headless consumers can still opt into tolerant reading
                    // via SavedImageMrzReader directly.)
                    tolerant = false,
                ).use { reader -> reader.read(uri) }
            resetLiveSession()
            when (val outcome = mapSavedImageResult(result)) {
                is SavedImageOutcome.SingleDecode -> routeDecoded(outcome.decoded, ScanMethod.SAVED_IMAGE)
                SavedImageOutcome.Empty -> uiState = ScannerUiState.SavedImageEmpty
            }
        }
        Unit
    }

    // The system photo picker, restricted to images. Registered here (a launcher must be created in
    // composition, not inside a callback); a null Uri means the user dismissed the picker with no selection,
    // so nothing changes (the AwaitingSavedImagePick prompt then offers a re-pick). enterSavedImage() launches
    // it — reached from the method switcher's Photo tab and the SAVED_IMAGE-only initial state (TES-71).
    val savedImagePicker =
        rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
            if (uri != null) readPickedImage(uri)
        }
    val enterSavedImage = {
        savedImagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    // TES-102: a saveable latch guarding the auto-launch below. Before this latch, a configuration change
    // (rotation, font-scale, locale) that landed the restored flow back on AwaitingSavedImagePick re-fired
    // this effect from scratch — rotating while sitting on the dismissed-picker PROMPT silently re-opened the
    // system picker with no new user gesture, and rotating while the picker itself was up double-launched it.
    // rememberSaveable so the latch's own true/false survives the SAME recreation the flow state does, and it
    // is checked (not just set) before calling enterSavedImage() below: a restore lands on this effect with
    // the latch already true (it was set true the first time this state was entered, before the recreation),
    // so the re-fire is suppressed and the prompt just re-shows quietly. Every GENUINE in-session transition
    // into the state still auto-launches exactly as before: entering it for the first time flips this from
    // false, and LEAVING the state (the else branch below) resets it back to false, so a later re-entry (the
    // switcher's Photo tab, a rescan back into saved-image) auto-launches again. Direct enterSavedImage()
    // calls elsewhere in the flow — the prompt's own "Choose a photo" button, returnToSource, SavedImageEmpty's
    // re-pick — are a different code path entirely and are unaffected by this latch.
    var savedImagePickAutoLaunched by rememberSaveable { mutableStateOf(false) }

    // The method switcher's Photo tab and the SAVED_IMAGE-only initial state both land on
    // AwaitingSavedImagePick; entering it launches the picker. Keyed on the state object so a re-entry (e.g.
    // switch away and back to Photo) re-fires this effect — AwaitingSavedImagePick is a data object, so its
    // identity is stable across recompositions and the effect fires once per transition into it, not on every
    // recompose — but savedImagePickAutoLaunched (see above) still gates the ACTUAL launch on top of that.
    LaunchedEffect(uiState) {
        if (uiState == ScannerUiState.AwaitingSavedImagePick) {
            if (!savedImagePickAutoLaunched) {
                savedImagePickAutoLaunched = true
                enterSavedImage()
            }
        } else {
            savedImagePickAutoLaunched = false
        }
    }

    // Switching reading method from the switcher: camera → Scanning, photo → the await-pick launcher state,
    // type → ManualRaw (TES-93: prefilled from the hoisted manualDraft, not a fresh empty entry — a
    // Manual→other→Manual round trip must not silently discard what the user already typed). Re-arm the
    // decode latch so a fresh method's first decode routes on (a previous decode may have set it). Pure target
    // selection; the picker for Photo is launched by the LaunchedEffect above.
    val onSelectMethod = { method: ScanMethod ->
        resetLiveSession()
        uiState =
            when (method) {
                ScanMethod.CAMERA -> ScannerUiState.Scanning()
                ScanMethod.SAVED_IMAGE -> ScannerUiState.AwaitingSavedImagePick
                ScanMethod.MANUAL_ENTRY -> ScannerUiState.ManualRaw(text = manualDraft)
            }
    }

    // Returns to whichever reading method produced a [ScannerUiState.Review] — the shared decision behind
    // BOTH the review's "Rescan / Try another photo / Edit entry" secondary action AND the system Back key
    // from a non-expanded review (TES-92 / TES-96): camera → the live preview, photo → re-open the picker,
    // manual → the entry screen, PREFILLED with the lines that were actually submitted for this review
    // (TES-93 — editing a manual-provenance reading should not start from a blank field). Arms the decode
    // latch and the struggle gate afresh so the target method starts clean.
    val returnToSource = { review: ScannerUiState.Review ->
        resetLiveSession()
        when (review.source) {
            ScanMethod.CAMERA -> {
                uiState = ScannerUiState.Scanning()
            }

            ScanMethod.SAVED_IMAGE -> {
                enterSavedImage()
            }

            ScanMethod.MANUAL_ENTRY -> {
                manualDraft =
                    review.decoded.recognizedText.lines
                        .joinToString(separator = "\n") { it.text }
                uiState = ScannerUiState.ManualRaw(text = manualDraft)
            }
        }
    }

    // TES-151: fired once, after the configured struggleTimeout elapses with no decode (the timer itself lives
    // in CameraPreview, per scanning session). The timer alone decides: the hint is a generic tip, not a claim
    // about what the camera sees, so it shows whether or not OCR ever returned text.
    val onStruggling = { uiState = struggleAfterTimeout(uiState) }

    // TES-92: the system Back key is owned inside the scanner rather than left to the platform default (which
    // would just finish the hosting Activity, an inconsistent escape compared to the top-bar ✕). The decision
    // is the pure, host-testable backEffect(): collapse the expanded review, return a non-expanded review to
    // its source method (identical to the secondary action above), reopen the saved-image capture prompt from
    // read-failed / the saved-image prompts, or — at the root capture screen — cancel exactly like the ✕
    // (reusing the same onCancel invocation, never a different code path).
    BackHandler {
        when (val effect = backEffect(uiState, cameraEnabled = ScanMethod.CAMERA in config.enabledMethods)) {
            BackEffect.Collapse -> {
                val review = uiState as ScannerUiState.Review
                uiState = review.copy(expanded = false)
            }

            is BackEffect.ReturnToSource -> {
                returnToSource(effect.review)
            }

            BackEffect.ReenterSavedImagePick -> {
                enterSavedImage()
            }

            BackEffect.ReturnToCamera -> {
                resetLiveSession()
                uiState = ScannerUiState.Scanning()
            }

            BackEffect.Cancel -> {
                onCancel()
            }
        }
    }

    // The session-level scan-timeout deadline (TES-124): the host's bound on the whole session, so it lives
    // HERE at the flow level (not in the camera preview) and runs across every screen. Returns the time left for
    // the countdown chip (null when scanTimeout is INFINITE → no deadline, no chip), and ends the flow as
    // Cancelled(TIMED_OUT) when it elapses — on whatever screen the user is on.
    val scanTimeRemaining = rememberScanDeadline(config.scanTimeout, onElapsed = onTimedOut)

    ScannerScaffold(
        enabledMethods = config.enabledMethods,
        currentState = uiState,
        onClose = onCancel,
        onSelectMethod = onSelectMethod,
        timeRemaining = scanTimeRemaining,
    ) {
        ScannerBody(
            state = uiState,
            config = config,
            onResult = onResult,
            onDecoded = routeDecoded,
            onCameraResult = onCameraResult,
            onManualEntry = onManualEntry,
            onCancel = onCancel,
            enterSavedImage = enterSavedImage,
            setState = { uiState = it },
            onManualDraftChange = { manualDraft = it },
            onRescanFromReview = returnToSource,
            onStruggling = onStruggling,
            onPermissionFaceChange = { permissionFace = it },
        )
    }
}

/**
 * The per-state screen dispatch - the exhaustive `when` over [ScannerUiState], rendered inside the
 * [ScannerScaffold] body (so the shared top bar + method switcher sit above it, TES-71). Split out of
 * [ScannerFlow] purely so the flow function stays readable; it holds no state of its own, receiving the
 * flow's callbacks. [onDecoded] is the flow's own decode routing (the manual-entry success path shares it with the camera and saved-image paths); [setState] mutates the flow's `uiState`; [onManualDraftChange] keeps the flow's hoisted
 * manual-entry draft in sync with every edit (TES-93); [onRescanFromReview] is the flow's shared
 * `returnToSource` decision, reused here for the Review screen's secondary action and in [ScannerFlow]'s
 * `BackHandler` (TES-92 / TES-96) so the two paths can never drift apart; [onStruggling] is the flow's
 * TES-151 struggle-timeout decision, fired once the struggle timeout elapses.
 */
@Composable
private fun ScannerBody(
    state: ScannerUiState,
    config: MrzScannerConfig,
    onResult: (MrzScannerResult) -> Unit,
    onDecoded: (MrzScanResult.Decoded, ScanMethod) -> Unit,
    onCameraResult: (MrzScanResult) -> Unit,
    onManualEntry: () -> Unit,
    onCancel: () -> Unit,
    enterSavedImage: () -> Unit,
    setState: (ScannerUiState) -> Unit,
    onManualDraftChange: (String) -> Unit,
    onRescanFromReview: (ScannerUiState.Review) -> Unit,
    onStruggling: () -> Unit,
    onPermissionFaceChange: (PermissionScreenState?) -> Unit,
) {
    // The manual-entry escape (the struggling hint, both camera-status notices, and the permission gate all
    // offer "Enter details manually") is shown only when the consumer actually enabled MANUAL_ENTRY — a
    // camera-only config must not route the user into, and strand them on, a screen they cannot reach any
    // other way (the switcher already respects enabledMethods; this closes the same gap on the camera path).
    val showManualEntry = ScanMethod.MANUAL_ENTRY in config.enabledMethods

    when (state) {
        is ScannerUiState.Scanning -> {
            CameraCapture(
                config = config,
                struggling = state.struggling,
                gathering = state.gathering,
                notAccepted = state.notAccepted,
                onCameraResult = onCameraResult,
                onStruggling = onStruggling,
                onManualEntry = onManualEntry,
                showManualEntry = showManualEntry,
                onPermissionFaceChange = onPermissionFaceChange,
            )
        }

        is ScannerUiState.CameraInUse -> {
            CameraInUseContent(onManualEntry = onManualEntry, showManualEntry = showManualEntry)
        }

        is ScannerUiState.CameraUnavailable -> {
            CameraUnavailableContent(onManualEntry = onManualEntry, showManualEntry = showManualEntry)
        }

        is ScannerUiState.Review -> {
            ReviewContent(
                decoded = state.decoded,
                expanded = state.expanded,
                onToggleExpanded = { setState(state.copy(expanded = !state.expanded)) },
                onUse = { onResult(MrzScannerResult.Confirmed(state.decoded)) },
                // The secondary action ("Rescan" / "Try another photo" / "Edit entry", per provenance) returns
                // to the METHOD that produced this review — the flow's shared returnToSource decision
                // (onRescanFromReview), the SAME one the BackHandler uses for a non-expanded review (TES-92 /
                // TES-96), so the two paths can never disagree about where "back" goes.
                onRescan = { onRescanFromReview(state) },
            )
        }

        is ScannerUiState.ReadFailed -> {
            ReadFailedContent(
                capturedText = state.capturedText,
                // Read-failed is only ever reached from the saved-image flow (a picked photo that did not
                // parse) — never the live camera (a camera Failure just keeps scanning) and no longer from
                // manual entry (that now stays inline, below). So "try again" re-opens the photo picker, not
                // the camera.
                onTryAgain = enterSavedImage,
                // The read-failed / error escape into manual entry (also reachable from the method switcher).
                onManualEntry = onManualEntry,
                showManualEntry = showManualEntry,
            )
        }

        is ScannerUiState.ManualRaw -> {
            ManualRawContent(
                state = state,
                // Any edit clears a prior parse-failed note (the input the user is fixing is no longer
                // "failed") AND is mirrored into the flow's hoisted manualDraft (TES-93), so the text survives
                // a method switch away and back, or a rescan back into manual entry.
                onTextChange = {
                    onManualDraftChange(it)
                    setState(state.copy(text = it, parseFailed = false, notAccepted = null))
                },
                // Assemble a Decoded from the typed text (pure, host-tested; format auto-detected, TES-100). A
                // Success / PartialSuccess routes to review (or straight back under INSTANT_RETURN). A parse
                // Failure stays HERE with an inline note — the typed text is preserved and there is no jump to
                // the camera-flavoured read-failed screen (which mislabels typed input "blurred or partial" and
                // offers a confusing "try again → camera"). The manual-entry read method flows through on
                // success, so review shows "Read by manual entry" with no extra wiring.
                onRead = {
                    val decoded = assembleManualDecoded(state.text)
                    if (decoded.parse is ParseResult.Failure) {
                        setState(state.copy(parseFailed = true))
                    } else {
                        onDecoded(decoded, ScanMethod.MANUAL_ENTRY)
                    }
                },
                acceptedDocumentTypes = config.acceptedDocumentTypes,
            )
        }

        ScannerUiState.AwaitingSavedImagePick -> {
            // Entering this state launches the picker (a LaunchedEffect in ScannerFlow). This content only
            // shows if that pick was dismissed with no photo — a neutral re-pick prompt so the screen is never
            // blank (TES-71).
            AwaitingSavedImagePickContent(onChoosePhoto = enterSavedImage)
        }

        ScannerUiState.SavedImageAnalyzing -> {
            SavedImageAnalyzingContent()
        }

        ScannerUiState.SavedImageEmpty -> {
            SavedImageEmptyContent(
                onChooseDifferent = enterSavedImage,
                onManualEntry = onManualEntry,
                showManualEntry = showManualEntry,
            )
        }

        is ScannerUiState.SavedImageNotAccepted -> {
            SavedImageNotAcceptedContent(
                read = state.read,
                acceptedDocumentTypes = config.acceptedDocumentTypes,
                onChooseDifferent = enterSavedImage,
                onManualEntry = onManualEntry,
                showManualEntry = showManualEntry,
            )
        }
        // (The camera-initializing state is not a flow state at all — CameraPreview renders it from a null
        // preview surface, see there.)
    }
}

/**
 * Where a decoded reading routes, decided purely from the parse verdict and the configured [ReviewMode].
 * A parse failure is never an accepted reading; instant-return returns a non-failure decode straight to the
 * host; review mode parks it for the user. Extracted from [ScannerFlow] as a pure, Compose-free decision so
 * the routing (including the reader-not-oracle rule that a `PartialSuccess` still routes to review, not
 * away) is host-unit-testable without a camera.
 */
internal sealed interface DecodeRoute {
    /** The decode did not parse; show the "couldn't read" screen with the captured text. */
    data class ShowReadFailed(
        val capturedText: io.lightine.tessera.mrz.camera.RecognizedText,
    ) : DecodeRoute

    /** Instant-return: hand the decode straight back to the host as `Confirmed`, no review step. */
    data class ReturnConfirmed(
        val decoded: MrzScanResult.Decoded,
    ) : DecodeRoute

    /** Review mode: park the decode on the review screen for the user to accept or rescan. */
    data class ShowReview(
        val decoded: MrzScanResult.Decoded,
    ) : DecodeRoute

    /**
     * TES-103: the reading is of kind [read], which the app's
     * [`acceptedDocumentTypes`][MrzScannerConfig.acceptedDocumentTypes] does not accept - a category outside
     * the set, or a kind the SDK could not tell under a limited set. Not reviewed, not returned; the screen
     * states what was read (or that it could not be told) and what the app accepts.
     */
    data class NotAccepted(
        val read: NotAcceptedKind,
    ) : DecodeRoute
}

/**
 * The routing decision for a decoded reading. A [`ParseResult.Failure`][ParseResult.Failure] routes to
 * [DecodeRoute.ShowReadFailed] regardless of mode; otherwise [ReviewMode.INSTANT_RETURN] routes to
 * [DecodeRoute.ReturnConfirmed] and [ReviewMode.REVIEW] to [DecodeRoute.ShowReview]. A `PartialSuccess`
 * (check-digit mismatch) is a non-failure and follows the same path as `Success` - the UI never treats a
 * mismatch as a failure or diverts it (Principle 1).
 *
 * TES-103: a non-failure reading the app does not accept ([notAcceptedKind] under [acceptedDocumentTypes])
 * routes to [DecodeRoute.NotAccepted] in BOTH modes, so it is never returned under instant-return. TES-341: a
 * reading whose kind could not be told (`broadCategory` is `null`) is refused the same way when the app
 * limits the kinds, and is not filtered with the default. With every category accepted (the default) the
 * routing is exactly as before.
 */
internal fun routeDecode(
    decoded: MrzScanResult.Decoded,
    reviewMode: ReviewMode,
    acceptedDocumentTypes: Set<DocumentCategory> = DocumentCategory.entries.toSet(),
): DecodeRoute {
    if (decoded.parse is ParseResult.Failure) return DecodeRoute.ShowReadFailed(decoded.recognizedText)
    notAcceptedKind(decoded, acceptedDocumentTypes)?.let { return DecodeRoute.NotAccepted(it) }
    return if (reviewMode == ReviewMode.INSTANT_RETURN) DecodeRoute.ReturnConfirmed(decoded) else DecodeRoute.ShowReview(decoded)
}

/**
 * What the system Back key should do from the current [ScannerUiState] - the pure decision behind
 * [ScannerFlow]'s `BackHandler` (TES-92). Extracted Compose-free, mirroring [routeDecode] / [reduceCameraResult],
 * so the mapping is host-unit-testable without triggering a real back-press dispatcher.
 */
internal sealed interface BackEffect {
    /** Collapse the expanded all-fields review back to the summary (mirrors "Show less ▴"). */
    data object Collapse : BackEffect

    /** Return to whichever method produced this (non-expanded) review - identical to its secondary action. */
    data class ReturnToSource(
        val review: ScannerUiState.Review,
    ) : BackEffect

    /** Reopen the saved-image capture prompt (from read-failed, which is only ever reached via saved-image). */
    data object ReenterSavedImagePick : BackEffect

    /** Return to the live camera (from a saved-image prompt reached by switching away from Camera). */
    data object ReturnToCamera : BackEffect

    /** Nothing further to unwind to - cancel exactly like the top-bar ✕. */
    data object Cancel : BackEffect
}

/**
 * The Back decision for [state], decided purely from the state and whether the camera is one of the
 * consumer's enabled methods (TES-92):
 *  * an expanded [`Review`][ScannerUiState.Review] → [BackEffect.Collapse];
 *  * a non-expanded `Review` → [BackEffect.ReturnToSource] (the same target its own secondary action uses);
 *  * [`ReadFailed`][ScannerUiState.ReadFailed] (reached only from the saved-image flow) →
 *    [BackEffect.ReenterSavedImagePick];
 *  * the saved-image prompts ([`AwaitingSavedImagePick`][ScannerUiState.AwaitingSavedImagePick] /
 *    [`SavedImageEmpty`][ScannerUiState.SavedImageEmpty] /
 *    [`SavedImageNotAccepted`][ScannerUiState.SavedImageNotAccepted]) → back to the live camera when it is enabled
 *    ([BackEffect.ReturnToCamera] - this is how a user who switched Camera→Photo gets back), otherwise
 *    [BackEffect.Cancel] (saved-image is the actual entry point here, so there is nowhere else to go);
 *  * every other state (the root capture screens - [`Scanning`][ScannerUiState.Scanning],
 *    [`ManualRaw`][ScannerUiState.ManualRaw] - and the notice / gate screens with no back target of their own)
 *    → [BackEffect.Cancel], identical to the top-bar ✕.
 */
internal fun backEffect(
    state: ScannerUiState,
    cameraEnabled: Boolean,
): BackEffect =
    when (state) {
        is ScannerUiState.Review -> {
            if (state.expanded) BackEffect.Collapse else BackEffect.ReturnToSource(state)
        }

        is ScannerUiState.ReadFailed -> {
            BackEffect.ReenterSavedImagePick
        }

        ScannerUiState.AwaitingSavedImagePick, ScannerUiState.SavedImageEmpty, is ScannerUiState.SavedImageNotAccepted -> {
            if (cameraEnabled) BackEffect.ReturnToCamera else BackEffect.Cancel
        }

        else -> {
            BackEffect.Cancel
        }
    }

/**
 * The [DismissReason] a close (the top-bar ✕, or Back at the root - both run the same cancel) carries,
 * decided purely from what the user was looking at when they closed (TES-115): the terminal camera-error
 * screen → [DismissReason.CAMERA_UNAVAILABLE]; a permission face over the camera area (grant or
 * permanently-denied - [permissionFace] is non-null only while one is actually showing) →
 * [DismissReason.PERMISSION_DENIED]; anything else - including the recoverable in-use notice, which is not
 * terminal - → [DismissReason.USER_DISMISSED]. Reports what happened, decides nothing beyond it: whether an
 * unusable camera or an ungranted permission matters is the host's call.
 */
internal fun dismissReasonFor(
    state: ScannerUiState,
    permissionFace: PermissionScreenState?,
): DismissReason =
    when {
        state is ScannerUiState.CameraUnavailable -> DismissReason.CAMERA_UNAVAILABLE
        state is ScannerUiState.Scanning && permissionFace != null -> DismissReason.PERMISSION_DENIED
        else -> DismissReason.USER_DISMISSED
    }

/**
 * What one scanner result means for the flow state - the pure decision [reduceCameraResult] returns, applied
 * by [ScannerFlow]'s `onCameraResult`. Extracted (Compose-free, camera-free) so the flow's reaction to the
 * per-frame result stream is host-unit-testable without a real CameraX device, mirroring how [routeDecode]
 * makes the decode routing testable.
 */
internal sealed interface CameraFlowEffect {
    /** A decode is available; route it exactly as [routeDecode] decides (then the one-shot latch stops repeats). */
    data class GoDecoded(
        val decoded: MrzScanResult.Decoded,
    ) : CameraFlowEffect

    /**
     * Another app holds the camera (recoverable). Show the in-use notice - which replaces the live preview, so
     * the scanner is torn down under it; recovery is the flow's `ON_RESUME` observer re-mounting a fresh
     * preview, not anything this stream produces (there is no retry button).
     */
    data object GoCameraInUse : CameraFlowEffect

    /** The camera cannot be started (terminal). Show the unavailable notice; no auto-recovery, no retry. */
    data object GoCameraUnavailable : CameraFlowEffect

    /** A transient per-frame miss (`NoMrzFound` / `OcrFailed`) - keep scanning, no routing. */
    data object StayScanning : CameraFlowEffect
}

/**
 * The flow-state decision for one [MrzScanResult] off the scanner's stream, decided purely from the result
 * kind:
 *  * a [`Decoded`][MrzScanResult.Decoded] → [CameraFlowEffect.GoDecoded];
 *  * a [`CaptureError`][MrzScanResult.CaptureError] carrying [`CameraInUse`][CameraError.CameraInUse] →
 *    [CameraFlowEffect.GoCameraInUse] (recoverable - but only on the next `ON_RESUME`, not from this stream;
 *    no retry button);
 *  * a `CaptureError` carrying [`CameraUnavailable`][CameraError.CameraUnavailable] →
 *    [CameraFlowEffect.GoCameraUnavailable] (terminal);
 *  * a `CaptureError` carrying [`OcrFailed`][CameraError.OcrFailed] (a transient per-frame OCR miss) and a
 *    [`NoMrzFound`][MrzScanResult.NoMrzFound] → [CameraFlowEffect.StayScanning].
 *
 * [`PermissionDenied`][CameraError.PermissionDenied] is not mapped to a distinct effect here: the screen's
 * own permission gate ([CameraCapture]) owns the permission path before the stream starts, so a
 * permission-denied capture error keeps scanning (the gate governs it). Pure and Compose-free so the
 * whole mapping is unit-testable off-device.
 */
internal fun reduceCameraResult(result: MrzScanResult): CameraFlowEffect =
    when (result) {
        is MrzScanResult.Decoded -> {
            CameraFlowEffect.GoDecoded(result)
        }

        is MrzScanResult.NoMrzFound -> {
            CameraFlowEffect.StayScanning
        }

        is MrzScanResult.CaptureError -> {
            when (result.error) {
                is CameraError.CameraInUse -> CameraFlowEffect.GoCameraInUse
                is CameraError.CameraUnavailable -> CameraFlowEffect.GoCameraUnavailable
                is CameraError.OcrFailed -> CameraFlowEffect.StayScanning
                is CameraError.PermissionDenied -> CameraFlowEffect.StayScanning
            }
        }
    }

/**
 * The state after the struggle timeout fires (TES-151): a live [ScannerUiState.Scanning] session that is not
 * already struggling turns the hint on; any other state is untouched. The timer alone decides: it does not
 * depend on whether OCR returned any text, because the hint is a generic tip ("more light, or a little
 * farther away"), not a claim about what the camera sees. Pure so the rule is host-testable without a timer.
 */
internal fun struggleAfterTimeout(current: ScannerUiState): ScannerUiState =
    if (current is ScannerUiState.Scanning && !current.struggling) current.copy(struggling = true) else current

/**
 * Waits for the camera to become active - the first non-null element of [surfaceRequests] (the live-preview
 * `SurfaceRequest`, published only once CameraX binds and opens the camera) - then waits [timeout] and invokes
 * [onElapsed]. This is what makes the camera-scoped [`struggleTimeout`][MrzScannerConfig.struggleTimeout] measure
 * time the user spent *actively scanning* rather than time that includes camera boot: before this gate the
 * "still looking" hint could appear while the preview was still on the loading state. (The session-level
 * [`scanTimeout`][MrzScannerConfig.scanTimeout] deadline does NOT use this - it is not camera-scoped; see
 * [rememberScanDeadline].)
 *
 * A non-finite [timeout] ([Duration.INFINITE]) never arms. If the camera never becomes active the function
 * suspends at [first] - the loading state carries no struggle deadline of its own; the camera-status
 * notices (in-use / unavailable) own the not-opening paths, and the composition leaving cancels this. Generic
 * over the surface element type and Compose-free so the start-gating is host-testable with virtual time and no
 * real camera; the caller passes `scanner.surfaceRequest`.
 */
internal suspend fun <T> awaitCameraActiveThenTimeout(
    surfaceRequests: Flow<T?>,
    timeout: Duration,
    onElapsed: () -> Unit,
) {
    if (!timeout.isFinite()) return
    surfaceRequests.first { it != null }
    delay(timeout)
    onElapsed()
}

/** How often the session deadline advances its accumulated active time and refreshes the countdown (TES-124). */
private const val SCAN_DEADLINE_TICK_MS: Long = 500L

/** Semantics anchor for the scan-countdown chip shown on every screen while a finite scanTimeout runs. Not user-facing. */
internal const val COUNTDOWN_TEST_TAG: String = "tessera-mrz-countdown"

/**
 * The **session-level** scan-timeout deadline (TES-124/125/126). Returns the time left to display in the
 * countdown chip, or `null` when [scanTimeout] is [`INFINITE`][Duration.INFINITE] (no deadline → no countdown),
 * and fires [onElapsed] once the deadline is reached.
 *
 * `scanTimeout` is the host's bound on the user's whole *session* (kiosk turnover, a timed onboarding step) -
 * not a camera-scanning limit - so this clock is deliberately NOT tied to the camera: it starts the moment the
 * scanner is entered and runs across every screen (camera, manual, photo, review), method-agnostic. It advances
 * **only while the host is in the foreground** ([Lifecycle.State.RESUMED], via [repeatOnLifecycle]), so time
 * spent backgrounded, on the lock screen, or with the camera taken by another app - all of which drop the app
 * below `RESUMED` - is not counted, and the clock resumes from where it paused (TES-126). The accumulated active
 * time (and the one-shot fired latch) are [rememberSaveable]-backed so the deadline survives a configuration
 * change (rotation / font-scale / locale), consistent with the flow-state restoration in [ScannerFlow] (TES-102).
 *
 * The countdown reads the same accumulated time this clock advances, so the number the user sees and the moment
 * the flow actually cancels can never disagree ([`Cancelled(TIMED_OUT)`][DismissReason.TIMED_OUT]).
 */
@Composable
private fun rememberScanDeadline(
    scanTimeout: Duration,
    onElapsed: () -> Unit,
): Duration? {
    if (!scanTimeout.isFinite()) return null
    val totalMs = scanTimeout.inWholeMilliseconds

    // Total foreground ("active") time consumed so far, and a one-shot latch. rememberSaveable so both survive a
    // configuration change — the deadline continues across a rotation rather than restarting (TES-126/102).
    var accumulatedMs by rememberSaveable(totalMs) { mutableStateOf(0L) }
    var fired by rememberSaveable(totalMs) { mutableStateOf(false) }
    val currentOnElapsed by rememberUpdatedState(onElapsed)
    val lifecycleOwner = LocalLifecycleOwner.current

    LaunchedEffect(totalMs) {
        // repeatOnLifecycle runs the block on each RESUMED entry and cancels it when the app leaves RESUMED —
        // so the accumulation loop only advances while foreground. Re-entry (return from background / unlock /
        // camera recovered) resumes from the SAVED accumulatedMs, not from zero, and re-reads the wall clock so
        // the paused gap is never counted.
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            if (fired) return@repeatOnLifecycle
            var lastTick = SystemClock.elapsedRealtime()
            while (accumulatedMs < totalMs) {
                delay(SCAN_DEADLINE_TICK_MS)
                val now = SystemClock.elapsedRealtime()
                // Drift-corrected by the monotonic clock: add the REAL elapsed since the last tick, not the
                // nominal tick, so a scheduler hiccup does not slow the deadline.
                accumulatedMs = (accumulatedMs + (now - lastTick)).coerceAtMost(totalMs)
                lastTick = now
            }
            if (!fired) {
                fired = true
                currentOnElapsed()
            }
        }
    }

    return (totalMs - accumulatedMs).coerceAtLeast(0L).milliseconds
}

/**
 * Formats a countdown [Duration] as `M:SS` (minutes:seconds, seconds zero-padded) - the shape the scan-countdown
 * chip shows. Seconds are rounded **up** so the chip reads `0:01` through the final second and only shows `0:00`
 * at true expiry; a negative input (should not occur - the caller coerces at zero) clamps to `0:00`. Minutes are
 * not capped at two digits (a multi-minute host `scanTimeout` renders e.g. `10:00`). Pure, so it is host-tested.
 */
internal fun formatCountdown(remaining: Duration): String {
    val totalSeconds = ((remaining.inWholeMilliseconds + 999L) / 1000L).coerceAtLeast(0L)
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return "$minutes:${seconds.toString().padStart(2, '0')}"
}

/**
 * The camera-permission gate and, once the permission is held, the live preview with a results collector.
 * Reads whether `CAMERA` is held and re-reads it whenever the host returns to the foreground, so a grant made
 * outside this screen (via the host's request OR via the OS settings) takes effect without the consumer
 * re-launching it. When held, the live preview shows and every scanner result is surfaced through
 * [onCameraResult] (the flow reduces it); otherwise the adaptive [PermissionContent] shows - Grant mode while
 * a request can still succeed, Settings mode once the permission is permanently denied.
 *
 * **Permission boundary (scope).** The SDK only ever *reads* the permission status
 * ([Context.checkSelfPermission] and [Activity.shouldShowRequestPermissionRationale], both read-only) and
 * *navigates* (opening the OS app-settings screen by Intent). It NEVER calls `requestPermissions` /
 * `ActivityResultContracts.RequestPermission` - the actual "ask" stays with the host through
 * [config.onRequestPermission][MrzScannerConfig.onRequestPermission].
 *
 * The mode is [permissionScreenState] applied to three read-only signals recomputed on `ON_RESUME`:
 *  * `granted` - [Context.hasCameraPermission];
 *  * `hasAsked` - [rememberSaveable] so it survives recreation; set true in the Grant action, right before
 *    the host request, because the platform's rationale signal alone cannot tell "never asked" apart from
 *    "permanently denied";
 *  * `showRationale` - [Activity.shouldShowRequestPermissionRationale], read only when an [Activity] is
 *    reachable ([findActivity]); with no Activity permanent denial cannot be detected, so the mode is forced
 *    to [PermissionScreenState.NEEDS_GRANT] rather than showing a dead "Open Settings".
 *
 * @param struggling whether the "still looking / type it instead" hint is overlaid on the preview.
 * @param gathering whether the "hold steady" gathering cue is overlaid on the preview (a read is being
 *   confirmed across frames); takes render precedence over [struggling].
 * @param notAccepted the kind of the last agreed reading the app does not accept (a category outside the
 *   set, or unknown when the SDK could not tell the kind under a limited set), shown as a notice over the
 *   preview (TES-103); `null` when there is none.
 * @param onCameraResult every scanner result off the stream, for the flow's continuous reducer.
 * @param onStruggling fired once the struggle timeout elapses with no decode (flips the flow to struggling).
 * @param onManualEntry the "type it instead" escape into manual entry.
 * @param showManualEntry whether that escape is offered at all - `false` when the consumer's
 *   [`enabledMethods`][MrzScannerConfig.enabledMethods] excludes [`MANUAL_ENTRY`][ScanMethod.MANUAL_ENTRY], so
 *   a camera-only config never routes the user into a screen they cannot reach any other way.
 * @param onPermissionFaceChange reports which permission face is currently showing (`null` when granted or
 *   when this leaves composition), so the flow's cancel can carry an honest [DismissReason] (TES-115).
 */
@Composable
private fun CameraCapture(
    config: MrzScannerConfig,
    struggling: Boolean,
    gathering: Boolean,
    notAccepted: NotAcceptedKind?,
    onCameraResult: (MrzScanResult) -> Unit,
    onStruggling: () -> Unit,
    onManualEntry: () -> Unit,
    showManualEntry: Boolean,
    onPermissionFaceChange: (PermissionScreenState?) -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    // The Activity backing the screen, unwrapped from the Compose LocalContext's ContextWrapper chain. Needed
    // for the read-only shouldShowRequestPermissionRationale; null when none is reachable (then permanent
    // denial cannot be detected and the mode degrades to NEEDS_GRANT).
    val activity = remember(context) { context.findActivity() }

    var granted by remember { mutableStateOf(context.hasCameraPermission()) }
    // Whether the host has been handed a request in this flow. rememberSaveable so it survives recreation
    // (rotation / process death) — otherwise a permanently-denied screen would wrongly revert to Grant mode.
    var hasAsked by rememberSaveable { mutableStateOf(false) }
    // shouldShowRequestPermissionRationale is a read-only status query (NOT a request). False when an Activity
    // is unreachable — without one, permanent denial is undetectable, so the mode stays NEEDS_GRANT.
    var showRationale by remember { mutableStateOf(activity.shouldShowCameraRationale()) }

    // Recompute granted + rationale whenever the host returns to the foreground, so returning from the host's
    // permission request OR from the OS settings screen updates the mode without a re-launch.
    DisposableEffect(lifecycleOwner, activity) {
        val observer =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    granted = context.hasCameraPermission()
                    showRationale = activity.shouldShowCameraRationale()
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val permissionFace = permissionScreenState(granted = granted, hasAsked = hasAsked, showRationale = showRationale)

    // Report the visible permission face to the flow (TES-115) — GRANTED reports null (no permission screen
    // is up), and leaving composition (switching method, camera state change) clears it. DisposableEffect
    // keyed on the face: on a face change the old effect's onDispose runs first, so the net value is always
    // the currently rendered face.
    DisposableEffect(permissionFace) {
        onPermissionFaceChange(permissionFace.takeUnless { it == PermissionScreenState.GRANTED })
        onDispose { onPermissionFaceChange(null) }
    }

    when (permissionFace) {
        PermissionScreenState.GRANTED -> {
            // TES-342: in a window too short for the guide window and the controls around it (split screen
            // dragged small), a notice replaces the live preview. CameraPreview then leaves composition, so its
            // scanner is closed and the camera unbound; when the window grows back, CameraPreview returns with a
            // fresh scanner, the same way it does after the camera-in-use notice.
            ScanAreaSizeGate(onManualEntry = onManualEntry, showManualEntry = showManualEntry) {
                CameraPreview(
                    struggleTimeout = config.struggleTimeout,
                    struggling = struggling,
                    gathering = gathering,
                    notAccepted = notAccepted,
                    acceptedDocumentTypes = config.acceptedDocumentTypes,
                    showTorchButton = config.showTorchButton,
                    torchOnByDefault = config.torchOnByDefault,
                    onCameraResult = onCameraResult,
                    onStruggling = onStruggling,
                    onManualEntry = onManualEntry,
                    showManualEntry = showManualEntry,
                )
            }
        }

        PermissionScreenState.NEEDS_GRANT -> {
            PermissionContent(
                state = PermissionScreenState.NEEDS_GRANT,
                // Grant hands the request to the host (the SDK never requests it). Mark that we've asked
                // first, so a subsequent permanent denial is detected on the next ON_RESUME.
                onGrant = {
                    hasAsked = true
                    config.onRequestPermission?.invoke()
                },
                onOpenSettings = { context.openAppSettings() },
                onManualEntry = onManualEntry,
                hasRequestHandler = config.onRequestPermission != null,
                showManualEntry = showManualEntry,
            )
        }

        PermissionScreenState.PERMANENTLY_DENIED -> {
            PermissionContent(
                state = PermissionScreenState.PERMANENTLY_DENIED,
                onGrant = {
                    hasAsked = true
                    config.onRequestPermission?.invoke()
                },
                // Open Settings is the UI's own navigation (not a permission request) — always available here.
                onOpenSettings = { context.openAppSettings() },
                onManualEntry = onManualEntry,
                hasRequestHandler = config.onRequestPermission != null,
                showManualEntry = showManualEntry,
            )
        }
    }
}

/** Read-only rationale query, guarded for a null [Activity]: no Activity → `false` (permanent denial is then undetectable). */
private fun Activity?.shouldShowCameraRationale(): Boolean = this?.shouldShowRequestPermissionRationale(Manifest.permission.CAMERA) == true

/**
 * Unwraps the [ContextWrapper] chain of a Compose [LocalContext] to the backing [Activity], or `null` if none
 * is reachable. The Compose context is usually a `ContextThemeWrapper` around the host `Activity`; walking the
 * `baseContext` chain finds it without assuming the immediate context is the Activity.
 */
private fun Context.findActivity(): Activity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}

/**
 * Opens this app's OS settings page (`ACTION_APPLICATION_DETAILS_SETTINGS`) so the user can turn Camera on
 * after a permanent denial. This is *navigation*, not a permission request - it stays within the permission
 * boundary (the UI owns it). The `FLAG_ACTIVITY_NEW_TASK` lets it start from a non-Activity context safely.
 */
private fun Context.openAppSettings() {
    val intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    startActivity(intent)
}

/**
 * The live preview. The scanner ([CameraXMrzScanner]) owns the camera session and lifecycle; this
 * composable only draws and observes. One scanner is tied to this composition with its opt-in preview
 * armed, run while the preview is shown, and closed when it leaves. Only the `SurfaceRequest` surface
 * handle is hoisted into Compose state - never an `ImageProxy`, frame, or decoded field held in state (the
 * module's memory-hygiene commitment): a scanner result is handed straight to [onCameraResult] and not
 * retained here.
 *
 * The results collector consumes the scanner's per-frame [`results`][CameraXMrzScanner.results] flow **in
 * full**, forwarding every result to [onCameraResult] - the flow's pure [reduceCameraResult] reducer decides
 * what each one means (route a decode once, surface camera-in-use, surface camera-unavailable). The one-shot
 * decode latch lives in the flow, not here, so the collector stays a plain forwarder. A camera-in-use result
 * REPLACES this whole composable with [CameraInUseContent] (see `ScannerBody`), so this preview - and this
 * collector - stop running the instant that happens; recovery is the flow's `ON_RESUME` observer re-mounting
 * a fresh preview, not anything observed from here.
 *
 * The struggle timeout is a [LaunchedEffect] that - via [awaitCameraActiveThenTimeout] - waits for the camera
 * to go live, then waits [struggleTimeout] and fires [onStruggling]; it is keyed on the scanner so it starts
 * once per preview session, and the camera keeps running underneath - a later decode still routes normally, and
 * the flow drops the hint on any progress. It starts when the camera goes active (the first preview surface),
 * not at composition, so the hint cannot appear while the preview is still loading. The config default is 10s
 * (finite); a non-finite value ([Duration.INFINITE]) means "never struggle", so the effect does not arm.
 *
 * This is a *camera-scoped* timer - the "still looking" hint only means anything over the live preview. The
 * whole-session [`scanTimeout`][MrzScannerConfig.scanTimeout] give-up deadline is deliberately NOT here: it is
 * the host's bound on the user's whole session (across every screen, not only the camera), so it lives at the
 * flow level in [rememberScanDeadline] and this preview knows nothing about it.
 *
 * **Torch (TES-84).** When [showTorchButton] is set and the bound camera has a flash unit, a torch toggle
 * ([TorchButton]) overlays the live preview (mockup 01, top-end). The scanner owns the flash - the seam
 * ([CameraXMrzScanner.setTorchEnabled] / [CameraXMrzScanner.hasTorch]) drives it via CameraX's async
 * `enableTorch` (no rebind, so toggling never interrupts capture). [torchOnByDefault] is seeded before
 * [CameraXMrzScanner.start] so it takes effect the instant the camera binds; the torch clears when the
 * session unbinds (this preview leaving), mirroring the iOS torch behaviour.
 */
@Composable
private fun CameraPreview(
    struggleTimeout: Duration,
    struggling: Boolean,
    gathering: Boolean,
    notAccepted: NotAcceptedKind?,
    acceptedDocumentTypes: Set<DocumentCategory>,
    showTorchButton: Boolean,
    torchOnByDefault: Boolean,
    onCameraResult: (MrzScanResult) -> Unit,
    onStruggling: () -> Unit,
    onManualEntry: () -> Unit,
    showManualEntry: Boolean,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    // Keep the screen awake and at full brightness while the live preview is up — a user lining up a document
    // should not have the screen dim or sleep mid-scan. Both are scoped to this composable, so they clear the
    // moment the preview leaves (review / manual / camera closed / screen destroyed), restoring the system
    // defaults; nothing leaks the elevated brightness or the wake-lock past camera mode.
    val view = LocalView.current
    val activity = remember(context) { context.findActivity() }
    DisposableEffect(view, activity) {
        view.keepScreenOn = true
        val window = activity?.window
        val previousBrightness = window?.attributes?.screenBrightness
        window?.let { w -> w.attributes = w.attributes.apply { screenBrightness = 1f } }
        onDispose {
            view.keepScreenOn = false
            window?.let { w ->
                w.attributes =
                    w.attributes.apply {
                        screenBrightness = previousBrightness ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                    }
            }
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        // WYSIWYG viewport (TES-86): built from the preview area's measured size + the display rotation so
        // CameraX crops the analysis frame to the SAME sensor region the viewfinder shows — this is what makes
        // the MRZ band line up with the on-screen framing guide. Rebuilt when the preview area's aspect ratio
        // or the display rotation changes; the scanner below is then restarted with it (TES-119).
        // The configuration is a key so an app that handles rotation itself (no activity restart) re-reads it.
        val configuration = LocalConfiguration.current
        val displayRotation =
            remember(context, configuration) {
                // Context.getDisplay() (API 30+, Android 11) is the non-deprecated read of the display rotation.
                // WindowManager.defaultDisplay was deprecated in API 30; it is used only BELOW 30, where
                // getDisplay() does not exist (minSdk 23) — so no deprecated API is ever called on a modern device.
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    context.display.rotation
                } else {
                    @Suppress("DEPRECATION")
                    (context.getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.rotation
                }
            }
        val viewport = rememberPreviewViewport(constraints, displayRotation)

        // Torch on/off, hoisted so the button reflects it and it survives recreation (rotation / process death).
        // Seeded from the consumer's torchOnByDefault; a fresh scanner (e.g. this preview re-mounting after a
        // rescan, or a restart after a resize) re-applies the current desired state on bind via onStart below,
        // so the button and the flash never drift apart.
        var torchOn by rememberSaveable { mutableStateOf(torchOnByDefault) }

        // A CameraX ViewPort is fixed when the use cases bind, so a new one only takes effect on a new bind.
        // When the window is resized without an activity restart (split screen, freeform, a fold handled by
        // the app), the viewport above changes and the scanner is replaced by a fresh one bound with it
        // (TES-119): the preview blinks briefly through the loading state, and the analysed region lines up
        // with the guide again. A window that never changes aspect keeps the one scanner, as before.
        val scanner =
            rememberViewportScanner(
                viewport = viewport,
                context = context,
                lifecycleOwner = lifecycleOwner,
                create = { armedViewport ->
                    CameraXMrzScanner(
                        appContext = context.applicationContext,
                        lifecycleOwner = lifecycleOwner,
                        // Restrict OCR to the MRZ band the guide marks (TES-86). The viewport above makes the
                        // analysis frame match the viewfinder, so the band lines up with the on-screen guide.
                        recognizer = MlKitMrzTextRecognizer().apply { restrictToMrzBand() },
                        // Lenient candidate extraction for the live camera: ML Kit routinely injects spaces into
                        // and splits MRZ lines, and a space is never meaningful in an MRZ. LENIENT strips all
                        // whitespace before shape-matching, so a line ML Kit read as "…459 AZBPU…" still matches
                        // its fixed width and is detected — device-observed to be the dominant cause of dropped
                        // frames (a steady card was detected on only ~half of frames under STRICT).
                        mode = ParsingMode.LENIENT,
                    ).apply { enablePreview(armedViewport) }
                },
                onStart = { started ->
                    // Seed the desired torch state before start() so CameraX honours it the moment the camera
                    // binds (the scanner holds it and applies it on bind — no rebind, so capture is never
                    // interrupted). A no-op on a device with no flash unit.
                    started.setTorchEnabled(torchOn)
                    started.start()
                },
                onClose = { it.close() },
            )

        LaunchedEffect(scanner) {
            scanner.results.collect { result -> onCameraResult(result) }
        }

        // Struggle timeout: after struggleTimeout of ACTIVE scanning with no decode, surface the neutral hint.
        // The camera keeps running, so a decode arriving later still routes; the flow clears the hint on
        // progress. The clock starts when the camera goes live (the first preview surface), not at mount — so
        // camera-boot time is not counted and the hint cannot appear while still on the loading state.
        // (The whole-session scanTimeout deadline is NOT here — it lives at the flow level in rememberScanDeadline.)
        LaunchedEffect(scanner) {
            awaitCameraActiveThenTimeout(scanner.surfaceRequest, struggleTimeout, onStruggling)
        }

        val surfaceRequest by scanner.surfaceRequest.collectAsStateWithLifecycle()

        Box(modifier = Modifier.fillMaxSize()) {
            // While the scanner has not yet produced a preview surface, the camera + on-device OCR are still
            // warming up (mockup 01b). Show the initializing loading state rather than a blank dark box — a null
            // surface reads as frozen otherwise. It auto-swaps to the live viewfinder the moment the surface
            // arrives. This is the real, device-driven trigger for "initializing"; there is no separate flow
            // state for it (ScannerFlow never produces one — the surface's nullness IS the signal), so it lives
            // here where it can be observed.
            val request = surfaceRequest
            if (request != null) {
                CameraXViewfinder(
                    surfaceRequest = request,
                    modifier = Modifier.fillMaxSize().testTag(VIEWFINDER_TEST_TAG),
                )

                // The MRZ framing guide (TES-87/TES-86): a dimmed scrim over the whole preview with the guide
                // window punched out and a dashed frame around it — line the MRZ up inside it. Centre puts the
                // MRZ in the lens's sharpest region and the camera's continuous-autofocus / exposure sweet spot
                // (faster, more reliable reads — device-tuned), and the OCR band is cropped to this same centred
                // region (WYSIWYG). It also hosts the single guidance region just below the window — framing
                // hint / "hold steady" / "still looking" swap in place there, at the focal point. Advisory only.
                MrzGuideOverlay(
                    gathering = gathering,
                    struggling = struggling,
                    notAccepted = notAccepted,
                    acceptedDocumentTypes = acceptedDocumentTypes,
                    onManualEntry = onManualEntry,
                    showManualEntry = showManualEntry,
                )

                // Torch toggle (mockup 01, top-end) — over a live preview only, and only when the consumer left
                // it enabled AND the device actually has a flash unit. hasTorch() is reliable at this point:
                // CameraX delivers the preview surface only *after* the camera has bound, so a non-null request
                // means the bound camera (and its flash-unit info) exists. TopEnd is layout-direction-aware, so
                // the control mirrors to the correct side under RTL.
                val hasTorch = remember(request) { scanner.hasTorch() }
                if (showTorchButton && hasTorch) {
                    TorchButton(
                        torchOn = torchOn,
                        onToggle = {
                            torchOn = !torchOn
                            scanner.setTorchEnabled(torchOn)
                        },
                        modifier = Modifier.align(Alignment.TopEnd).padding(TorchEdgePadding),
                    )
                }

                // Pinned to the bottom of the live preview and ALWAYS visible: the "What's the MRZ?" explainer.
                // Deliberately kept out of the mid-screen guidance region (framing hint / "hold steady" /
                // "still looking", which swap in place there), so the explainer is never replaced and stays
                // reachable in every scanning state. Over the guide overlay's dark scrim, so the text is light.
                // ("Powered by Tessera" is the shared scaffold footer now, present on every screen.)
                MrzExplainerLink(
                    modifier =
                        Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 12.dp),
                )
            } else {
                InitializingContent()
            }
            // The advisory guidance (framing hint / "hold steady" / "still looking") is rendered inside
            // MrzGuideOverlay, in one region just below the guide window — at the focal point, not the screen
            // edge — so it never collides with the torch and does not compete with the framing hint.
        }
    }
}

/**
 * The WYSIWYG [ViewPort] for a preview area measured as [constraints], or `null` while the area is unbounded
 * or empty.
 *
 * It is keyed on the reduced aspect ratio ([Rational] reduces itself) and [displayRotation], not on the raw
 * size: the crop CameraX derives from a viewport depends only on those two, so a resize that keeps the aspect
 * ratio returns the same instance and does not restart the camera.
 *
 * The viewport is the area's width by at least [MinAnalysisCropHeight] (TES-342). The live recognizer reads the
 * centred [OCR_BAND_HEIGHT_FRACTION] of the analysis crop, and the guide box is a fixed [GuideBandHeight]. In an
 * area shorter than [MinAnalysisCropHeight] (a phone in landscape, split screen) a crop of the area itself made
 * the band shorter than the box, and it cut through the MRZ lines the box showed. A taller viewport keeps the
 * band at least the box's height. What the person sees does not change: the viewfinder fills the area and
 * centres the crop (CameraXViewfinder's defaults, ContentScale.Crop and Alignment.Center), so it shows the
 * crop's middle at the same scale, and the box is the band.
 *
 * `internal` so the host test can check, without a camera, that a resize yields a new viewport (TES-119) and
 * that the band covers the box (TES-342).
 */
@Composable
internal fun rememberPreviewViewport(
    constraints: Constraints,
    displayRotation: Int,
): ViewPort? {
    val minCropHeight = with(LocalDensity.current) { MinAnalysisCropHeight.toPx() }
    val aspectRatio =
        if (constraints.hasBoundedWidth && constraints.hasBoundedHeight &&
            constraints.maxWidth > 0 && constraints.maxHeight > 0
        ) {
            Rational(constraints.maxWidth, maxOf(constraints.maxHeight, ceil(minCropHeight).toInt()))
        } else {
            null
        }
    return remember(aspectRatio, displayRotation) {
        aspectRatio?.let { ViewPort.Builder(it, displayRotation).build() }
    }
}

/**
 * Holds one scanner for the current [viewport], started while it is in composition and closed when it leaves.
 *
 * A CameraX viewport is applied only when the use cases bind, so when [viewport] changes (a window resize
 * that keeps the activity) the old scanner is closed and a new one is made with [create] and started with
 * [onStart] (TES-119). The same holds when [context] or [lifecycleOwner] change. Each scanner has its own
 * session and preview-surface stream, so the closing scanner's teardown can never clear the new one's
 * surface.
 *
 * Generic over the scanner type, and `internal`, so the host test drives it with a fake: the real
 * [CameraXMrzScanner] needs a camera.
 */
@Composable
internal fun <S> rememberViewportScanner(
    viewport: ViewPort?,
    context: Context,
    lifecycleOwner: LifecycleOwner,
    create: (ViewPort?) -> S,
    onStart: (S) -> Unit,
    onClose: (S) -> Unit,
): S {
    val scanner = remember(context, lifecycleOwner, viewport) { create(viewport) }
    DisposableEffect(scanner) {
        onStart(scanner)
        onDispose { onClose(scanner) }
    }
    return scanner
}

/**
 * The struggling hint overlaid on the live preview (mockup 02): a neutral advisory tip ("try more light, or move
 * the document a little farther away") and a "Type it instead" affordance into manual entry. Advisory only - it never
 * states an error or a verdict, and the camera keeps scanning underneath (a decode arriving after the hint
 * still routes normally). [onManualEntry] switches to manual raw entry.
 *
 * `internal` (not `private`): the live-preview host it overlays needs a real camera and cannot run under
 * Robolectric, so the hint's copy and its "Type it instead" affordance are host-tested through this entry
 * point directly (the same composable the flow overlays), per the testing-layers rule.
 *
 * @param showManualEntry whether the "Type it instead" affordance is offered - `false` when the consumer's
 *   `enabledMethods` excludes `MANUAL_ENTRY`, so a camera-only config never dangles an escape into a screen
 *   the user cannot reach any other way. Defaults to `true` (every existing caller keeps its prior behaviour).
 */
@Composable
internal fun StrugglingHint(
    onManualEntry: () -> Unit,
    modifier: Modifier = Modifier,
    showManualEntry: Boolean = true,
) {
    Column(
        modifier = modifier.padding(24.dp).testTag(STRUGGLING_TEST_TAG),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = stringResource(R.string.tessera_scanner_struggling_hint),
            // White for legibility over the guide overlay's dark scrim (the scrim is a fixed ~70% black
            // regardless of theme, so the message is always light).
            color = Color.White,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            // The hint overlays the preview via the struggle-timeout auto-transition (mockup 02), so it is a
            // polite live region — announced when it appears without the user having to move focus to it.
            modifier = Modifier.liveRegionOf(LiveRegionMode.Polite),
        )
        if (showManualEntry) {
            TextButton(onClick = onManualEntry) {
                Text(text = stringResource(R.string.tessera_scanner_struggling_manual))
            }
        }
    }
}

/**
 * The "hold steady" gathering cue overlaid on the live preview while the frame-agreement gate
 * ([`MrzDecodeConsensus`][io.lightine.tessera.mrz.camera.MrzDecodeConsensus]) confirms a read across several
 * frames. It gives the consensus wait visible feedback - a small activity indicator plus "Hold steady…" - so a
 * multi-frame confirmation reads as active progress rather than lag, and nudges the user to keep the document
 * still so the frames agree. Advisory only - it states no error and no verdict (Principle 1); the camera keeps
 * scanning underneath and a confirmed read routes on normally.
 *
 * `internal` (not `private`): host-tested through this entry point directly, like [StrugglingHint] - the live
 * preview it overlays needs a real camera and cannot run under Robolectric.
 */
@Composable
internal fun GatheringHint(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.padding(24.dp).testTag(GATHERING_TEST_TAG),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = Color.White)
        Text(
            text = stringResource(R.string.tessera_scanner_gathering_hint),
            // White for legibility over the guide overlay's dark scrim (fixed ~70% black regardless of theme).
            color = Color.White,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            // Appears on an auto-transition (a read starting to confirm), not a focus move, so it is a polite
            // live region — announced when it appears without the user having to move focus to it.
            modifier = Modifier.liveRegionOf(LiveRegionMode.Polite),
        )
    }
}

/**
 * The torch (flashlight) toggle overlaid on the live preview (mockup 01, top-end) - [TES-84]. A compact
 * circular control the user taps to turn the device flash on or off while scanning in low light. It carries
 * no trust meaning; it only helps the camera see (Principle 1 is untouched). Styled for legibility over the
 * live camera: a translucent-black pill when off, the theme accent when on - and now (TES-84) the icon itself
 * changes shape between the two states ([FlashlightOnIcon] / [FlashlightOffIcon]), not only the tint, so the
 * on/off distinction never depends on colour alone even before semantics are read. Hand-rolled vectors rather
 * than a Material icon - this module does not depend on `material-icons` (the same reason the top-bar ✕ is a
 * glyph, see [ScannerScaffold]).
 *
 * **A11y (TES-47/TES-58/TES-84).** A [`Switch`][Role.Switch]-role [`toggleable`][toggleable] with an explicit
 * [`stateDescription`][androidx.compose.ui.semantics.stateDescription] ("On"/"Off"), so a screen reader
 * announces the state in those exact words on top of the Switch role's own announced toggled state - never
 * carried by colour or icon shape alone. The control's name comes from the overridable `tessera_scanner_torch`
 * label; the icon is decorative ([clearAndSetSemantics]) so it is not separately announced.
 * [minimumInteractiveComponentSize] guarantees the ≥48dp touch target while the visible pill stays compact.
 *
 * `internal` (not `private`): the real torch wiring lives in [CameraPreview], which drives real CameraX and
 * cannot run under Robolectric, so the button's rendering, label, toggle semantics, and click are host-tested
 * through this entry point directly - the same testing-layers pattern as [StrugglingHint].
 *
 * @param torchOn whether the torch is currently on (drives the icon shape/tint and the toggle state).
 * @param onToggle fired when the user taps the control (the caller flips [torchOn] and drives the flash).
 */
@Composable
internal fun TorchButton(
    torchOn: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val label = stringResource(R.string.tessera_scanner_torch)
    val stateDesc =
        if (torchOn) {
            stringResource(R.string.tessera_scanner_torch_state_on)
        } else {
            stringResource(R.string.tessera_scanner_torch_state_off)
        }
    Box(
        modifier =
            modifier
                .testTag(TORCH_TEST_TAG)
                .minimumInteractiveComponentSize()
                .clip(CircleShape)
                .background(
                    if (torchOn) MaterialTheme.colorScheme.primary else Color.Black.copy(alpha = 0.45f),
                ).toggleable(
                    value = torchOn,
                    role = Role.Switch,
                    onValueChange = { onToggle() },
                ).semantics {
                    contentDescription = label
                    stateDescription = stateDesc
                }.padding(10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = if (torchOn) FlashlightOnIcon else FlashlightOffIcon,
            // Decorative — the label + stateDescription carry the meaning for a screen reader.
            contentDescription = null,
            tint = if (torchOn) MaterialTheme.colorScheme.onPrimary else Color.White,
            modifier = Modifier.size(20.dp),
        )
    }
}

/**
 * The MRZ framing guide overlaid on the live preview (mockup 01, TES-87) - the Android mirror of the iOS
 * `MrzGuideOverlay` (tessera-swift `6c2aecf`). A dashed rounded frame sits low in the view, where the
 * machine-readable zone lands on a document held upright, with a hint below it. Purely advisory: it never
 * gates capture, and the reader still isolates the MRZ from wherever it appears in frame - it only nudges
 * the user to frame the band for a cleaner, faster read (Principle 1 is untouched - this makes no trust
 * judgement).
 *
 * **A11y (TES-47/TES-58).** The dashed frame is decorative ([clearAndSetSemantics] - a screen reader is not
 * told about a drawn rectangle); the hint carries the meaning as a spoken label (tagged [GUIDE_HINT_TEST_TAG],
 * matching the iOS identifier). Copy is the overridable `tessera_scanner_camera_guide` string.
 *
 * `internal` (not `private`): the live-preview host it overlays needs a real camera and cannot run under
 * Robolectric, so the guide's frame and hint are host-tested through this entry point directly - the same
 * testing-layers pattern as [StrugglingHint] / [TorchButton].
 */
@Composable
internal fun MrzGuideOverlay(
    modifier: Modifier = Modifier,
    gathering: Boolean = false,
    struggling: Boolean = false,
    onManualEntry: () -> Unit = {},
    showManualEntry: Boolean = true,
    notAccepted: NotAcceptedKind? = null,
    acceptedDocumentTypes: Set<DocumentCategory> = DocumentCategory.entries.toSet(),
) {
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        // One shared geometry for the cut-out window: horizontally inset, a fixed band height, vertically
        // centred. The scrim, the dashed frame, and the message below all derive from it, so the dimmed
        // surround, the frame, and the guidance can never drift apart.
        val marginH = 24.dp
        val bandHeight = GuideBandHeight
        val corner = 10.dp
        val bandWidth = maxWidth - marginH * 2
        val bandTop = (maxHeight - bandHeight) / 2

        // Scrim + dashed frame, decorative (the message below carries the meaning). A ~70%-black overlay covers
        // the whole preview with the guide window punched out (even-odd fill), so the MRZ target stands out and
        // the message reads against a consistent dark backdrop rather than the live image. The dashed stroke on
        // the same rounded rect matches the iOS RoundedRectangle.strokeBorder(dash: [8, 6]).
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .clearAndSetSemantics {}
                    .drawBehind {
                        val left = marginH.toPx()
                        val top = bandTop.toPx()
                        val width = bandWidth.toPx()
                        val height = bandHeight.toPx()
                        val radius = CornerRadius(corner.toPx(), corner.toPx())
                        val scrim =
                            Path().apply {
                                addRect(Rect(0f, 0f, size.width, size.height))
                                addRoundRect(RoundRect(Rect(left, top, left + width, top + height), radius))
                                fillType = PathFillType.EvenOdd
                            }
                        drawPath(scrim, color = Color.Black.copy(alpha = 0.7f))
                        drawRoundRect(
                            color = Color.White.copy(alpha = 0.9f),
                            topLeft = Offset(left, top),
                            size = Size(width, height),
                            cornerRadius = radius,
                            style =
                                Stroke(
                                    width = 2.dp.toPx(),
                                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 6.dp.toPx()), 0f),
                                ),
                        )
                    },
        )
        // ONE guidance region, just below the cut-out window — the single place the user looks while framing, so
        // feedback stays at the focal point instead of scattered to the screen edges (where it collides with the
        // torch and competes with the framing hint). It swaps with the scan state: gathering → "hold steady",
        // struggling → the "still looking / type it instead" nudge, otherwise the framing hint. All over the
        // scrim so they read clearly; width-capped + centred (contentMaxWidth, TES-78).
        //
        // TES-95: at a large system font size, StrugglingHint's multi-line advisory + button can grow taller
        // than the fixed gap this region used to assume, reaching down into the ALWAYS-pinned "What's the
        // MRZ?" link at the very bottom (MrzExplainerLink, in the caller) and overlapping its clickable area.
        // Rather than another fixed offset (which just moves the same problem), the region's own height is
        // capped to the space actually measured between the guide window and a reserved band for that pinned
        // link, and scrolls internally if its content still does not fit — it can grow, but it can never
        // silently overlap the link below it.
        val guidanceMaxHeight = (maxHeight - bandTop - bandHeight - GuidanceBottomReserved).coerceAtLeast(0.dp)
        Box(
            modifier =
                Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = bandTop + bandHeight)
                    .heightIn(max = guidanceMaxHeight)
                    .verticalScroll(rememberScrollState())
                    .contentMaxWidth(),
            contentAlignment = Alignment.TopCenter,
        ) {
            when {
                gathering -> {
                    GatheringHint()
                }

                // TES-103: what kind was read and what kinds the app accepts. Below gathering (a new reading
                // takes over), above struggling (the person is pointing a document at the camera, so the
                // notice is the more useful message).
                notAccepted != null -> {
                    NotAcceptedHint(read = notAccepted, acceptedDocumentTypes = acceptedDocumentTypes)
                }

                struggling -> {
                    StrugglingHint(onManualEntry = onManualEntry, showManualEntry = showManualEntry)
                }

                else -> {
                    Text(
                        text = stringResource(R.string.tessera_scanner_camera_guide),
                        color = Color.White,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center,
                        modifier =
                            Modifier
                                .padding(top = 16.dp, start = marginH, end = marginH)
                                .testTag(GUIDE_HINT_TEST_TAG),
                    )
                }
            }
        }
    }
}

/**
 * The camera-initializing loading state (mockup 01b), shown by [CameraPreview] while the scanner has not yet
 * produced a preview surface - the camera and on-device text reader are still warming up. A centred loading
 * indicator over a title and an on-device honesty sub-line, so the moment before the first frame is a clear
 * "starting up" state rather than a blank dark box that reads as frozen. It auto-swaps to the live viewfinder
 * the instant the surface arrives (there is no button and no timeout - the surface's arrival is the trigger).
 *
 * **A11y (TES-47).** The state appears via an auto-transition (the screen mounts straight into it before the
 * surface exists), so the "Starting camera…" title is a **polite** live region - a screen reader announces it
 * on arrival without the user moving focus. The spinner is decorative (the title carries the meaning), so it
 * is removed from the semantics tree; its own animation already honours the platform animation scale
 * (reduce-motion), needing no extra gating - mirroring [SavedImageAnalyzingContent].
 *
 * `internal` (not `private`): the real null-surface trigger lives inside [CameraPreview], which drives real
 * CameraX and cannot run under Robolectric, so this content is host-tested through this entry point directly,
 * per the testing-layers rule (same pattern as [StrugglingHint]).
 */
@Composable
internal fun InitializingContent() {
    Column(
        modifier =
            Modifier
                .fillMaxHeight()
                .contentMaxWidth()
                .padding(24.dp)
                .testTag(INITIALIZING_TEST_TAG),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Decorative spinner — the title states what is happening; cleared so it is not an unlabeled node.
        CircularProgressIndicator(modifier = Modifier.clearAndSetSemantics {})
        Text(
            text = stringResource(R.string.tessera_scanner_initializing_title),
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
            modifier = Modifier.liveRegionOf(LiveRegionMode.Polite),
        )
        Text(
            text = stringResource(R.string.tessera_scanner_initializing_body),
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun Context.hasCameraPermission(): Boolean = checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
