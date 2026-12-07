package io.lightine.tessera.mrz.camera.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.junit4.v2.createComposeRule
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/**
 * [TesseraScannerTheme] takes the system's Material You colours only when the app asks for them
 * (`useDynamicColor`) and the device has them: Android 12 (API level 31) and later. Below it the same request
 * falls back to the module's own fixed scheme. Each test pins its level with `@Config(sdk = ...)`, so it says
 * which side of that check ran; the light scheme is forced so the two schemes can be told apart by `primary`.
 */
@RunWith(RobolectricTestRunner::class)
class TesseraScannerThemeDynamicColorTest {
    @get:Rule
    val composeRule = createComposeRule()

    private fun primaryWithDynamicColorRequested(): Pair<Color, Color> {
        var themed = Color.Unspecified
        var dynamic = Color.Unspecified
        composeRule.setContent {
            val theme =
                MrzScannerConfig {
                    theme {
                        useDynamicColor = true
                        darkMode = DarkMode.OFF
                    }
                }.theme
            TesseraScannerTheme(theme) {
                themed = MaterialTheme.colorScheme.primary
            }
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                dynamic = dynamicLightColorScheme(LocalContext.current).primary
            }
        }
        composeRule.waitForIdle()
        return themed to dynamic
    }

    @Test
    @Config(sdk = [23])
    fun below_API_31_a_dynamic_color_request_falls_back_to_the_fixed_light_scheme() {
        val (themed, _) = primaryWithDynamicColorRequested()

        assertEquals(lightColorScheme().primary, themed)
    }

    @Test
    @Config(sdk = [34, 37])
    fun from_API_31_a_dynamic_color_request_takes_the_system_colors() {
        val (themed, dynamic) = primaryWithDynamicColorRequested()

        assertEquals(dynamic, themed)
        assertNotEquals(lightColorScheme().primary, themed, "the system's primary is not the fixed scheme's")
    }
}
