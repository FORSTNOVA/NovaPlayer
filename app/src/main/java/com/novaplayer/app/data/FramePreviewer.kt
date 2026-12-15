package com.novaplayer.app.data

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * 进度拖动预览：解码指定时间点的视频帧。
 *
 * 采用「分桶 + LRU 缓存」策略：把整条视频分成 100 段，每段缓存一帧代表画面，
 * 拖动时优先命中缓存，未命中才异步解码，避免频繁 seek 造成卡顿。
 */
object FramePreviewer {

    private const val PREVIEW_WIDTH = 320
    private const val BUCKET_COUNT = 100

    private val cache: LruCache<String, Bitmap> = run {
        val maxMemoryKb = (Runtime.getRuntime().maxMemory() / 1024 / 8).toInt()
        object : LruCache<String, Bitmap>(maxMemoryKb) {
            override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
        }
    }

    /** 同时最多 1 个解码任务，保证拖动流畅 */
    private val semaphore = Semaphore(1)

    /** 复用 retriever，避免反复 setDataSource 的开销 */
    private val retrievers = ConcurrentHashMap<String, MediaMetadataRetriever>()

    /**
     * 获取 [timeMs] 附近的一帧（可能返回同段内其他毫秒的帧，用于预览足够）。
     */
    suspend fun frame(
        context: Context,
        uri: Uri,
        timeMs: Long,
        durationMs: Long,
    ): Bitmap? = withContext(Dispatchers.IO) {
        if (durationMs <= 0) return@withContext null
        val bucket = bucketIndex(timeMs, durationMs)
        val key = "${uri}#$bucket"
        cache.get(key)?.let { return@withContext it }

        semaphore.withPermit {
            cache.get(key)?.let { return@withContext it }
            val retriever = retrieverFor(context, uri) ?: return@withContext null
            val targetMs = bucketTimeMs(bucket, durationMs)
            val bmp = try {
                retriever.getFrameAtTime(
                    targetMs * 1000L,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                )
            } catch (e: Exception) {
                null
            }
            val scaled = bmp?.let { scale(it) }
            if (scaled != null) cache.put(key, scaled)
            scaled
        }
    }

    private fun bucketIndex(timeMs: Long, durationMs: Long): Int {
        val size = (durationMs / BUCKET_COUNT).coerceAtLeast(1)
        return (timeMs.coerceAtLeast(0) / size).toInt()
    }

    private fun bucketTimeMs(bucket: Int, durationMs: Long): Long {
        val size = (durationMs / BUCKET_COUNT).coerceAtLeast(1)
        return bucket * size + size / 2
    }

    private fun scale(src: Bitmap): Bitmap? {
        if (src.width <= 0 || src.height <= 0) return null
        return try {
            val w = PREVIEW_WIDTH
            val h = (src.height.toFloat() * w / src.width).toInt().coerceAtLeast(1)
            Bitmap.createScaledBitmap(src, w, h, true)
        } catch (e: Exception) {
            null
        }
    }

    private fun retrieverFor(context: Context, uri: Uri): MediaMetadataRetriever? {
        val key = uri.toString()
        retrievers[key]?.let { return it }
        return try {
            val r = MediaMetadataRetriever()
            r.setDataSource(context, uri)
            retrievers[key] = r
            r
        } catch (e: Exception) {
            null
        }
    }

    /** 播放结束或退出播放页时释放解码器 */
    fun release(uriString: String) {
        retrievers.remove(uriString)?.let { runCatching { it.release() } }
    }

    fun releaseAll() {
        retrievers.values.forEach { runCatching { it.release() } }
        retrievers.clear()
    }
}
