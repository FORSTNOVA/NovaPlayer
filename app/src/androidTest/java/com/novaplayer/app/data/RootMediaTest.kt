package com.novaplayer.app.data

import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.system.Os
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DataSpec
import com.novaplayer.app.playback.LibrarySources
import com.novaplayer.app.playback.ParkDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.platform.app.InstrumentationRegistry
import com.novaplayer.app.ui.externalMediaUri
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class RootMediaTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val folder = RootMedia.privateData.buildUpon().appendPath("example.player").build()
    private val roots = listOf(folder.toString())
    private val name = "中文 ' # % | $ 01.WAV"
    private val uri = folder.buildUpon().appendPath(name).build()

    @Test fun scopeAndContentGrants() {
        assertEquals("private/example.player/$name", RootMedia.authorizedPath(uri, roots))
        assertThrows(SecurityException::class.java) { RootMedia.authorizedPath(uri, emptyList()) }
        assertThrows(SecurityException::class.java) {
            RootMedia.authorizedPath(Uri.parse("$folder.other/sound.wav"), roots)
        }
        for (path in listOf("%2e%2e/sound.wav", "dir%2ffile.wav", "prefs.xml", "bad%00.wav")) {
            assertThrows(IllegalArgumentException::class.java) {
                RootMedia.authorizedPath(Uri.parse("$folder/$path"), roots)
            }
        }
        assertNull(externalMediaUri(Intent(Intent.ACTION_VIEW, uri)))
        assertThrows(SecurityException::class.java) { context.contentResolver.openFileDescriptor(uri, "rw") }
    }

    private fun wav(): ByteArray {
        val size = 4 * 44100 * 2
        return ByteBuffer.allocate(size + 44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()).putInt(size + 36).put("WAVEfmt ".toByteArray())
            putInt(16).putShort(1).putShort(1).putInt(44100).putInt(88200)
            putShort(2).putShort(16).put("data".toByteArray()).putInt(size)
            repeat(size / 2) { putShort((it % 200).toShort()) }
        }.array()
    }

    // Use the real worker protocol with a fixture directory and no su grants on the test device.
    @Test fun scanReadSeekAndRevoke() {
        val base = context.cacheDir.resolve("root-test")
        val dir = base.resolve("example.player")
        check(dir.mkdirs())
        val audio = File(dir, name)
        val bytes = wav()
        audio.writeBytes(bytes)
        val link = File(dir, "link.wav")
        Os.symlink(audio.path, link.path)
        val other = File(dir, "example.xml")
        other.writeText("not audio")
        withWorker(base) { pipe ->
            NpPrefs.addRoot(context, folder.toString())
            try {
                assertEquals("example.player", RootMedia.list(context, RootMedia.privateData).single().name)
                assertThrows(IOException::class.java) { pipe.open("private/example.player/link.wav") }
                val entry = runBlocking {
                    val entries = MediaScanner.scanRoots(context, roots)
                    MediaScanner.enrichDurations(context, entries).single()
                }
                assertEquals(uri, entry.uri)
                assertFalse(entry.isVideo)
                assertEquals(4000L, entry.durationMs)
                assertEquals(bytes.size.toLong(), entry.sizeBytes)
                context.contentResolver.openFileDescriptor(uri, "r")!!.use { descriptor ->
                    val block = ByteArray(4096)
                    assertEquals(block.size, Os.pread(descriptor.fileDescriptor, block, 0, block.size, 221111L))
                    assertArrayEquals(bytes.copyOfRange(221111, 221111 + block.size), block)
                }
                val ready = CompletableFuture<Long>()
                val main = Handler(Looper.getMainLooper())
                main.post {
                    val player = ExoPlayer.Builder(context).build()
                    player.addListener(object : Player.Listener {
                        override fun onPlayerError(error: PlaybackException) {
                            player.release()
                            ready.completeExceptionally(error)
                        }
                        override fun onPlaybackStateChanged(playbackState: Int) {
                            if (playbackState == Player.STATE_READY) {
                                val position = player.currentPosition
                                player.release()
                                ready.complete(position)
                            }
                        }
                    })
                    player.setMediaItem(MediaItem.fromUri(uri), 2300L)
                    player.prepare()
                }
                assertEquals(2300L, ready.get(12, TimeUnit.SECONDS))
                NpPrefs.removeRoot(context, folder.toString())
                assertThrows(SecurityException::class.java) { RootMedia.open(context, uri) }
            } finally {
                NpPrefs.removeRoot(context, folder.toString())
            }
        }
        check(link.delete() && audio.delete() && other.delete() && dir.delete() && base.delete())
    }

    private fun <T> withWorker(base: File, run: (RootPipe) -> T): T {
        val request = ParcelFileDescriptor.createPipe()
        val response = ParcelFileDescriptor.createPipe()
        val worker = FutureTask {
            DataInputStream(ParcelFileDescriptor.AutoCloseInputStream(request[0]).buffered()).use { input ->
                DataOutputStream(ParcelFileDescriptor.AutoCloseOutputStream(response[1]).buffered()).use { out ->
                    RootWorker.serve(mapOf("private" to base.path, "shared" to base.path, "external" to base.path), input, out)
                }
            }
        }
        Thread(worker).start()
        val input = DataInputStream(ParcelFileDescriptor.AutoCloseInputStream(response[0]).buffered())
        val output = DataOutputStream(ParcelFileDescriptor.AutoCloseOutputStream(request[1]).buffered())
        val pipe = RootPipe(input, output) { output.close() }
        pipe.handshake()
        val connection = RootMedia::class.java.getDeclaredField("current").apply { isAccessible = true }
        assertNull(connection.get(null))
        connection.set(null, pipe)
        try {
            return run(pipe)
        } finally {
            connection.set(null, null)
            output.close()
            worker.get(3, TimeUnit.SECONDS)
            input.close()
        }
    }

    // Two 2-second 96x64 solid-colour AVC segments at 2 fps. The second has an IDR but
    // no in-band SPS/PPS. Starting it with a new extractor used to buffer until EOF.
    @Test fun prepareAvcFromMiddleOfLocalPlaylist() {
        assertEquals(2500L, prepareAvc(discontinuity = false))
    }

    @Test fun cannotBorrowParametersAcrossDiscontinuity() {
        val failure = assertThrows(ExecutionException::class.java) { prepareAvc(discontinuity = true) }
        val cause = generateSequence<Throwable>(failure) { it.cause }.last()
        assertTrue(cause.toString(), cause is IOException && cause.message?.contains("SPS/PPS") == true)
    }

    private fun prepareAvc(discontinuity: Boolean): Long {
        val base = context.cacheDir.resolve("avc-startup")
        val app = base.resolve("example.player")
        val files = app.resolve("files")
        val source = files.resolve(ParkPaths.digest("avc"))
        val work = source.resolve(ParkPaths.digest("colour"))
        val list = work.resolve("video_64p.m3u8")
        val parts = work.resolve(list.name + ".part.hls")
        check(parts.mkdirs())
        val first = parts.resolve("41.ts")
        val next = parts.resolve("42.ts")
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val assets = instrumentation.context.assets
        try {
            first.writeBytes(assets.open("park/start.ts").use { it.readBytes() })
            next.writeBytes(assets.open("park/middle.ts").use { it.readBytes() })
            list.writeText(buildString {
                appendLine("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:2\n#EXT-X-MEDIA-SEQUENCE:41")
                appendLine("#EXTINF:2,\n${parts.name}/41.ts")
                if (discontinuity) appendLine("#EXT-X-DISCONTINUITY")
                appendLine("#EXTINF:2,\n${parts.name}/42.ts\n#EXT-X-ENDLIST")
            })
            return withWorker(base) {
                val root = folder.buildUpon().appendPath("files").build()
                val entry = runBlocking { ParkLibrary.refresh(context, root).tracks.values.single() }
                val ready = CompletableFuture<Long>()
                lateinit var player: ExoPlayer
                instrumentation.runOnMainSync {
                    player = ExoPlayer.Builder(context, LibrarySources(context)).build()
                    player.addListener(object : Player.Listener {
                        override fun onPlayerError(error: PlaybackException) {
                            ready.completeExceptionally(error)
                        }
                        override fun onPlaybackStateChanged(playbackState: Int) {
                            if (playbackState == Player.STATE_READY) ready.complete(player.currentPosition)
                        }
                    })
                    player.setMediaItem(MediaItem.fromUri(entry.uri), 2500L)
                    player.prepare()
                }
                try {
                    ready.get(10, TimeUnit.SECONDS)
                } finally {
                    instrumentation.runOnMainSync { player.release() }
                }
            }
        } finally {
            ParkLibrary.disconnect()
            for (file in listOf(next, first, parts, list, work, source, files, app, base)) check(file.delete())
        }
    }

    @Test fun pickDownloadsAfterMissingPackageAndPlayFromSelectedTree() {
        val base = context.cacheDir.resolve("manual-park")
        val files = base.resolve("example.player/files")
        val source = files.resolve("下载 #1/${ParkPaths.digest("source")}")
        val work = source.resolve(ParkPaths.digest("book"))
        val chapter = work.resolve(ParkPaths.digest("chapter"))
        check(chapter.mkdirs())
        val audio = chapter.resolve(ParkPaths.digest("track") + ".wav").apply { writeBytes(wav()) }
        val sub = chapter.resolve(ParkPaths.digest("lyrics") + ".lrc").apply { writeText("[00:00.00]Hello") }
        val json = chapter.resolve("bundle.json")
        json.writeText("""{"complete":true,"entries":[
            {"id":"track","type":"audio","name":"Song.wav","file":"${audio.name}","size":${audio.length()}},
            {"id":"lyrics","type":"subtitle","name":"Song.lrc","file":"${sub.name}","size":${sub.length()}}
        ]}""")
        val series = source.resolve(ParkPaths.digest("series"))
        val episode = series.resolve("episode_" + ParkPaths.digest("1"))
        val playlist = episode.resolve("video_720p.m3u8")
        val pieces = episode.resolve(playlist.name + ".part.hls")
        check(pieces.mkdirs())
        val data = ByteArray(300_001) { (it * 31).toByte() }
        val segment = pieces.resolve("1.ts").apply { writeBytes(data) }
        playlist.writeText("#EXTM3U\n#EXTINF:2,\n${pieces.name}/1.ts\n#EXT-X-ENDLIST\n")
        val empty = files.resolve("empty")
        check(empty.mkdir())
        try {
            withWorker(base) {
                val missing = assertThrows(IOException::class.java) { runBlocking { ParkLibrary.refresh(context, null) } }
                assertTrue(missing.message!!.contains("默认目录"))
                assertEquals("files", RootMedia.list(context, folder, park = true).single().name)
                val root = folder.buildUpon().appendPath("files").build()
                assertThrows(IOException::class.java) {
                    runBlocking { ParkLibrary.refresh(context, Uri.withAppendedPath(root, "empty")) }
                }
                runBlocking {
                    for (choice in listOf(root, Uri.withAppendedPath(RootMedia.shared, "example.player"),
                        Uri.withAppendedPath(RootMedia.external, "example.player/files"))) {
                        val library = ParkLibrary.refresh(context, choice)
                        assertEquals(choice, library.root)
                        assertEquals(2, library.works.size)
                        val song = library.works.single { !it.video }.tracks.single()
                        assertEquals("Song.wav", song.name)
                        assertEquals("Hello", ParkLibrary.captions(context, song.subtitles.single()).at(0))
                        RootMedia.open(context, song.uri).use { reader ->
                            val buffer = ByteArray(4)
                            assertEquals(4, reader.read(0, 4, buffer))
                            assertEquals("RIFF", buffer.decodeToString())
                        }
                        val hls = library.works.single { it.video }.tracks.single()
                        RootMedia.open(context, hls.uri).use { assertEquals(playlist.length(), it.size) }
                        val piece = Uri.withAppendedPath(hls.uri.buildUpon().path("/park/${hls.key}/${pieces.name}").build(), "1.ts")
                        RootMedia.open(context, piece).use { assertEquals(data.size.toLong(), it.size) }
                        val direct = ParkDataSource(context)
                        val range = DataSpec.Builder().setUri(piece).setPosition(187).setLength(170_000).build()
                        try {
                            assertEquals(170_000L, direct.open(range))
                            val target = ByteArray(170_008)
                            var offset = 8
                            while (offset < target.size) {
                                val n = direct.read(target, offset, minOf(4096, target.size - offset))
                                assertTrue(n > 0)
                                offset += n
                            }
                            assertArrayEquals(data.copyOfRange(187, 170_187), target.copyOfRange(8, offset))
                            assertEquals(-1, direct.read(target, 0, 1))
                        } finally {
                            direct.close()
                        }
                        try {
                            assertEquals(playlist.length(), direct.open(DataSpec(hls.uri)))
                            val bytes = ByteArray(7)
                            assertEquals(7, direct.read(bytes, 0, 7))
                            assertEquals("#EXTM3U", bytes.decodeToString())
                        } finally {
                            direct.close()
                        }
                        assertThrows(IOException::class.java) {
                            direct.open(DataSpec.Builder().setUri(piece).setPosition(segment.length() + 1).build())
                        }
                        assertThrows(IOException::class.java) { direct.open(DataSpec(Uri.parse("https://example.org/test.ts"))) }
                        ParkLibrary.disconnect()
                        assertThrows(IOException::class.java) { direct.open(DataSpec(piece)) }
                        assertThrows(IOException::class.java) { RootMedia.open(context, song.uri) }
                    }
                }
            }
        } finally {
            ParkLibrary.disconnect()
            for (file in listOf(segment, playlist, pieces, episode, series, json, audio, sub, chapter,
                work, source, source.parentFile!!, empty, files, files.parentFile!!, base)) check(file.delete())
        }
    }
}
