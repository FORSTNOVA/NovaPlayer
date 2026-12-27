package com.novaplayer.app.playback

import android.content.Context
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import com.novaplayer.app.data.MediaReader
import com.novaplayer.app.data.ParkLibrary
import java.io.EOFException
import java.io.IOException

/** Keep all playlist and segment requests on the same validated, local-only read path. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class LibrarySources(
    context: Context,
    private val ordinary: MediaSource.Factory = DefaultMediaSourceFactory(context),
) : MediaSource.Factory by ordinary {
    private val park = HlsMediaSource.Factory(DataSource.Factory { ParkDataSource(context) })
        .setExtractorFactory(ParkTsExtractor(context))
        .setTimestampAdjusterInitializationTimeoutMs(8_000)
        // A local read error must reach the caller. Resuming at the extractor's read-ahead
        // offset can skip the failed header and replace the original cause with an EOF error.
        .setLoadErrorHandlingPolicy(object : DefaultLoadErrorHandlingPolicy(0) {
            override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo) = C.TIME_UNSET
        })

    override fun createMediaSource(mediaItem: MediaItem): MediaSource {
        val uri = requireNotNull(mediaItem.localConfiguration).uri
        return if (ParkLibrary.isHls(uri)) park.createMediaSource(mediaItem)
            else ordinary.createMediaSource(mediaItem)
    }
}

/**
 * Each HLS loader owns its reader and read-ahead window. A seek closes the old handle and
 * opens the requested byte range without routing reads through the shared proxy FD thread.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class ParkDataSource(private val context: Context) : BaseDataSource(false) {
    private var reader: MediaReader? = null
    private var current: Uri? = null
    private var position = 0L
    private var remaining = 0L
    private val block = ByteArray(128 * 1024)
    private var cursor = 0
    private var limit = 0

    override fun getUri() = current

    override fun open(dataSpec: DataSpec): Long {
        check(reader == null)
        val uri = dataSpec.uri
        if (!ParkLibrary.isPark(uri)) throw IOException("分片不属于本地媒体库 · $uri")
        transferInitializing(dataSpec)
        val file = ParkLibrary.open(context, uri)
        val available = file.size - dataSpec.position
        val requested = if (dataSpec.length == C.LENGTH_UNSET.toLong()) available else dataSpec.length
        if (available < 0 || requested > available) {
            file.close()
            throw EOFException("分片读取范围越界 · ${uri.lastPathSegment} · ${dataSpec.position} + $requested / ${file.size}")
        }
        reader = file
        current = uri
        position = dataSpec.position
        remaining = requested
        cursor = 0
        limit = 0
        transferStarted(dataSpec)
        return requested
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (remaining == 0L) return C.RESULT_END_OF_INPUT
        if (cursor == limit) {
            val count = minOf(remaining, block.size.toLong()).toInt()
            limit = checkNotNull(reader).read(position, count, block)
            if (limit == 0) throw EOFException("分片提前结束 · ${checkNotNull(current).lastPathSegment} · 偏移 $position")
            cursor = 0
        }
        val n = minOf(length, limit - cursor)
        block.copyInto(buffer, offset, cursor, cursor + n)
        cursor += n
        position += n
        remaining -= n
        bytesTransferred(n)
        return n
    }

    override fun close() {
        val file = reader ?: return
        reader = null
        current = null
        try {
            file.close()
        } finally {
            transferEnded()
        }
    }
}
