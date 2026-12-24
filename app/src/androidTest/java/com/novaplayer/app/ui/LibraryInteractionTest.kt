package com.novaplayer.app.ui

import androidx.core.net.toUri
import com.novaplayer.app.data.RootMedia
import com.novaplayer.app.model.MediaEntry
import com.novaplayer.app.model.SortField
import com.novaplayer.app.model.SortOrder
import com.novaplayer.app.playback.PlaybackService
import com.novaplayer.app.playback.sessionItem
import com.novaplayer.app.playback.toEntry
import org.junit.Assert.*
import org.junit.Test

class LibraryInteractionTest {
    private val song = MediaEntry("content://demo/2".toUri(), "Demo 2", false,
        sizeBytes = 5_000_000_000L, durationMs = 125_000L, modifiedMs = 1_701_000_000_000L)
    private val film = MediaEntry("content://demo/1".toUri(), "Demo 1", true)
    private val offline = MediaEntry("content://${RootMedia.AUTHORITY}/park/item/video.m3u8".toUri(), "Demo 10", true)
    private val all = listOf(offline, song, film)

    @Test fun visibleOrderIsPlaybackOrder() {
        val sorted = SortOrder(SortField.NAME, false)
        fun results(filter: MediaFilter, query: String) =
            sorted.media(all.filter(filter::includes)).matching(query)

        assertEquals(listOf(film, song, offline), results(MediaFilter.ALL, "  DeMo  "))
        assertEquals(listOf(film, offline), results(MediaFilter.VIDEO, " 1"))
        assertEquals(listOf(song), results(MediaFilter.AUDIO, ""))
        assertTrue(results(MediaFilter.AUDIO, "10").isEmpty())
    }

    @Test fun historyScopeTravelsWithTheItem() {
        fun records(entry: MediaEntry, temporary: Boolean) =
            requireNotNull(entry.sessionItem(temporary).mediaMetadata.extras).getBoolean(PlaybackService.EXTRA_HISTORY)
        assertTrue(records(song, false))
        assertTrue(records(film, false))
        assertFalse(records(offline, false))
        assertFalse(records(song, true))
        assertEquals(all, all.map { it.sessionItem(false).toEntry() })
    }

    @Test fun savedOrderSurvivesMissingSourcesAndScanUpdates() {
        val scanned = song.copy(durationMs = 80_000, sizeBytes = 42)
        val recovered = all.withMetadata(mapOf(song.uri to scanned))
        assertEquals(listOf(offline, scanned, film), recovered)
        assertEquals(listOf(scanned, film, offline), SortOrder(SortField.DURATION, true).media(recovered))
    }
}
