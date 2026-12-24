package com.novaplayer.app.playback

import android.app.PendingIntent
import android.content.Intent
import android.os.Handler
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.novaplayer.app.R
import com.novaplayer.app.data.NpPrefs
import com.novaplayer.app.ui.MainActivity

/**
 * 后台播放服务：持有 ExoPlayer 与 MediaSession，
 * 支持锁屏 / 通知栏控制、自动连播、断点续播与后台音频播放。
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PlaybackService : MediaSessionService() {

    private var session: MediaSession? = null
    private var player: ExoPlayer? = null
    private var loudness: LoudnessNormalization? = null
    private val realtimeProcessor = RealtimeGainAudioProcessor()

    private var currentMediaId: String? = null
    private var currentIsVideo = false
    private var pendingResume = false
    private var pendingHistory: MediaItem? = null

    private val mainHandler = Handler(Looper.getMainLooper())
    private val saveTick = object : Runnable {
        override fun run() {
            val p = player ?: return
            val id = currentMediaId ?: return
            if (p.isPlaying && p.playbackState == Player.STATE_READY) {
                NpPrefs.savePosition(this@PlaybackService, id, p.currentPosition)
                mainHandler.postDelayed(this, 5000L)
            }
        }
    }

    /** 定时关闭：每 5 秒检查一次是否到达设定的结束时间 */
    private val sleepTick = object : Runnable {
        override fun run() {
            val endAt = NpPrefs.sleepTimerEndAt(this@PlaybackService)
            if (endAt > 0 && System.currentTimeMillis() >= endAt) {
                NpPrefs.clearSleepTimer(this@PlaybackService)
                player?.pause()
            }
            mainHandler.postDelayed(this, 5000L)
        }
    }

    private val playerListener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            // 清理断开来源会改变队列指针。只有真正开始播放后才记入历史。
            val item = pendingHistory
            if (player.isPlaying && item != null) {
                NpPrefs.pushHistory(this@PlaybackService, item.toEntry())
                pendingHistory = null
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            mainHandler.removeCallbacks(saveTick)
            if (isPlaying) {
                mainHandler.postDelayed(saveTick, 5000L)
            } else {
                // 暂停时立即落盘进度
                val p = player ?: return
                val id = currentMediaId ?: return
                if (p.currentPosition > 0 && p.playbackState != Player.STATE_ENDED && p.currentMediaItem?.mediaId == id) {
                    NpPrefs.savePosition(this@PlaybackService, id, p.currentPosition)
                }
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            when (playbackState) {
                Player.STATE_READY -> {
                    if (pendingResume) {
                        pendingResume = false
                        maybeResume()
                    }
                }
                Player.STATE_ENDED -> {
                    currentMediaId?.let { NpPrefs.clearPosition(this@PlaybackService, it) }
                }
                Player.STATE_BUFFERING, Player.STATE_IDLE -> Unit
            }
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int,
        ) {
            // 切换回调时 player.currentPosition 已属于新条目。
            val previous = oldPosition.mediaItem?.mediaId
            val next = newPosition.mediaItem?.mediaId
            if (previous != null && previous != next) {
                if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION) {
                    NpPrefs.clearPosition(this@PlaybackService, previous)
                } else if (oldPosition.positionMs > 0) {
                    NpPrefs.savePosition(this@PlaybackService, previous, oldPosition.positionMs)
                }
            } else if (next != null && reason == Player.DISCONTINUITY_REASON_SEEK) {
                NpPrefs.savePosition(this@PlaybackService, next, newPosition.positionMs)
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            pendingResume = false
            pendingHistory = mediaItem?.takeIf { it.recordsHistory }
            if (mediaItem == null) {
                currentMediaId = null
                loudness?.refresh()
                return
            }
            currentMediaId = mediaItem.mediaId
            loudness?.refresh()
            currentIsVideo = requireNotNull(mediaItem.mediaMetadata.extras).getBoolean(EXTRA_IS_VIDEO)
            val p = requireNotNull(player)
            if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT && p.currentPosition == 0L) {
                if (p.playbackState == Player.STATE_READY) maybeResume() else pendingResume = true
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        val exoPlayer = ExoPlayer.Builder(this, NormalizationRenderersFactory(this, realtimeProcessor), LibrarySources(this))
            .setStuckBufferingDetectionTimeoutMs(20_000)
            .build().apply {
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .build(),
                /* handleAudioFocus = */ true,
            )
            addListener(playerListener)
        }
        player = exoPlayer
        loudness = LoudnessNormalization(this, exoPlayer, realtimeProcessor)
        session = MediaSession.Builder(this, exoPlayer)
            .setSessionActivity(
                PendingIntent.getActivity(
                    this,
                    0,
                    Intent(this, MainActivity::class.java),
                    PendingIntent.FLAG_IMMUTABLE,
                )
            )
            .build()

        setMediaNotificationProvider(
            DefaultMediaNotificationProvider(this).apply {
                setSmallIcon(R.drawable.ic_notification)
            }
        )
        // 启动定时关闭轮询
        mainHandler.post(sleepTick)
    }

    private fun maybeResume() {
        val p = player ?: return
        val id = currentMediaId ?: return
        val position = NpPrefs.loadPosition(this, id)
        if (position <= 0) return
        val duration = p.duration
        if (duration <= 0) return
        // 已接近结尾就不续播
        if (duration - position < 15_000) {
            NpPrefs.clearPosition(this, id)
            return
        }
        p.seekTo(position)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? =
        session

    override fun onTaskRemoved(rootIntent: Intent?) {
        // 后台播放音频时保留前台服务；视频则停止播放并关闭
        val p = player
        val keep = p != null && p.isPlaying && !currentIsVideo
        if (!keep) {
            p?.stop()
            stopSelf()
        }
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        loudness?.release()
        loudness = null
        player?.let { p ->
            val id = currentMediaId
            if (id != null && p.currentPosition > 0 && p.playbackState != Player.STATE_ENDED) {
                NpPrefs.savePosition(this, id, p.currentPosition)
            }
            p.removeListener(playerListener)
        }
        session?.release()
        session = null
        player?.release()
        player = null
        super.onDestroy()
    }

    companion object {
        const val EXTRA_IS_VIDEO = "isVideo"
        const val EXTRA_HISTORY = "history"
    }
}
