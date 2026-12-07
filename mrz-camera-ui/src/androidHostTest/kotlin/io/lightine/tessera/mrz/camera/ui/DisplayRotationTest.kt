package io.lightine.tessera.mrz.camera.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.Display
import android.view.Surface
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDisplay
import kotlin.test.assertEquals

/**
 * [displayRotationOf] has two ways to read the display rotation, split at Android 11 (API level 30): the
 * display of the context from API 30 on, the window manager's default display below it. Each test pins its
 * level with `@Config(sdk = ...)` and uses a context that counts which of the two reads was made, so the test
 * says which side ran.
 */
@RunWith(RobolectricTestRunner::class)
class DisplayRotationTest {
    /** Counts the reads a caller makes and passes them on to a real [Activity]. */
    private class CountingContext(
        base: Context,
    ) : ContextWrapper(base) {
        var windowServiceReads = 0
        var displayReads = 0

        override fun getSystemService(name: String): Any? {
            if (name == Context.WINDOW_SERVICE) windowServiceReads++
            return super.getSystemService(name)
        }

        // Context.getDisplay() exists from API 30; below it nothing calls this.
        override fun getDisplay(): Display {
            displayReads++
            return super.getDisplay()
        }
    }

    private fun contextOnRotatedDisplay(): CountingContext {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val display = ShadowDisplay.getDefaultDisplay()
        shadowOf(display).setRotation(Surface.ROTATION_270)
        // A context tied to a display, as an Activity's is on a device: from API 30 a context with none cannot
        // be asked for its display.
        return CountingContext(activity.createDisplayContext(display))
    }

    @Test
    @Config(sdk = [23])
    fun below_API_30_the_rotation_comes_from_the_window_manager_and_the_context_display_is_not_asked() {
        val context = contextOnRotatedDisplay()

        assertEquals(Surface.ROTATION_270, displayRotationOf(context))
        assertEquals(1, context.windowServiceReads)
        assertEquals(0, context.displayReads)
    }

    @Test
    @Config(sdk = [34, 37])
    fun from_API_30_the_rotation_comes_from_the_context_display_and_the_window_manager_is_not_asked() {
        val context = contextOnRotatedDisplay()

        assertEquals(Surface.ROTATION_270, displayRotationOf(context))
        assertEquals(1, context.displayReads)
        assertEquals(0, context.windowServiceReads)
    }
}
