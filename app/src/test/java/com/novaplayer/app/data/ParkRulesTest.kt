package com.novaplayer.app.data

import java.io.IOException
import org.junit.Assert.*
import org.junit.Test

class ParkRulesTest {
    private val pkg = ParkDatabase.PACKAGE
    private val folder = "$pkg/files/downloads/" + ParkPaths.digest("source") + "/" + ParkPaths.digest("work")
    private val playlist = "video_720p.m3u8"
    private fun path(dir: String) = ParkPaths.directory(dir, "source", "work", 0)

    @Test fun mapsOnlyCurrentUsersLibrary() {
        assertEquals("external/$folder", path("/storage/emulated/0/Android/data/$folder"))
        assertEquals("private/$folder", path("/data/user/0/$folder"))
        assertEquals("shared/Movies/$folder", path("/storage/emulated/0/Movies/$folder"))
        assertThrows(IOException::class.java) { path("/data/user/10/$folder") }
        assertThrows(IOException::class.java) { path("/storage/emulated/0/Android/data/another/$folder") }
        assertThrows(IllegalArgumentException::class.java) { path("/storage/emulated/0/../$folder") }
        assertThrows(IllegalArgumentException::class.java) { path("/data/user/0/$folder/fake") }
    }

    @Test fun episodeIdentityAndFileTypes() {
        val episode = "episode_" + ParkPaths.digest("chapter") + "/video_1080p.mp4"
        assertEquals(episode, ParkPaths.episode(episode, "chapter"))
        assertThrows(IllegalArgumentException::class.java) { ParkPaths.episode(episode, "other") }
        assertThrows(IllegalArgumentException::class.java) { ParkPaths.episode("video_720p.mp4.part", "_") }
        assertThrows(IllegalArgumentException::class.java) { ParkPaths.attachment("id", "fake.wav") }
        assertThrows(IllegalArgumentException::class.java) {
            ParkPaths.attachment("id", ParkPaths.digest("id") + ".db")
        }
    }

    @Test fun workerRejectsOtherPackagesAndPrivateFiles() {
        ParkPaths.checkFile("external/$folder/$playlist.part.tracks/video.m3u8.part.hls/123.mp4".split('/'))
        ParkPaths.checkFile("private/$folder/${ParkPaths.digest("chapter")}/bundle.json".split('/'))
        for (path in listOf("private/other/$folder/$playlist", "private/$folder/park.db",
            "shared/Android/data/$folder/$playlist", "private/$folder/$playlist.part.hls/1.mp4.part")) {
            assertThrows(IOException::class.java) { ParkPaths.checkFile(path.split('/')) }
        }
    }

    @Test fun manualSelectionScopesAlternatePackageAndSharedResources() {
        val hashes = folder.substringAfter("downloads/")
        for (root in listOf("private/org.example/files", "external/org.example/files/offline", "shared/Books")) {
            val path = "$root/$hashes"
            ParkPaths.checkFile("$path/$playlist.part.hls/1.ts".split('/'), root)
            ParkPaths.checkFile("$path/${ParkPaths.digest("chapter")}/bundle.json".split('/'), root)
            assertThrows(IOException::class.java) { ParkPaths.checkFile("$path/park.db".split('/'), root) }
            assertThrows(IOException::class.java) { ParkPaths.checkFile("${root}2/$hashes/$playlist".split('/'), root) }
        }
        for (root in listOf("private/org.example/databases", "private/org.example", "shared/Android/data",
            "shared/Books/../Pictures", "shared")) {
            assertThrows(IOException::class.java) { ParkPaths.checkFile("$root/$hashes/$playlist".split('/'), root) }
        }
    }

    @Test fun savedRootRequiresAnExplicitDownloadFolder() {
        for (path in listOf(emptyList(), listOf("shared"), listOf("private", pkg), listOf("park", "entry"))) {
            assertThrows(IOException::class.java) { ParkPaths.checkFolder(path, browsing = false) }
        }
        ParkPaths.checkFolder(listOf("shared", "下载 #1 + 100%"), browsing = false)
    }

    @Test fun playlistCannotEscapeItsOwnSegments() {
        assertTrue(ParkPaths.resource(playlist, "$playlist.part.hls/0.ts"))
        assertTrue(ParkPaths.resource(playlist, "$playlist.part.tracks/audio.m3u8.part.hls/0.mp4"))
        assertFalse(ParkPaths.resource(playlist, "video_480p.m3u8.part.hls/0.ts"))
        assertFalse(ParkPaths.resource(playlist, "$playlist.part.tracks/../video.m3u8"))
        assertFalse(ParkPaths.resource("video_0p.mp4", "video_0p.mp4.part.hls/1.ts"))
    }

    @Test fun hlsRejectsRemoteReferencesAndIncompleteMedia() {
        val local = "#EXTM3U\n#EXTINF:2,\n$playlist.part.hls/1.ts\n#EXT-X-ENDLIST\n"
        val reader = ParkPlaylist(playlist, local, 1L)
        val data = ByteArray(10)
        assertEquals(10, reader.read(3,10,data))
        assertEquals(local.substring(3,13), data.decodeToString())
        for (invalid in listOf(local.substringBefore("#EXT-X-ENDLIST"), local.replace(playlist,"https://remote/video"),
            local.replace("#EXTINF", "#EXT-X-KEY:METHOD=AES-128,URI=\"file:///bad\"\n#EXTINF"),
            local.replace("1.ts","../secret.ts"))) {
            assertThrows(IOException::class.java) { ParkPlaylist(playlist, invalid, 0) }
        }
    }

    @Test fun hlsInitializesFromTheCurrentDiscontinuitySequenceOnly() {
        fun part(n: Int) = "$playlist.part.hls/$n.ts"
        val text = listOf("#EXTM3U", "#EXT-X-MEDIA-SEQUENCE:41", "#EXTINF:5,", part(41),
            "#EXTINF:5,", part(42), "#EXT-X-DISCONTINUITY", "#EXTINF:5,", part(50),
            "#EXTINF:5,", part(51), "#EXT-X-ENDLIST").joinToString("\n")
        val checked = ParkPlaylist(playlist, text, 1L)
        assertEquals(part(41), checked.sequenceStart(part(42)))
        assertEquals(part(50), checked.sequenceStart(part(50)))
        assertEquals(part(50), checked.sequenceStart(part(51)))
        assertThrows(IOException::class.java) { checked.sequenceStart(part(0)) }
    }

    @Test fun lrcSupportsMultipleTimesAndOffset() {
        val result = ParkCaptions.parse("lrc", "[offset:+250]\n[00:01.50][00:03.00]line\n[00:02.1]two")
        assertNull(result.at(1249))
        assertEquals("line", result.at(1250))
        assertEquals("two", result.at(1850))
        assertEquals("line", result.at(2750))
    }

    @Test fun subtitleRangesAndSeek() {
        val srt = ParkCaptions.parse("srt", "1\r\n00:00:01,300 --> 00:00:04,012\r\nA\r\nB")
        assertEquals("A\nB", srt.at(4011))
        assertNull(srt.at(4012))
        assertEquals("A\nB", srt.at(1300))
        val vtt = ParkCaptions.parse("vtt", "WEBVTT\n\n00:01.000 --> 00:02.500 align:start\n<i>caption</i>")
        assertEquals("caption", vtt.at(1100))
        assertNull(vtt.at(2500))
        assertThrows(IllegalArgumentException::class.java) { ParkCaptions.parse("srt", "broken") }
    }
}
