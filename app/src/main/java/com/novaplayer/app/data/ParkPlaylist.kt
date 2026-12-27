package com.novaplayer.app.data

import java.io.IOException

/** Serve exactly the bytes we checked. An edited on-disk playlist cannot redirect the player. */
internal class ParkPlaylist(name: String, text: String, override val modified: Long) : MediaReader {
    private val bytes = text.toByteArray()
    private val sequenceStarts = mutableMapOf<String, String>()
    override val size = bytes.size.toLong()

    init {
        val lines = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        if (lines.firstOrNull() != "#EXTM3U") throw IOException("无法识别本地 HLS 清单")
        val master = lines.any { it.startsWith("#EXT-X-STREAM-INF:") }
        val prefix = "$name.part.tracks/"
        val map = Regex("#EXT-X-MAP:URI=\"([^\"]+)\"")
        val audio = """#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="audio",NAME="audio",DEFAULT=YES,AUTOSELECT=YES,URI="${prefix}audio.m3u8""""
        val segment = Regex(Regex.escape(name) + """\.part\.hls/[0-9]+\.(ts|mp4)""")
        var entries = 0
        var sound = 0
        var sequenceStart: String? = null
        for (line in lines) {
            val valid = when {
                !line.startsWith('#') -> {
                    entries++
                    if (master) line == prefix + "video.m3u8" else segment.matches(line)
                }
                line.startsWith("#EXT-X-MEDIA:") -> {
                    sound++
                    master && line == audio
                }
                line.startsWith("#EXT-X-MAP:") -> {
                    val match = map.matchEntire(line)
                    !master && match != null && segment.matches(match.groupValues[1])
                }
                line.contains("URI=", ignoreCase = true) -> false
                line.startsWith("#EXT-X-KEY:") || line.startsWith("#EXT-X-DEFINE:") -> false
                else -> true
            }
            if (!valid) throw IOException("HLS 清单包含非本地资源或不支持的指令")
            if (line == "#EXT-X-DISCONTINUITY") sequenceStart = null
            if (!master && !line.startsWith('#')) {
                if (sequenceStart == null) sequenceStart = line
                sequenceStarts[line] = sequenceStart
            }
        }
        if (master && (entries != 1 || sound != 1) ||
            !master && (entries == 0 || "#EXT-X-ENDLIST" !in lines)) throw IOException("HLS 清单不完整")
    }

    fun sequenceStart(segment: String): String = sequenceStarts[segment]
        ?: throw IOException("HLS 分片不在当前清单中 · $segment")

    override fun read(offset: Long, count: Int, buffer: ByteArray): Int {
        if (offset >= size) return 0
        val n = minOf(count.toLong(), size - offset).toInt()
        bytes.copyInto(buffer, 0, offset.toInt(), offset.toInt() + n)
        return n
    }
    override fun close() = Unit
}
