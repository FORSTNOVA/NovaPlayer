package com.novaplayer.app.data

internal class ParkCaptions private constructor(private val lines: List<Cue>) {
    private data class Cue(val start: Long, val end: Long, val text: String)

    fun at(ms: Long): String? {
        var low = 0
        var high = lines.size
        while (low < high) {
            val mid = (low + high) ushr 1
            if (lines[mid].start <= ms) low = mid + 1 else high = mid
        }
        if (low == 0) return null
        val cue = lines[low - 1]
        return cue.text.takeIf { ms < cue.end }
    }

    companion object {
        private val timestamp = Regex("""(?:(\d+):)?(\d+):(\d{2})(?:[.,](\d{1,3}))?""")
        private val tag = Regex("""\[(\d+:\d{2}(?:[.,]\d{1,3})?)\]""")
        private fun millis(value: String): Long {
            val match = requireNotNull(timestamp.matchEntire(value)) { "时间码无效 · $value" }
            val (h, m, s, f) = match.destructured
            val hours = if (h.isEmpty()) 0L else h.toLong()
            return ((hours * 60 + m.toLong()) * 60 + s.toLong()) * 1000 + f.padEnd(3, '0').toLong()
        }

        fun parse(type: String, raw: String): ParkCaptions {
            val text = raw.replace("\r\n", "\n").replace('\r', '\n')
            val cues = when (type) {
                "lrc" -> {
                    val offsetTag = Regex("""(?i)\[offset:([+-]?\d+)\]""").find(text)
                    val offset = if (offsetTag == null) 0L else offsetTag.groupValues[1].toLong()
                    val lyrics = text.lines().flatMap { line ->
                        val body = line.replace(tag, "").trim()
                        tag.findAll(line).map { millis(it.groupValues[1]) - offset to body }
                    }.groupBy({ it.first }, { it.second }).toSortedMap().toList()
                    lyrics.mapIndexed { i, (start, body) ->
                        val end = if (i == lyrics.lastIndex) Long.MAX_VALUE else lyrics[i + 1].first
                        Cue(start, end, body.joinToString("\n"))
                    }
                }
                "srt", "vtt" -> buildList {
                    for (block in text.trim().split(Regex("""\n[ \t]*\n+"""))) {
                        val lines = block.lines()
                        if (lines.first().startsWith("WEBVTT") || lines.first().startsWith("NOTE") ||
                            lines.first() == "STYLE" || lines.first() == "REGION") continue
                        val i = lines.indexOfFirst { "-->" in it }
                        require(i in 0..1) { "字幕缺少时间码" }
                        val range = lines[i].split("-->")
                        val start = millis(range[0].trim())
                        val end = millis(range[1].trim().substringBefore(' '))
                        require(end > start) { "字幕结束时间无效" }
                        val body = lines.drop(i + 1).joinToString("\n").replace(Regex("<[^>]+>"), "")
                        add(Cue(start, end, body))
                    }
                }.sortedBy { it.start }
                else -> throw IllegalArgumentException("不支持的字幕格式 $type")
            }
            require(cues.isNotEmpty()) { "无有效字幕" }
            return ParkCaptions(cues)
        }
    }
}
