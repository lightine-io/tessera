package io.lightine.tessera.logging

import android.util.Log
import io.lightine.tessera.telemetry.TelemetryEvent
import org.junit.Before
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowLog
import kotlin.test.Test
import kotlin.test.assertEquals

// The Android path of LoggingTelemetrySink: one event becomes one Logcat line at debug level, under the
// tag, with the event's name and text (TES-430). ShadowLog records each android.util.Log call.
@RunWith(RobolectricTestRunner::class)
class LoggingTelemetrySinkAndroidTest {
    private class FakeEvent : TelemetryEvent {
        override val name: String = "fake.event"

        override fun toString(): String = "FakeEvent(count=3)"
    }

    @Before
    fun clearLog() {
        ShadowLog.clear()
    }

    @Test
    fun writesOneDebugLineUnderTheTag() {
        LoggingTelemetrySink("MyTag").record(FakeEvent())

        val lines = ShadowLog.getLogsForTag("MyTag")
        assertEquals(1, lines.size)
        assertEquals(Log.DEBUG, lines.single().type)
        assertEquals("fake.event FakeEvent(count=3)", lines.single().msg)
    }

    @Test
    fun defaultTagIsTessera() {
        LoggingTelemetrySink().record(FakeEvent())

        assertEquals(listOf("fake.event FakeEvent(count=3)"), ShadowLog.getLogsForTag("Tessera").map { it.msg })
    }

    @Test
    fun writesOneLinePerEvent() {
        val sink = LoggingTelemetrySink()
        sink.record(FakeEvent())
        sink.record(FakeEvent())

        assertEquals(2, ShadowLog.getLogsForTag("Tessera").size)
    }
}
