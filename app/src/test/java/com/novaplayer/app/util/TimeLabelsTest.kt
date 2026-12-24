package com.novaplayer.app.util

import org.junit.Assert.assertEquals
import org.junit.Test

class TimeLabelsTest {
    @Test fun scannerAndDecoderShowSameTrackLength() {
        assertEquals("02:42", formatMediaLength(162_024))
        assertEquals("02:42", formatMediaLength(161_999))
        assertEquals("02:41", formatDuration(161_999))
    }

    @Test fun hourBoundaryDoesNotAdvanceElapsedPosition() {
        assertEquals("59:59", formatMediaLength(3_599_499))
        assertEquals("1:00:00", formatMediaLength(3_599_500))
        assertEquals("59:59", formatDuration(3_599_999))
    }
}
