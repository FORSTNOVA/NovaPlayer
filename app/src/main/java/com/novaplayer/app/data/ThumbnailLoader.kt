package com.novaplayer.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * 媒体缩略图加载器：视频取首帧，音频取内嵌封面。
 * 带内存 LRU 缓存与并发限制，避免列表滚动卡顿。
 */
object ThumbnailLoader {

    private const val THUMB_SIZE = 160

    private val cache: LruCache<String, Bitmap> = run {
        // 使用约 1/8 的可用堆内存作为缩略图缓存
        val maxMemoryKb = (Runtime.getRuntime().maxMemory() / 1024 / 8).toInt()
        object : LruCache<String, Bitmap>(maxMemoryKb) {
            override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
        }
    }

    /** 限制同时解码的数量，防止快速滚动时卡住 UI */
    private val semaphore = Semaphore(3)

    fun cached(uriString: String): Bitmap? = cache.get(uriString)

    suspend fun load(context: Context, uri: Uri, isVideo: Boolean): Bitmap? =
        withContext(Dispatchers.IO) {
            val key = uri.toString()
            cache.get(key)?.let { return@withContext it }
            semaphore.withPermit {
                val source = if (isVideo) readVideoFrame(context, uri) else readAudioArt(context, uri)
                val thumb = source?.let { cropToSquare(it) }
                if (thumb != null) cache.put(key, thumb)
                thumb
            }
        }

    private fun readVideoFrame(context: Context, uri: Uri): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            // 取第 1 秒的关键帧，避免全黑首帧
            retriever.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: retriever.getFrameAtTime(0L)
        } catch (e: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun readAudioArt(context: Context, uri: Uri): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            val data = retriever.embeddedPicture
            if (data != null && data.isNotEmpty()) {
                BitmapFactory.decodeByteArray(data, 0, data.size)
            } else {
                null
            }
        } catch (e: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun cropToSquare(src: Bitmap): Bitmap? {
        if (src.width <= 0 || src.height <= 0) return null
        return try {
            val size = minOf(src.width, src.height)
            val x = (src.width - size) / 2
            val y = (src.height - size) / 2
            val cropped = Bitmap.createBitmap(src, x, y, size, size)
            Bitmap.createScaledBitmap(cropped, THUMB_SIZE, THUMB_SIZE, true)
        } catch (e: Exception) {
            null
        }
    }
}
