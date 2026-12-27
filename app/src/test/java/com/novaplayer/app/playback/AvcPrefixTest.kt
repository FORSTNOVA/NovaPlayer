package com.novaplayer.app.playback

import com.novaplayer.app.playback.AvcPrefix.Result
import java.io.IOException
import org.junit.Assert.*
import org.junit.Test

class AvcPrefixTest {
    private val aud = byteArrayOf(0, 0, 0, 1, 9, 0x10)
    private val sps = byteArrayOf(0, 0, 0, 1, 0x67, 0x64, 0, 0x1f)
    private val pps = byteArrayOf(0, 0, 1, 0x68, 0x28)
    private val idr = byteArrayOf(0, 0, 1, 0x65, 0x13)

    private fun checkSplits(bytes: ByteArray, expected: Result) {
        for (boundary in 0 until bytes.size) {
            val prefix = AvcPrefix()
            val padded = byteArrayOf(99, 37) + bytes + byteArrayOf(99)
            val first = prefix.inspect(padded, 2, 2 + boundary)
            if (first == Result.MORE) {
                assertArrayEquals(bytes.copyOf(boundary), prefix.buffered())
                assertEquals("split at $boundary", expected, prefix.inspect(padded, 2 + boundary, 2 + bytes.size))
            } else assertEquals(expected, first)
        }
    }

    @Test fun detectsInBandHeadersAcrossPacketBoundaries() {
        checkSplits(aud + sps + pps + idr, Result.SELF_CONTAINED)
    }

    @Test fun middleSegmentNeedsBothParameterSetsBeforeFirstSlice() {
        checkSplits(aud + idr, Result.NEEDS_PARAMETERS)
        checkSplits(aud + pps + idr, Result.NEEDS_PARAMETERS)
        checkSplits(aud + sps + idr, Result.NEEDS_PARAMETERS)
        checkSplits(byteArrayOf(0, 0, 1, 0x41) + sps + pps, Result.NEEDS_PARAMETERS)
    }

    @Test fun emulationPreventionAndSeiAreNotParameterSets() {
        checkSplits(aud + byteArrayOf(0,0,1,6,0,0,3,1,0x67,0,0,3,1,0x68) + idr, Result.NEEDS_PARAMETERS)
    }

    @Test fun malformedHeaderCannotGrowWithoutBound() {
        val prefix = AvcPrefix()
        val block = ByteArray(1024)
        repeat(256) { assertEquals(Result.MORE, prefix.inspect(block, 0, block.size)) }
        assertThrows(IOException::class.java) { prefix.inspect(block, 0, 1) }
    }
}
