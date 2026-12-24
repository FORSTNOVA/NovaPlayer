package com.novaplayer.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.os.Build
import android.util.LruCache
import com.novaplayer.app.model.MediaEntry
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** 有封面、无内嵌封面和读取失败是三种不同结果。错误由调用方展示，不缓存。 */
internal sealed interface Artwork {
    data class Image(val bitmap: Bitmap) : Artwork
    data object NoCover : Artwork
}

internal object ThumbnailLoader {
    private val cache = object : LruCache<String, Artwork>((Runtime.getRuntime().maxMemory() / 8192L).toInt()) {
        override fun sizeOf(key: String, value: Artwork) = when (value) {
            Artwork.NoCover -> 1
            is Artwork.Image -> (value.bitmap.byteCount + 1023) / 1024
        }
    }
    private val slots = Semaphore(3)

    private fun key(entry: MediaEntry, large: Boolean) = "${entry.uri}:${entry.modifiedMs}:$large"

    fun cached(entry: MediaEntry, large: Boolean) = cache.get(key(entry, large))

    suspend fun load(context: Context, entry: MediaEntry, large: Boolean): Artwork =
        withContext(Dispatchers.IO) {
            slots.withPermit {
                val id = key(entry, large)
                cache.get(id)?.let { return@withPermit it }
                val reader = MediaMetadataRetriever()
                val result = try {
                    reader.setDataSource(context, entry.uri)
                    if (entry.isVideo) videoFrame(reader) else embeddedArt(reader, if (large) 1024 else 192)
                } finally {
                    reader.release()
                }
                cache.put(id, result)
                result
            }
        }

    private fun videoFrame(reader: MediaMetadataRetriever): Artwork {
        val frame = if (Build.VERSION.SDK_INT >= 27) {
            reader.getScaledFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 384, 384)
        } else {
            reader.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        }
        if (frame == null) throw IOException("无法解码视频缩略图")
        return Artwork.Image(scaled(frame, 384))
    }

    private fun embeddedArt(reader: MediaMetadataRetriever, edge: Int): Artwork {
        val data = reader.embeddedPicture ?: return Artwork.NoCover
        val options = BitmapFactory.Options().apply {
            inJustDecodeBounds = true
            inSampleSize = 1
        }
        BitmapFactory.decodeByteArray(data, 0, data.size, options)
        options.inJustDecodeBounds = false
        val longest = maxOf(options.outWidth, options.outHeight)
        while (longest / options.inSampleSize > edge * 2) options.inSampleSize *= 2
        val cover = BitmapFactory.decodeByteArray(data, 0, data.size, options)
            ?: throw IOException("内嵌封面无法解码")
        return Artwork.Image(scaled(cover, edge))
    }

    private fun scaled(source: Bitmap, edge: Int): Bitmap {
        val longest = maxOf(source.width, source.height)
        if (longest <= edge) return source
        val width = (source.width * edge / longest).coerceAtLeast(1)
        val height = (source.height * edge / longest).coerceAtLeast(1)
        return Bitmap.createScaledBitmap(source, width, height, true)
    }
}
