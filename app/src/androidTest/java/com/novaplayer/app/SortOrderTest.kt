package com.novaplayer.app

import android.net.Uri
import com.novaplayer.app.model.MediaEntry
import com.novaplayer.app.model.Playlist
import com.novaplayer.app.model.SortField
import com.novaplayer.app.model.SortOrder
import org.junit.Assert.assertEquals
import org.junit.Test

class SortOrderTest {
    private fun entry(name: String, value: Long = 0) =
        MediaEntry(Uri.parse("file:///$name"), name, false, value, value, value)

    @Test fun naturalOrder() {
        val names = listOf("第1集", "第2集", "第10集", "第11集")
        val input = names.reversed().map { entry(it) }
        assertEquals(names, SortOrder(SortField.NAME, false).media(input).map { it.displayName })
        assertEquals(input, SortOrder(SortField.NAME, true).media(input))
    }

    @Test fun pinyinAndCase() {
        val order = SortOrder(SortField.NAME, false)
        val names = listOf("阿", "北", "中")
        assertEquals(names, order.media(names.reversed().map { entry(it) }).map { it.displayName })
        val latin = listOf(entry("a2"), entry("A10"), entry("B1"))
        assertEquals(latin, order.media(latin.reversed()))
    }

    @Test fun unknownMetadataAlwaysLast() {
        val small = entry("B", 1)
        val large = entry("A", 5000000000L)
        val unknown = entry("C")
        val input = listOf(unknown, large, small)
        for (field in listOf(SortField.SIZE, SortField.DURATION, SortField.MODIFIED)) {
            assertEquals(listOf(small, large, unknown), SortOrder(field, false).media(input))
            assertEquals(listOf(large, small, unknown), SortOrder(field, true).media(input))
        }
    }

    @Test fun originalOrderPreserved() {
        val input = listOf(entry("B"), entry("A"))
        assertEquals(input.reversed(), SortOrder(SortField.NAME, false).media(input))
        assertEquals(input.reversed(), SortOrder(SortField.ADDED, true).media(input))
        assertEquals(listOf("B", "A"), SortOrder(SortField.ADDED, false).media(input).map { it.displayName })
    }

    @Test fun playlistDirectory() {
        val first = Playlist("a", "列表2", createdAt = 2)
        val last = Playlist("b", "列表10", createdAt = 10)
        val input = listOf(first, last)
        assertEquals(input.reversed(), SortOrder(SortField.CREATED, true).playlists(input))
        assertEquals(input, SortOrder(SortField.NAME, false).playlists(input.reversed()))
    }
}
