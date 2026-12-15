package com.novaplayer.app.playback

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.media3.exoplayer.ExoPlayer
import com.novaplayer.app.data.NpPrefs
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

data class LoudnessStatus(val enabled: Boolean = false, val text: String = "已关闭",
    val realtime: Boolean = false)

/** One owner in PlaybackService; switching pages never resets the setting or gain. */
internal class LoudnessNormalization(private val context: Context, private val player: ExoPlayer,
    private val realtimeProcessor: RealtimeGainAudioProcessor? = null) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var job: Job? = null
    private val prefs = NpPrefs.prefs(context)
    // v1 stored attenuation-only gain, without the peak needed for safe amplification.
    private val cache = context.getSharedPreferences("loudness_cache_v2", Context.MODE_PRIVATE)
    private var currentPlan: NormalizationPlan? = null
    private val output = LinearGainOutput(player) { currentPlan?.let(::publishReady) }
    internal val appliedGain: Float get() = output.appliedGain
    private val preferenceListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == NpPrefs.KEY_LOUDNESS || key == NpPrefs.KEY_LOUDNESS_REALTIME) refresh()
    }

    init {
        prefs.registerOnSharedPreferenceChangeListener(preferenceListener)
        refresh()
    }

    fun refresh() {
        job?.cancel()
        realtimeProcessor?.enabled = false
        currentPlan = null
        output.apply(1f)
        val enabled = NpPrefs.loudnessEnabled(context)
        val realtime = NpPrefs.loudnessRealtime(context)
        val uri = player.currentMediaItem?.localConfiguration?.uri
            ?: player.currentMediaItem?.mediaId?.takeIf { it.isNotBlank() }?.let(Uri::parse)
        if (!enabled || uri == null) {
            mutableStatus.value = LoudnessStatus(enabled, if (enabled) "等待播放" else "已关闭", realtime)
            return
        }
        if (realtime) {
            realtimeProcessor?.restart()
            realtimeProcessor?.enabled = true
            job = scope.launch {
                while (true) {
                    val text = when {
                        realtimeProcessor == null -> "实时处理尚未初始化"
                        realtimeProcessor.configured && !realtimeProcessor.supported -> "此音频格式不支持实时均衡"
                        !realtimeProcessor.configured && player.isPlaying -> "当前输出未经过实时均衡"
                        realtimeProcessor.normalizedFrames == 0L -> "实时均衡 · 等待音频"
                        else -> String.format(Locale.ROOT, "实时均衡 · %+.1f dB", realtimeProcessor.gainDb)
                    }
                    mutableStatus.value = LoudnessStatus(true, text, true)
                    delay(500)
                }
            }
            return
        }
        mutableStatus.value = LoudnessStatus(true, "正在读取分析结果")
        job = scope.launch {
            try {
                val measurement = withContext(Dispatchers.IO) {
                    val key = cacheKey(uri)
                    val cached = key?.let { cache.getString(it, null) }?.let { raw ->
                        runCatching {
                            val json = JSONObject(raw)
                            val lufs = if (json.isNull("lufs")) null else json.getDouble("lufs")
                            val peak = json.getDouble("peak")
                            require(peak.isFinite() && peak >= 0 && (lufs == null || lufs.isFinite()))
                            LoudnessMeasurement(lufs, peak)
                        }.getOrNull()
                    }
                    if (cached != null) cached else {
                        // Unknown files initially retain their original gain, rather than
                        // borrowing another file's measurement or using a changing AGC.
                        val scanned = LoudnessScanner.scan(context, uri) { percent ->
                            withContext(Dispatchers.Main) {
                                mutableStatus.value = LoudnessStatus(true, "分析中 $percent% · 暂用原音量")
                            }
                        }
                        if (key != null) {
                            val json = JSONObject().put("lufs", scanned.lufs ?: JSONObject.NULL)
                                .put("peak", scanned.samplePeak)
                            cache.edit().putString(key, json.toString()).apply()
                        }
                        scanned
                    }
                }
                val result = measurement.plan()
                currentPlan = result
                val start = output.appliedGain
                // A one-time short fade when the complete-file result arrives.
                repeat(12) { step ->
                    output.apply(start + (result.gain - start) * (step + 1) / 12)
                    delay(25)
                }
                android.util.Log.i("LoudnessNormalization", "Requested ${result.gainDb} dB; output gain=${output.appliedGain}")
                publishReady(result)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                currentPlan = null
                output.apply(1f)
                mutableStatus.value = LoudnessStatus(true, "此文件无法分析 · 保留原音量")
            }
        }
    }

    private fun publishReady(plan: NormalizationPlan) {
        val text = when {
            output.boostUnavailable -> "设备不支持放大 · 保留原音量"
            output.waitingForSession -> "等待音频输出"
            else -> String.format(Locale.ROOT, "已开启 · %+.1f dB", plan.gainDb) +
                if (plan.peakLimited) " · 受峰值限制" else ""
        }
        mutableStatus.value = LoudnessStatus(true, text)
    }

    private fun cacheKey(uri: Uri): String? {
        val identity = if (uri.scheme == "file") {
            val file = File(requireNotNull(uri.path))
            if (!file.isFile) return null
            "${file.length()}:${file.lastModified()}"
        } else {
            runCatching {
                context.contentResolver.query(uri,
                    arrayOf(OpenableColumns.SIZE, DocumentsContract.Document.COLUMN_LAST_MODIFIED),
                    null, null, null)?.use { cursor ->
                    if (!cursor.moveToFirst() || cursor.isNull(0) || cursor.isNull(1)) return@use null
                    val size = cursor.getLong(0)
                    val modified = cursor.getLong(1)
                    if (modified <= 0) null else "$size:$modified"
                }
            }.getOrNull() ?: return null
        }
        return MessageDigest.getInstance("SHA-256").digest("$uri|$identity".toByteArray())
            .joinToString("") { "%02x".format(it) }
    }

    fun release() {
        prefs.unregisterOnSharedPreferenceChangeListener(preferenceListener)
        scope.cancel()
        realtimeProcessor?.enabled = false
        currentPlan = null
        output.release()
        mutableStatus.value = LoudnessStatus(NpPrefs.loudnessEnabled(context),
            if (NpPrefs.loudnessEnabled(context)) "等待播放" else "已关闭", NpPrefs.loudnessRealtime(context))
    }

    companion object {
        private val mutableStatus = MutableStateFlow(LoudnessStatus())
        val status = mutableStatus.asStateFlow()
    }
}
