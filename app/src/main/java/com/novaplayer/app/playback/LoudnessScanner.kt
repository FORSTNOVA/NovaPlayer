package com.novaplayer.app.playback

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Decodes only audio, without playing it or changing the media file. */
internal object LoudnessScanner {
    suspend fun scan(context: Context, uri: Uri, progress: suspend (Int) -> Unit): LoudnessMeasurement {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(context, uri, null)
            val audioTracks = (0 until extractor.trackCount).filter {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            }
            // The player can choose another language in multi-audio videos. Never use a
            // measurement of a potentially different soundtrack to control its gain.
            require(audioTracks.size == 1) { "仅支持单音轨文件" }
            val track = audioTracks.single()
            val format = extractor.getTrackFormat(track)
            extractor.selectTrack(track)
            val duration = if (format.containsKey(MediaFormat.KEY_DURATION))
                format.getLong(MediaFormat.KEY_DURATION) else 0L
            val mime = requireNotNull(format.getString(MediaFormat.KEY_MIME))
            var meter: LoudnessMeter? = null
            var pcmChannels = 0
            var pcmEncoding = AudioFormat.ENCODING_PCM_16BIT
            fun configure(pcm: MediaFormat) {
                pcmChannels = pcm.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                val rate = pcm.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                meter = LoudnessMeter(rate, pcmChannels)
                pcmEncoding = if (pcm.containsKey(MediaFormat.KEY_PCM_ENCODING))
                    pcm.getInteger(MediaFormat.KEY_PCM_ENCODING) else AudioFormat.ENCODING_PCM_16BIT
                require(pcmEncoding in listOf(AudioFormat.ENCODING_PCM_16BIT,
                    AudioFormat.ENCODING_PCM_FLOAT, AudioFormat.ENCODING_PCM_24BIT_PACKED,
                    AudioFormat.ENCODING_PCM_32BIT)) { "不支持的音频精度" }
            }
            fun consume(buffer: ByteBuffer) {
                buffer.order(ByteOrder.LITTLE_ENDIAN)
                val size = when (pcmEncoding) {
                    AudioFormat.ENCODING_PCM_16BIT -> 2
                    AudioFormat.ENCODING_PCM_24BIT_PACKED -> 3
                    else -> 4
                }
                require(buffer.remaining() % (size * pcmChannels) == 0)
                while (buffer.remaining() >= size) {
                    val sample = when (pcmEncoding) {
                        AudioFormat.ENCODING_PCM_FLOAT -> buffer.float.toDouble()
                        AudioFormat.ENCODING_PCM_32BIT -> buffer.int / 2147483648.0
                        AudioFormat.ENCODING_PCM_24BIT_PACKED -> {
                            val x = (buffer.get().toInt() and 255) or
                                ((buffer.get().toInt() and 255) shl 8) or (buffer.get().toInt() shl 16)
                            x / 8388608.0
                        }
                        else -> buffer.short / 32768.0
                    }
                    requireNotNull(meter).add(sample)
                }
            }
            var lastPercent = -1
            suspend fun report(timeUs: Long) {
                val percent = if (duration > 0) (timeUs * 100 / duration).toInt().coerceIn(0, 99) else 0
                if (percent != lastPercent) {
                    lastPercent = percent
                    progress(percent)
                }
            }
            if (mime == "audio/raw") {
                configure(format)
                val buffer = ByteBuffer.allocateDirect(1024 * 1024)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    buffer.clear()
                    val size = extractor.readSampleData(buffer, 0)
                    if (size < 0) break
                    buffer.position(0).limit(size)
                    consume(buffer)
                    report(extractor.sampleTime)
                    if (!extractor.advance()) break
                }
            } else {
                val decoder = MediaCodec.createDecoderByType(mime)
                codec = decoder
                decoder.configure(format, null, null, 0)
                decoder.start()
                val info = MediaCodec.BufferInfo()
                var inputEnded = false
                var outputEnded = false
                var lastOutput = android.os.SystemClock.elapsedRealtime()
                while (!outputEnded) {
                    currentCoroutineContext().ensureActive()
                    if (!inputEnded) {
                        val input = decoder.dequeueInputBuffer(10000)
                        if (input >= 0) {
                            val buffer = requireNotNull(decoder.getInputBuffer(input))
                            val size = extractor.readSampleData(buffer, 0)
                            if (size < 0) {
                                decoder.queueInputBuffer(input, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputEnded = true
                            } else {
                                decoder.queueInputBuffer(input, 0, size, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }
                    val output = decoder.dequeueOutputBuffer(info, 10000)
                    when {
                        output == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> configure(decoder.outputFormat)
                        output >= 0 -> {
                            lastOutput = android.os.SystemClock.elapsedRealtime()
                            try {
                                if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                                    if (meter == null) configure(decoder.outputFormat)
                                    val buffer = requireNotNull(decoder.getOutputBuffer(output))
                                    buffer.position(info.offset).limit(info.offset + info.size)
                                    consume(buffer)
                                    report(info.presentationTimeUs)
                                }
                                outputEnded = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                            } finally {
                                decoder.releaseOutputBuffer(output, false)
                            }
                        }
                    }
                    check(android.os.SystemClock.elapsedRealtime() - lastOutput < 15000) { "解码超时" }
                }
            }
            return requireNotNull(meter).measurement()
        } finally {
            codec?.let { runCatching { it.stop() }; it.release() }
            extractor.release()
        }
    }
}
