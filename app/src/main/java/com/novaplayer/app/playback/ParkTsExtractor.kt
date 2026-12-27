package com.novaplayer.app.playback

import android.content.Context
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.ParserException
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.TimestampAdjuster
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.hls.BundledHlsMediaChunkExtractor
import androidx.media3.exoplayer.hls.DefaultHlsExtractorFactory
import androidx.media3.exoplayer.hls.HlsExtractorFactory
import androidx.media3.exoplayer.hls.HlsMediaChunkExtractor
import androidx.media3.extractor.DefaultExtractorInput
import androidx.media3.extractor.DiscardingTrackOutput
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.text.SubtitleParser
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import androidx.media3.extractor.ts.ElementaryStreamReader
import androidx.media3.extractor.ts.H264Reader
import androidx.media3.extractor.ts.PesReader
import androidx.media3.extractor.ts.SeiReader
import androidx.media3.extractor.ts.TsExtractor
import androidx.media3.extractor.ts.TsPayloadReader
import com.novaplayer.app.data.ParkLibrary

/** Some offline AVC playlists carry SPS/PPS only at the start of a continuous sequence. */
@androidx.annotation.OptIn(UnstableApi::class)
internal class ParkTsExtractor(
    private val context: Context,
    private val standard: DefaultHlsExtractorFactory = DefaultHlsExtractorFactory(),
) : HlsExtractorFactory by standard {
    override fun createExtractor(
        uri: Uri, format: Format, muxedCaptionFormats: List<Format>?,
        timestampAdjuster: TimestampAdjuster, responseHeaders: Map<String, List<String>>,
        sniffingExtractorInput: ExtractorInput, playerId: PlayerId,
    ): HlsMediaChunkExtractor {
        val codecs = format.codecs
        val declared = !codecs.isNullOrEmpty()
        if (!uri.toString().endsWith(".ts") ||
            (declared && !MimeTypes.containsCodecsCorrespondingToMimeType(codecs, MimeTypes.VIDEO_H264))) {
            return standard.createExtractor(uri, format, muxedCaptionFormats, timestampAdjuster,
                responseHeaders, sniffingExtractorInput, playerId)
        }
        // Match DefaultHlsExtractorFactory's stream filtering and implicit CEA-608 channel.
        val captions = muxedCaptionFormats ?: listOf(Format.Builder()
            .setSampleMimeType(MimeTypes.APPLICATION_CEA608).build())
        var flags = DefaultTsPayloadReaderFactory.FLAG_IGNORE_SPLICE_INFO_STREAM
        if (declared && !MimeTypes.containsCodecsCorrespondingToMimeType(codecs, MimeTypes.AUDIO_AAC)) {
            flags = flags or DefaultTsPayloadReaderFactory.FLAG_IGNORE_AAC_STREAM
        }
        if (muxedCaptionFormats != null) flags = flags or DefaultTsPayloadReaderFactory.FLAG_OVERRIDE_CAPTION_DESCRIPTORS
        val readers = DefaultTsPayloadReaderFactory(flags, captions)
        val factory = object : TsPayloadReader.Factory by readers {
            override fun createPayloadReader(type: Int, info: TsPayloadReader.EsInfo): TsPayloadReader? {
                if (type != TsExtractor.TS_STREAM_TYPE_H264) return readers.createPayloadReader(type, info)
                val avc = H264Reader(SeiReader(captions, MimeTypes.VIDEO_MP2T), false, false, MimeTypes.VIDEO_MP2T)
                return PesReader(StartingAvcReader(avc) { parameters(uri) })
            }
        }
        return BundledHlsMediaChunkExtractor(transport(timestampAdjuster, factory), format, timestampAdjuster)
    }

    // Probe with an independent timestamp adjuster and discard samples. Only the two codec
    // initialization NAL units reach the real reader, never the first segment's audio, frames or PTS.
    private fun parameters(segment: Uri): List<ByteArray> {
        val first = ParkLibrary.sequenceStart(context, segment)
        if (first == segment) throw ParserException.createForMalformedContainer(
            "H.264 首个分片缺少 SPS/PPS · ${first.lastPathSegment}", null)
        val source = ParkDataSource(context)
        val length = source.open(DataSpec(first))
        val probe = transport(TimestampAdjuster(0L), DefaultTsPayloadReaderFactory())
        try {
            val input = DefaultExtractorInput(source, 0, length)
            val output = ParameterOutput()
            probe.init(output)
            val position = PositionHolder()
            while (input.position < 1024 * 1024 && probe.read(input, position) == Extractor.RESULT_CONTINUE) {
                output.parameters?.let { return it }
            }
            throw ParserException.createForMalformedContainer(
                "无法从同一时间段的首片读取 H.264 SPS/PPS · ${first.lastPathSegment}", null)
        } finally {
            probe.release()
            source.close()
        }
    }

    private fun transport(clock: TimestampAdjuster, readers: TsPayloadReader.Factory) =
        TsExtractor(TsExtractor.MODE_HLS, TsExtractor.FLAG_EMIT_RAW_SUBTITLE_DATA,
            SubtitleParser.Factory.UNSUPPORTED, clock, readers, TsExtractor.DEFAULT_TIMESTAMP_SEARCH_BYTES)

    private class ParameterOutput : ExtractorOutput {
        var parameters: List<ByteArray>? = null
        private val discard = DiscardingTrackOutput()
        private val video = object : TrackOutput by discard {
            override fun format(format: Format) {
                if (format.sampleMimeType != MimeTypes.VIDEO_H264 || format.initializationData.size != 2) {
                    throw ParserException.createForMalformedContainer("首片与目标分片的 H.264 格式不匹配", null)
                }
                parameters = format.initializationData
            }
        }

        override fun track(id: Int, type: Int): TrackOutput = if (type == C.TRACK_TYPE_VIDEO) video else discard
        override fun endTracks() = Unit
        override fun seekMap(seekMap: SeekMap) = Unit
    }

    private class StartingAvcReader(
        private val reader: H264Reader,
        private val parameters: () -> List<ByteArray>,
    ) : ElementaryStreamReader by reader {
        private var prefix: AvcPrefix? = AvcPrefix()

        override fun consume(data: ParsableByteArray) {
            val start = prefix
            if (start != null) {
                when (start.inspect(data.data, data.position, data.limit())) {
                    AvcPrefix.Result.MORE -> {
                        data.skipBytes(data.bytesLeft())
                        return
                    }
                    AvcPrefix.Result.NEEDS_PARAMETERS -> parameters().forEach { reader.consume(ParsableByteArray(it)) }
                    AvcPrefix.Result.SELF_CONTAINED -> Unit
                }
                val buffered = start.buffered()
                if (buffered.isNotEmpty()) reader.consume(ParsableByteArray(buffered))
                prefix = null
            }
            reader.consume(data)
        }
    }
}
