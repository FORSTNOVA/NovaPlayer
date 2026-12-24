package com.novaplayer.app.ui

import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color as AndroidColor
import android.graphics.Rect
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.core.net.toUri
import androidx.media3.common.Player
import com.novaplayer.app.data.FramePreviewer
import com.novaplayer.app.data.NpPrefs
import com.novaplayer.app.data.ParkLibrary
import com.novaplayer.app.model.MediaEntry
import com.novaplayer.app.playback.PlaybackService
import com.novaplayer.app.playback.toEntry
import com.novaplayer.app.util.toast
import kotlin.math.roundToInt

internal fun Player.togglePlayback() {
    when {
        playbackState == Player.STATE_ENDED -> {
            seekToDefaultPosition()
            play()
        }
        playWhenReady -> pause()
        else -> play()
    }
}

/** Reopen the local playlists at the target on out-of-buffer seeks. stop() releases the
 * old segment loaders and timestamp adjusters while retaining the queue and playWhenReady. */
internal fun Player.seekLocal(position: Long, reload: Boolean = false) {
    val item = currentMediaItem
    val hls = item != null && ParkLibrary.isHls(item.mediaId.toUri())
    val rebuild = hls && (reload || playbackState == Player.STATE_BUFFERING ||
        position < currentPosition || position >= bufferedPosition)
    if (rebuild) stop()
    seekTo(position)
    if (rebuild) prepare()
}

// A large mixed library can exceed Android's Intent transaction limit. Both activities
// live in this process, so only a local binder reference needs to cross the activity manager.
private class PlaybackQueue(val entries: List<MediaEntry>) : android.os.Binder()
private const val EXTRA_QUEUE = "playback_queue"

internal fun Intent.putPlaybackQueue(entries: List<MediaEntry>) {
    putExtras(Bundle().apply { putBinder(EXTRA_QUEUE, PlaybackQueue(entries)) })
}

class PlayerActivity : ComponentActivity() {
    private var connected: Player? = null
    private class PlaybackRequest(val entries: List<MediaEntry>, val index: Int, val temporary: Boolean)
    private var request by mutableStateOf<PlaybackRequest?>(null)
    val pipMode get() = showingPip
    var background by mutableStateOf(false)
        private set
    var videoRect by mutableStateOf<Rect?>(null)
    private val supportsPip by lazy { packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
        )
        readRequest(intent)
        if (isFinishing) return
        background = NpPrefs.videoBackgroundEnabled(this)
        setContent {
            NovaPlayerTheme(darkTheme = true) {
                Surface(Modifier.fillMaxSize()) {
                    val link = rememberSession()
                    val playback = request
                    val player = link.player
                    val failure = link.error
                    when {
                        failure != null -> EmptyState(Icons.Default.ErrorOutline, "无法开始播放", failure) {
                            PrimaryAction(Icons.Default.Refresh, "重试", link::retry)
                            TextButton(onClick = { finish() }) { Text("返回") }
                        }
                        player == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                        else -> key(player, playback) {
                            val state = remember { PlaybackUi(this@PlayerActivity, player) }
                            DisposableEffect(state) {
                                connected = player
                                if (playback != null) state.start(playback.entries, playback.index, playback.temporary)
                                state.attach()
                                onDispose {
                                    state.detach()
                                    connected = null
                                    FramePreviewer.releaseAll()
                                }
                            }
                            if (state.current != null) PlayerScreen(state)
                            else if (state.ready) EmptyState(Icons.Default.Queue, "播放队列已结束", "请返回媒体库选择内容。") {
                                TextButton(onClick = { finish() }) { Text("返回") }
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readRequest(intent)
    }

    private fun readRequest(intent: Intent) {
        if (intent.getBooleanExtra(EXTRA_SESSION, false)) {
            request = null
            return
        }
        val temporary = intent.getBooleanExtra(EXTRA_TEMPORARY_MEDIA, false)
        @Suppress("DEPRECATION")
        val entries = if (temporary) intent.getParcelableArrayListExtra<MediaEntry>(EXTRA_ENTRIES)
            else (intent.extras?.getBinder(EXTRA_QUEUE) as? PlaybackQueue)?.entries
        val index = intent.getIntExtra(EXTRA_INDEX, 0)
        if (entries == null || index !in entries.indices) {
            toast("播放队列已失效，请回到媒体库重新选择")
            finish()
            return
        }
        request = PlaybackRequest(entries, index, temporary)
    }

    fun setBackgroundPlayback(enabled: Boolean) {
        NpPrefs.setVideoBackgroundEnabled(this, enabled)
        background = enabled
    }

    override fun onStop() {
        val player = connected
        if (player != null && player.currentMediaItem?.toEntry()?.isVideo == true &&
            !background && !isChangingConfigurations) {
            player.pause()
            if (isFinishing || isInPictureInPictureMode) {
                player.stop()
                player.clearMediaItems()
                stopService(Intent(this, PlaybackService::class.java))
            }
        }
        super.onStop()
    }

    private fun pipParams(auto: Boolean): PictureInPictureParams {
        val builder = PictureInPictureParams.Builder()
        videoRect?.let { area ->
            val aspect = (area.width().toFloat() / area.height()).coerceIn(.42f, 2.38f)
            builder.setAspectRatio(Rational((aspect * 1000).roundToInt(), 1000))
            builder.setSourceRectHint(area)
        }
        if (Build.VERSION.SDK_INT >= 31) builder.setAutoEnterEnabled(auto)
        return builder.build()
    }

    fun updatePip(playingVideo: Boolean) {
        if (supportsPip && !pipMode) setPictureInPictureParams(pipParams(background && playingVideo))
    }

    fun enterMiniWindow() {
        if (!supportsPip) {
            toast("当前设备不支持画中画")
            return
        }
        try {
            val params = pipParams(background && connected?.isPlaying == true)
            if (!enterPictureInPictureMode(params)) toast("未能进入画中画，请检查系统授权")
        } catch (e: IllegalStateException) {
            toast("当前窗口无法进入画中画 · ${e.message}")
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT < 31 && background && connected?.isPlaying == true &&
            connected?.currentMediaItem?.toEntry()?.isVideo == true) enterMiniWindow()
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        showingPip = isInPictureInPictureMode
    }

    override fun onDestroy() {
        showingPip = false
        super.onDestroy()
    }

    fun brightness(): Float {
        val value = window.attributes.screenBrightness
        return if (value >= 0f) value else Settings.System.getInt(
            contentResolver, Settings.System.SCREEN_BRIGHTNESS
        ) / 255f
    }

    fun setBrightness(value: Float) {
        window.attributes = window.attributes.apply { screenBrightness = value.coerceIn(.01f, 1f) }
    }

    private val audio by lazy { getSystemService(Context.AUDIO_SERVICE) as AudioManager }

    fun volume(): Float = audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() /
        audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)

    fun setVolume(value: Float) {
        val target = (value * audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)).roundToInt()
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
    }

    companion object {
        var showingPip by mutableStateOf(false)
            private set
        const val EXTRA_ENTRIES = "entries"
        const val EXTRA_SESSION = "active_session"
        const val EXTRA_INDEX = "index"
        const val EXTRA_TEMPORARY_MEDIA = "temporary_media"
    }
}
