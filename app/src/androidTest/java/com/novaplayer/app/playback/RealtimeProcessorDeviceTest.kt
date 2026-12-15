package com.novaplayer.app.playback

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.*
import org.junit.Test

class RealtimeProcessorDeviceTest {
    private fun process(input: ByteArray, encoding: Int, channels: Int, enabled: Boolean): ByteArray {
        val processor = RealtimeGainAudioProcessor()
        processor.enabled = enabled
        val format = AudioFormat(48000, channels, encoding)
        processor.configure(format)
        processor.flush()
        val result = ByteArrayOutputStream()
        fun drain() {
            val buffer = processor.output
            val bytes = ByteArray(buffer.remaining())
            buffer.get(bytes)
            result.write(bytes)
        }
        var offset = 0
        var batch = 1
        while (offset < input.size) {
            val count = minOf((batch % 127 + 1) * format.bytesPerFrame, input.size - offset)
            val buffer = ByteBuffer.allocateDirect(count).order(ByteOrder.LITTLE_ENDIAN)
            buffer.put(input, offset, count).flip()
            processor.queueInput(buffer)
            assertFalse(buffer.hasRemaining())
            drain()
            offset += count
            batch += 17
        }
        processor.queueEndOfStream()
        drain()
        assertTrue(processor.isEnded)
        processor.reset()
        return result.toByteArray()
    }

    @Test fun disabledIsByteExactAtEverySupportedPrecisionIncludingPartialTail() {
        for ((encoding, bytesPerSample) in listOf(C.ENCODING_PCM_16BIT to 2,
            C.ENCODING_PCM_24BIT to 3, C.ENCODING_PCM_32BIT to 4, C.ENCODING_PCM_FLOAT to 4)) {
            val input = ByteArray(10013 * 2 * bytesPerSample) { ((it * 73 + 19) % 256).toByte() }
            assertArrayEquals("encoding=$encoding", input, process(input, encoding, 2, false))
        }
    }

    @Test fun enabledPreservesSampleCountAndBoundsAbruptPeaks() {
        val input = ByteBuffer.allocate(10013 * 2).order(ByteOrder.LITTLE_ENDIAN)
        repeat(10013) { input.putShort(if (it % 2 == 0) 32767 else -32768) }
        val output = process(input.array(), C.ENCODING_PCM_16BIT, 1, true)
        assertEquals(input.capacity(), output.size)
        val buffer = ByteBuffer.wrap(output).order(ByteOrder.LITTLE_ENDIAN)
        while (buffer.hasRemaining()) assertTrue(kotlin.math.abs(buffer.short.toInt()) <= 29205)
    }
}
