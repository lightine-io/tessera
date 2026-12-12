// Sample for the page TES-A-142, Read your first MRZ on Android with the headless camera: https://lightine.youtrack.cloud/articles/TES-A-142. The region is the whole file the page shows.
// region TES-A-142 block 2
package com.example.cameraheadless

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

private const val TAG = "Tessera"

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

class MainActivity : ComponentActivity() {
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
        read = CameraXMrzRead.start(this, this, readObserver)
    }
}
// endregion
