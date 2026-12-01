// Sample for the page TES-A-178, Read an MRZ with the camera in one call on Android: https://lightine.youtrack.cloud/articles/TES-A-178. Region text matches the page; code outside regions only makes it compile.
package samples.tesa178

// region TES-A-178 block 2
import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import io.lightine.tessera.mrz.camera.CameraError
import io.lightine.tessera.mrz.camera.CameraXMrzRead
import io.lightine.tessera.mrz.camera.CameraXMrzReadHandle
import io.lightine.tessera.mrz.camera.MrzCameraReadEnding
import io.lightine.tessera.mrz.camera.MrzCameraReadObserver
import io.lightine.tessera.mrz.camera.MrzCameraReadUpdate
// endregion

private const val TAG = "Tessera"

// region TES-A-178 block 3
val readObserver =
    object : MrzCameraReadObserver {
        // Both calls come on the main thread, in order, and nothing comes before start returns.
        override fun onUpdate(update: MrzCameraReadUpdate) {
            Log.i(TAG, "Frames: ${update.framesAnalysed}, agreeing: ${update.agreement} of ${update.threshold}")
        }

        override fun onEnding(ending: MrzCameraReadEnding) {
            // Exactly once, and last. With no else, the compiler tells you when a later release adds an ending.
            when (ending) {
                is MrzCameraReadEnding.Complete -> {
                    // Show the name and document number on your own screen; never write them to the log.
                    Log.i(TAG, "Read: ${ending.document.format}, no validation failure")
                }

                is MrzCameraReadEnding.Partial -> {
                    Log.i(TAG, "Read: ${ending.document.format}, with a validation failure")
                }

                is MrzCameraReadEnding.CameraFailed -> {
                    val error = ending.error
                    if (error is CameraError.PermissionDenied) {
                        Log.i(TAG, "The camera permission is missing")
                    } else {
                        Log.i(TAG, "The camera failed: ${error.code}")
                    }
                }

                is MrzCameraReadEnding.Cancelled -> Log.i(TAG, "Cancelled")

                is MrzCameraReadEnding.TimedOut -> Log.i(TAG, "Timed out")
            }
        }
    }
// endregion

// region TES-A-178 block 4
class ReadActivity : ComponentActivity() {
    private var read: CameraXMrzReadHandle? = null

    private val requestCamera =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) startRead() else Log.i(TAG, "Camera permission denied")
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            startRead()
        } else {
            requestCamera.launch(Manifest.permission.CAMERA)
        }
    }

    // Call it on the main thread, with the permission granted: the read never asks for it.
    private fun startRead() {
        val current = read
        if (current != null && !current.isEnded) return
        // The read makes its own scanner, closes it at the ending, and ends as Cancelled when this activity is destroyed.
        val handle = CameraXMrzRead.start(this, this, readObserver)
        // The read begins on the next turn of the main loop, so this line is early enough.
        // A viewfinder then draws handle.scanner?.surfaceRequest; see the page on the live preview.
        handle.scanner?.enablePreview()
        read = handle
    }
}
// endregion
