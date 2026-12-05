package com.xurify.music.ui.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackPositionTest {
    @Test
    fun reportsElapsedFractionForKnownDuration() {
        val position = PlaybackPosition(elapsedSeconds = 92, durationSeconds = 265)
        assertTrue(position.canSeek)
        assertEquals(92L, position.displayedElapsedSeconds)
        assertEquals(0.347f, position.fraction, 0.001f)
    }

    @Test
    fun clampsElapsedTimeAndProgressToDuration() {
        val overrun = PlaybackPosition(500, 265)
        assertEquals(265L, overrun.displayedElapsedSeconds)
        assertEquals(1f, overrun.fraction, 0f)
        val negative = PlaybackPosition(-2, 265)
        assertEquals(0L, negative.displayedElapsedSeconds)
        assertEquals(0f, negative.fraction, 0f)
    }

    @Test
    fun disablesSeekWithoutAValidDurationButPreservesElapsedTime() {
        for (duration in listOf(null, 0L, -1L, Long.MIN_VALUE)) {
            val position = PlaybackPosition(92, duration)
            assertFalse(position.canSeek)
            assertEquals(92L, position.displayedElapsedSeconds)
            assertEquals(0f, position.fraction, 0f)
        }
    }
}
