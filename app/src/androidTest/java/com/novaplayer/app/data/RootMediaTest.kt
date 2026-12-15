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
        val request = ParcelFileDescriptor.createPipe()
        val response = ParcelFileDescriptor.createPipe()
        val worker = FutureTask {
            DataInputStream(ParcelFileDescriptor.AutoCloseInputStream(request[0]).buffered()).use { input ->
                DataOutputStream(ParcelFileDescriptor.AutoCloseOutputStream(response[1]).buffered()).use { out ->
                    RootWorker.serve(mapOf("private" to base.path), input, out)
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
            connection.set(null, null)
            output.close()
            worker.get(3, TimeUnit.SECONDS)
            input.close()
            check(link.delete() && audio.delete() && other.delete() && dir.delete() && base.delete())
        }
    }
}
