package com.novaplayer.app.playback

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.platform.app.InstrumentationRegistry
import com.novaplayer.app.data.NpPrefs
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class LoudnessDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val samples = 48000 * 3
    private lateinit var player: ExoPlayer
    private lateinit var normalizer: LoudnessNormalization

    private fun pcm(amplitude: Double): ByteArray {
        val data = ByteBuffer.allocate(samples * 2).order(ByteOrder.LITTLE_ENDIAN)
        repeat(samples) { data.putShort((sin(2 * PI * 1000 * it / 48000) * amplitude * 32767).toInt().toShort()) }
        return data.array()
    }

    private fun wav(amplitude: Double): File {
        val pcm = pcm(amplitude)
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray()).putInt(36 + pcm.size).put("WAVEfmt ".toByteArray())
        header.putInt(16).putShort(1).putShort(1).putInt(48000).putInt(96000).putShort(2).putShort(16)
        header.put("data".toByteArray()).putInt(pcm.size)
        return File.createTempFile("loudness-test-", ".wav", context.cacheDir).also {
            it.outputStream().use { output -> output.write(header.array()); output.write(pcm) }
        }
    }

    @Test fun fullRawDecodeMatchesReferenceAndSilence() = runBlocking {
        val tone = wav(0.1)
        val silence = wav(0.0)
        try {
            val measured = withTimeout(20000) { LoudnessScanner.scan(context, Uri.fromFile(tone)) {} }
            assertEquals(-23.0, requireNotNull(measured.lufs), 0.1)
            assertEquals(0.1, measured.samplePeak, 0.0001)
            assertNull(withTimeout(20000) { LoudnessScanner.scan(context, Uri.fromFile(silence)) {} }.lufs)
        } finally {
            tone.delete(); silence.delete()
        }
    }

    @Test fun compressedAacDecodeMatchesReference() = runBlocking {
        val file = File.createTempFile("loudness-test-", ".m4a", context.cacheDir)
        try {
            encodeAac(file, pcm(0.1))
            val measured = withTimeout(30000) { LoudnessScanner.scan(context, Uri.fromFile(file)) {} }
            assertEquals(-23.0, requireNotNull(measured.lufs), 0.3)
            assertTrue(measured.samplePeak > 0.09)
        } finally { file.delete() }
    }

    @Test fun serviceGainSwitchingDisableAndCache() {
        val loud = wav(0.6)
        val quiet = wav(0.01)
        val original = NpPrefs.loudnessEnabled(context)
        val originalRealtime = NpPrefs.loudnessRealtime(context)
        val cache = context.getSharedPreferences("loudness_cache_v2", 0)
        val cacheKeysBefore = cache.all.keys.toSet()
        try {
            instrumentation.runOnMainSync {
                NpPrefs.setLoudnessRealtime(context, false)
                NpPrefs.setLoudnessEnabled(context, true)
                player = ExoPlayer.Builder(context).build()
                normalizer = LoudnessNormalization(context, player)
                player.addListener(object : Player.Listener {
                    override fun onMediaItemTransition(item: MediaItem?, reason: Int) { normalizer.refresh() }
                })
                player.setMediaItem(MediaItem.fromUri(Uri.fromFile(loud)))
                player.prepare()
            }
            await { LoudnessNormalization.status.value.text.contains("dB") }
            instrumentation.runOnMainSync { assertEquals(0.1667f, player.volume, 0.005f) }
            instrumentation.runOnMainSync { NpPrefs.setLoudnessEnabled(context, false) }
            await { var gain = 0f; instrumentation.runOnMainSync { gain = player.volume }; gain == 1f }
            instrumentation.runOnMainSync {
                NpPrefs.setLoudnessEnabled(context, true)
                player.setMediaItem(MediaItem.fromUri(Uri.fromFile(quiet)))
                player.prepare()
            }
            await {
                var gain = 1f
                instrumentation.runOnMainSync { gain = normalizer.appliedGain }
                kotlin.math.abs(gain - 10f) < 0.05f
            }
            instrumentation.runOnMainSync {
                assertEquals(1f, player.volume, 0f)
                assertEquals(10f, normalizer.appliedGain, 0.05f)
            }
            // An audio route/session replacement must keep the measured positive gain.
            instrumentation.runOnMainSync {
                val audio = context.getSystemService(android.media.AudioManager::class.java)
                player.setAudioSessionId(audio.generateAudioSessionId())
            }
            await {
                var gain = 1f
                instrumentation.runOnMainSync { gain = normalizer.appliedGain }
                kotlin.math.abs(gain - 10f) < 0.05f
            }
            instrumentation.runOnMainSync { NpPrefs.setLoudnessEnabled(context, false) }
            await {
                var gain = 0f
                instrumentation.runOnMainSync { gain = normalizer.appliedGain }
                gain == 1f
            }
            instrumentation.runOnMainSync {
                NpPrefs.setLoudnessEnabled(context, true)
                player.setMediaItem(MediaItem.fromUri(Uri.fromFile(loud)))
                player.prepare()
            }
            await { LoudnessNormalization.status.value.text.contains("dB") }
            instrumentation.runOnMainSync { assertEquals(0.1667f, player.volume, 0.005f) }
        } finally {
            instrumentation.runOnMainSync {
                context.getSharedPreferences("nova_player", 0).edit()
                    .putBoolean(NpPrefs.KEY_LOUDNESS, original)
                    .putBoolean(NpPrefs.KEY_LOUDNESS_REALTIME, originalRealtime).commit()
                if (::normalizer.isInitialized) normalizer.release()
                if (::player.isInitialized) player.release()
            }
            loud.delete(); quiet.delete()
            val editor = cache.edit()
            (cache.all.keys - cacheKeysBefore).forEach { editor.remove(it) }
            editor.commit()
        }
    }

    @Test fun realtimePipelineAndFileModeNeverStackGain() {
        val file = wav(0.01)
        val original = NpPrefs.loudnessEnabled(context)
        val originalRealtime = NpPrefs.loudnessRealtime(context)
        val cache = context.getSharedPreferences("loudness_cache_v2", 0)
        val cacheKeysBefore = cache.all.keys.toSet()
        val realtime = RealtimeGainAudioProcessor()
        try {
            instrumentation.runOnMainSync {
                NpPrefs.setLoudnessRealtime(context, true)
                NpPrefs.setLoudnessEnabled(context, true)
                player = ExoPlayer.Builder(context, NormalizationRenderersFactory(context, realtime)).build()
                normalizer = LoudnessNormalization(context, player, realtime)
                player.addListener(object : Player.Listener {
                    override fun onMediaItemTransition(item: MediaItem?, reason: Int) { normalizer.refresh() }
                })
                player.setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
                player.prepare()
            }
            await { realtime.normalizedFrames > 0 }
            assertTrue(realtime.enabled)
            assertTrue(LoudnessNormalization.status.value.realtime)
            assertFalse(LoudnessNormalization.status.value.text.contains("分析中"))
            instrumentation.runOnMainSync {
                assertEquals(1f, normalizer.appliedGain, 0f)
                NpPrefs.setLoudnessRealtime(context, false)
            }
            await {
                var gain = 1f
                instrumentation.runOnMainSync { gain = normalizer.appliedGain }
                kotlin.math.abs(gain - 10f) < 0.05f
            }
            assertFalse(realtime.enabled)
            instrumentation.runOnMainSync {
                NpPrefs.setLoudnessRealtime(context, true)
                assertEquals(1f, normalizer.appliedGain, 0f)
            }
            assertTrue(realtime.enabled)
            instrumentation.runOnMainSync { NpPrefs.setLoudnessEnabled(context, false) }
            assertFalse(realtime.enabled)
            instrumentation.runOnMainSync { assertEquals(1f, normalizer.appliedGain, 0f) }
        } finally {
            instrumentation.runOnMainSync {
                context.getSharedPreferences("nova_player", 0).edit()
                    .putBoolean(NpPrefs.KEY_LOUDNESS, original)
                    .putBoolean(NpPrefs.KEY_LOUDNESS_REALTIME, originalRealtime).commit()
                if (::normalizer.isInitialized) normalizer.release()
                if (::player.isInitialized) player.release()
            }
            file.delete()
            val editor = cache.edit()
            (cache.all.keys - cacheKeysBefore).forEach { editor.remove(it) }
            editor.commit()
        }
    }

    private fun await(condition: () -> Boolean) {
        val end = android.os.SystemClock.elapsedRealtime() + 20000
        while (!condition()) {
            check(android.os.SystemClock.elapsedRealtime() < end) { "Timed out waiting for normalization" }
            Thread.sleep(50)
        }
    }

    private fun encodeAac(file: File, pcm: ByteArray) {
        val encoder = MediaCodec.createEncoderByType("audio/mp4a-latm")
        val muxer = MediaMuxer(file.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var started = false
        try {
            val format = MediaFormat.createAudioFormat("audio/mp4a-latm", 48000, 1)
            format.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            format.setInteger(MediaFormat.KEY_BIT_RATE, 128000)
            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder.start()
            var offset = 0
            var inputEnded = false
            var outputEnded = false
            var track = -1
            val info = MediaCodec.BufferInfo()
            val deadline = android.os.SystemClock.elapsedRealtime() + 20000
            while (!outputEnded) {
                check(android.os.SystemClock.elapsedRealtime() < deadline)
                if (!inputEnded) {
                    val index = encoder.dequeueInputBuffer(10000)
                    if (index >= 0) {
                        val buffer = requireNotNull(encoder.getInputBuffer(index))
                        val count = minOf(buffer.remaining(), pcm.size - offset) / 2 * 2
                        buffer.put(pcm, offset, count)
                        encoder.queueInputBuffer(index, 0, count, offset.toLong() * 1000000 / 96000,
                            if (count == 0) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                        offset += count
                        inputEnded = count == 0
                    }
                }
                val index = encoder.dequeueOutputBuffer(info, 10000)
                if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    track = muxer.addTrack(encoder.outputFormat)
                    muxer.start(); started = true
                } else if (index >= 0) {
                    if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                        muxer.writeSampleData(track, requireNotNull(encoder.getOutputBuffer(index)), info)
                    }
                    outputEnded = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    encoder.releaseOutputBuffer(index, false)
                }
            }
        } finally {
            runCatching { encoder.stop() }; encoder.release()
            if (started) muxer.stop()
            muxer.release()
        }
    }
}
