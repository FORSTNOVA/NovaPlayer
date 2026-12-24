package com.novaplayer.app.playback

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** Always part of the PCM chain so the switch can work during playback.
 * Bypass copies original bytes, preserving precision and all samples exactly.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class RealtimeGainAudioProcessor : BaseAudioProcessor() {
    @Volatile var enabled = false
    @Volatile var configured = false
        private set
    @Volatile var supported = false
        private set
    @Volatile var gainDb = 0.0
        private set
    @Volatile var normalizedFrames = 0L
        private set
    @Volatile private var resetEpoch = 0
    private var seenEpoch = 0
    private var pending = ByteBuffer.allocate(0)
    private var samples = DoubleArray(0)
    private var leveler: RealtimeLeveler? = null
    private var frameSize = 0

    fun restart() { resetEpoch++ }

    override fun onConfigure(input: AudioFormat): AudioFormat {
        configured = true
        supported = input.sampleRate in 8000..192000 && input.channelCount in 1..2 &&
            input.encoding in listOf(C.ENCODING_PCM_16BIT, C.ENCODING_PCM_24BIT,
                C.ENCODING_PCM_32BIT, C.ENCODING_PCM_FLOAT)
        return if (supported) input else AudioFormat.NOT_SET
    }

    override fun onFlush() {
        normalizedFrames = 0
        gainDb = 0.0
        if (inputAudioFormat == AudioFormat.NOT_SET || !supported) return
        frameSize = inputAudioFormat.bytesPerFrame
        val frames = maxOf(1, inputAudioFormat.sampleRate / 50)
        pending = ByteBuffer.allocate(frames * frameSize).order(ByteOrder.LITTLE_ENDIAN)
        samples = DoubleArray(frames * inputAudioFormat.channelCount)
        resetLeveler()
    }

    private fun resetLeveler() {
        leveler = RealtimeLeveler(inputAudioFormat.sampleRate, inputAudioFormat.channelCount)
        seenEpoch = resetEpoch
        gainDb = 0.0
    }

    override fun queueInput(input: ByteBuffer) {
        require(frameSize > 0 && input.remaining() % frameSize == 0)
        val completeBytes = (pending.position() + input.remaining()) / pending.capacity() * pending.capacity()
        val output = replaceOutputBuffer(completeBytes).order(ByteOrder.LITTLE_ENDIAN)
        while (input.hasRemaining()) {
            val count = minOf(input.remaining(), pending.remaining())
            val limit = input.limit()
            input.limit(input.position() + count)
            pending.put(input)
            input.limit(limit)
            if (!pending.hasRemaining()) {
                pending.flip()
                processBlock(output)
                pending.clear()
            }
        }
        output.flip()
    }

    private fun processBlock(output: ByteBuffer) {
        if (!enabled) {
            output.put(pending)
            gainDb = 0.0
            return
        }
        if (seenEpoch != resetEpoch) resetLeveler()
        val frames = pending.remaining() / frameSize
        val count = frames * inputAudioFormat.channelCount
        for (i in 0 until count) {
            samples[i] = when (inputAudioFormat.encoding) {
                C.ENCODING_PCM_FLOAT -> pending.float.toDouble()
                C.ENCODING_PCM_32BIT -> pending.int / 2147483648.0
                C.ENCODING_PCM_24BIT -> {
                    val value = (pending.get().toInt() and 255) or
                        ((pending.get().toInt() and 255) shl 8) or (pending.get().toInt() shl 16)
                    value / 8388608.0
                }
                else -> pending.short / 32768.0
            }
        }
        val processor = requireNotNull(leveler)
        processor.process(samples, frames)
        for (i in 0 until count) {
            val sample = samples[i]
            when (inputAudioFormat.encoding) {
                C.ENCODING_PCM_FLOAT -> output.putFloat(sample.toFloat())
                C.ENCODING_PCM_32BIT -> output.putInt((sample * 2147483648.0).roundToLong()
                    .coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt())
                C.ENCODING_PCM_24BIT -> {
                    val value = (sample * 8388608).roundToInt().coerceIn(-8388608, 8388607)
                    output.put(value.toByte()).put((value shr 8).toByte()).put((value shr 16).toByte())
                }
                else -> output.putShort((sample * 32768).roundToInt().coerceIn(-32768, 32767).toShort())
            }
        }
        gainDb = processor.gainDb
        normalizedFrames += frames
    }

    override fun onQueueEndOfStream() {
        if (pending.position() == 0) return
        val output = replaceOutputBuffer(pending.position()).order(ByteOrder.LITTLE_ENDIAN)
        pending.flip()
        processBlock(output)
        pending.clear()
        output.flip()
    }

    override fun onReset() {
        configured = false
        supported = false
        pending = ByteBuffer.allocate(0)
        samples = DoubleArray(0)
        leveler = null
        frameSize = 0
        gainDb = 0.0
        normalizedFrames = 0
    }
}
