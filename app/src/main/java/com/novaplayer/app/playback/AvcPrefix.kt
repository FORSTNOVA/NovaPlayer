package com.novaplayer.app.playback

import java.io.ByteArrayOutputStream
import java.io.IOException

/** Examine only the beginning of the first Annex B access unit, across PES/TS packet boundaries. */
internal class AvcPrefix {
    enum class Result { MORE, SELF_CONTAINED, NEEDS_PARAMETERS }

    private var zeros = 0
    private var header = false
    private var sps = false
    private var pps = false
    private val pending = ByteArrayOutputStream()

    fun inspect(bytes: ByteArray, start: Int, limit: Int): Result {
        for (i in start until limit) {
            val value = bytes[i].toInt() and 0xff
            if (header) {
                when (value and 31) {
                    7 -> sps = true
                    8 -> pps = true
                    in 1..5 -> return Result.NEEDS_PARAMETERS
                }
                if (sps && pps) return Result.SELF_CONTAINED
            }
            header = value == 1 && zeros >= 2
            zeros = if (value == 0) zeros + 1 else 0
        }
        if (pending.size() + limit - start > 256 * 1024) {
            throw IOException("H.264 起始数据超过 256 KiB，仍未找到参数集或视频帧")
        }
        pending.write(bytes, start, limit - start)
        return Result.MORE
    }

    fun buffered(): ByteArray = pending.toByteArray()
}
