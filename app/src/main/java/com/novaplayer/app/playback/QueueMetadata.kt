package com.novaplayer.app.playback

import android.os.Bundle
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import com.novaplayer.app.data.ParkLibrary
import com.novaplayer.app.model.MediaEntry

private const val SIZE_BYTES = "sizeBytes"
private const val DURATION_MS = "durationMs"
private const val MODIFIED_MS = "modifiedMs"

internal fun MediaEntry.recordInHistory(temporary: Boolean) = !temporary && !ParkLibrary.isPark(uri)

internal val MediaItem.recordsHistory: Boolean
    get() = requireNotNull(mediaMetadata.extras).getBoolean(PlaybackService.EXTRA_HISTORY)

/** 所有入口用同一份会话元数据，后台换曲也遵守最近播放的记录范围。 */
internal fun MediaEntry.sessionItem(temporary: Boolean): MediaItem {
    val extras = Bundle().apply {
        putBoolean(PlaybackService.EXTRA_IS_VIDEO, isVideo)
        putBoolean(PlaybackService.EXTRA_HISTORY, recordInHistory(temporary))
        putLong(SIZE_BYTES, sizeBytes)
        putLong(DURATION_MS, durationMs)
        putLong(MODIFIED_MS, modifiedMs)
    }
    return MediaItem.Builder().setMediaId(uri.toString()).setUri(uri)
        .setMediaMetadata(MediaMetadata.Builder().setTitle(displayName).setExtras(extras).build())
        .build()
}

internal fun MediaItem.toEntry(): MediaEntry {
    val meta = mediaMetadata
    val details = requireNotNull(meta.extras)
    return MediaEntry(mediaId.toUri(), requireNotNull(meta.title).toString(),
        details.getBoolean(PlaybackService.EXTRA_IS_VIDEO), details.getLong(SIZE_BYTES),
        details.getLong(DURATION_MS), details.getLong(MODIFIED_MS))
}
