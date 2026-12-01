package io.lightine.tessera.mrz.camera

import io.lightine.tessera.types.ExperimentalTesseraCameraApi
import io.lightine.tessera.types.vocabulary.DocumentCategory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

@OptIn(ExperimentalTesseraCameraApi::class)
class MrzCameraReadSettingsTest {
    @Test
    fun the_defaults_are_two_frames_no_timeout_and_every_category() {
        val settings = MrzCameraReadSettings()
        assertEquals(2, settings.agreeingFrames)
        assertEquals(MrzCameraReadSettings.NO_LIMIT, settings.timeoutMillis)
        assertEquals(DocumentCategory.entries.toSet(), settings.acceptedDocumentTypes)
    }

    @Test
    fun fewer_than_one_agreeing_frame_is_refused() {
        assertFailsWith<IllegalArgumentException> { MrzCameraReadSettings(agreeingFrames = 0) }
        assertFailsWith<IllegalArgumentException> { MrzCameraReadSettings(agreeingFrames = -3) }
        assertEquals(1, MrzCameraReadSettings(agreeingFrames = 1).agreeingFrames)
    }

    @Test
    fun a_timeout_that_is_not_positive_is_refused() {
        assertFailsWith<IllegalArgumentException> { MrzCameraReadSettings(timeoutMillis = 0) }
        assertFailsWith<IllegalArgumentException> { MrzCameraReadSettings(timeoutMillis = -1) }
        assertEquals(1, MrzCameraReadSettings(timeoutMillis = 1).timeoutMillis)
    }

    @Test
    fun an_empty_set_of_accepted_types_is_refused() {
        assertFailsWith<IllegalArgumentException> { MrzCameraReadSettings(acceptedDocumentTypes = emptySet()) }
    }

    @Test
    fun the_builder_refuses_the_same_values_when_it_builds() {
        assertFailsWith<IllegalArgumentException> { MrzCameraReadSettings.Builder().agreeingFrames(0).build() }
        assertFailsWith<IllegalArgumentException> { MrzCameraReadSettings.Builder().timeoutMillis(0).build() }
        assertFailsWith<IllegalArgumentException> { MrzCameraReadSettings.Builder().acceptedDocumentTypes(emptySet()).build() }
    }

    @Test
    fun the_builder_sets_each_value_and_keeps_the_others() {
        val settings =
            MrzCameraReadSettings
                .Builder()
                .agreeingFrames(4)
                .timeoutMillis(9_000)
                .acceptedDocumentTypes(setOf(DocumentCategory.PASSPORT))
                .build()
        assertEquals(4, settings.agreeingFrames)
        assertEquals(9_000, settings.timeoutMillis)
        assertEquals(setOf(DocumentCategory.PASSPORT), settings.acceptedDocumentTypes)

        val changed = settings.toBuilder().agreeingFrames(3).build()
        assertEquals(3, changed.agreeingFrames)
        assertEquals(9_000, changed.timeoutMillis)
        assertEquals(setOf(DocumentCategory.PASSPORT), changed.acceptedDocumentTypes)
        assertEquals(
            MrzCameraReadSettings.NO_LIMIT,
            changed
                .toBuilder()
                .noTimeout()
                .build()
                .timeoutMillis,
        )
    }

    @Test
    fun the_accepted_set_is_copied_so_later_changes_to_the_callers_set_do_not_reach_the_settings() {
        val mine = mutableSetOf(DocumentCategory.PASSPORT)
        val settings = MrzCameraReadSettings(acceptedDocumentTypes = mine)
        val built = MrzCameraReadSettings.Builder().acceptedDocumentTypes(mine).build()
        mine.add(DocumentCategory.VISA)
        mine.clear()
        assertEquals(setOf(DocumentCategory.PASSPORT), settings.acceptedDocumentTypes)
        assertEquals(setOf(DocumentCategory.PASSPORT), built.acceptedDocumentTypes)
    }

    @Test
    fun toString_shows_the_values() {
        val text = MrzCameraReadSettings(agreeingFrames = 3, acceptedDocumentTypes = setOf(DocumentCategory.VISA)).toString()
        assertTrue("agreeingFrames=3" in text && "VISA" in text, text)
    }
}
