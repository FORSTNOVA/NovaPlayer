package com.novaplayer.app.ui

import android.app.PictureInPictureParams
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Color as AndroidColor
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.net.Uri
import android.util.Rational
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Brightness6
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.google.common.util.concurrent.ListenableFuture
import com.novaplayer.app.data.FramePreviewer
import com.novaplayer.app.data.RootMedia
import com.novaplayer.app.data.ParkLibrary
import com.novaplayer.app.util.toast
import com.novaplayer.app.data.NpPrefs
import com.novaplayer.app.model.MediaEntry
import com.novaplayer.app.playback.PlaybackService
import com.novaplayer.app.util.formatDuration
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

private enum class SwipeMode { NONE, BRIGHTNESS, VOLUME }

internal fun Player.togglePlayback() {
    if (playbackState == Player.STATE_ENDED) {
        seekToDefaultPosition()
        play()
    } else {
        playWhenReady = !playWhenReady
    }
}

/** Reopen the local playlists at the target on out-of-buffer seeks. stop() releases the
 * old segment loaders and timestamp adjusters while retaining the queue and playWhenReady. */
internal fun Player.seekLocal(position: Long, reload: Boolean = false) {
    val item = currentMediaItem
    val hls = item != null && ParkLibrary.isHls(Uri.parse(item.mediaId))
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
    if (entries.any { ParkLibrary.isPark(it.uri) }) {
        putExtras(Bundle().apply { putBinder(EXTRA_QUEUE, PlaybackQueue(entries)) })
    } else {
        putParcelableArrayListExtra(PlayerActivity.EXTRA_ENTRIES, ArrayList(entries))
    }
}

class PlayerActivity : ComponentActivity() {

    private var controller: MediaController? = null
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var currentIsVideo = true
    /** 是否处于画中画模式（PiP 下只显示画面，隐藏控制条） */
    var pipMode by mutableStateOf(false)
    /** 视频是否开启后台播放（退出界面后声音继续） */
    var videoBgEnabled by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
        )

        val workId = intent.getStringExtra(EXTRA_PARK_WORK)
        @Suppress("DEPRECATION")
        val entries: List<MediaEntry> = if (workId != null) {
            val work = ParkLibrary.catalog?.works?.find { it.id == workId }
            if (work == null) {
                toast("HentaiPark 会话已结束，请重新读取下载")
                finish()
                return
            }
            work.queue()
        } else if (intent.hasExtra(EXTRA_QUEUE)) {
            val queue = intent.extras?.getBinder(EXTRA_QUEUE) as? PlaybackQueue
            if (queue == null) {
                toast("播放队列已失效，请回到媒体库重新选择")
                finish()
                return
            }
            queue.entries
        } else requireNotNull(intent.getParcelableArrayListExtra(EXTRA_ENTRIES))
        val startIndex = intent.getIntExtra(EXTRA_INDEX, 0)
        val entry = entries.getOrNull(startIndex)
        currentIsVideo = entry?.isVideo ?: true
        videoBgEnabled = NpPrefs.videoBackgroundEnabled(this)

        setContent {
            NovaPlayerTheme(darkTheme = true) {
                PlayerScreen(
                    activity = this@PlayerActivity,
                    entries = entries,
                    startIndex = startIndex,
                    recordHistory = !intent.getBooleanExtra(EXTRA_TEMPORARY_MEDIA, false),
                )
            }
        }
    }

    fun finishWithPolicy() {
        finish()
    }

    fun onControllerConnected(c: MediaController) {
        controller = c
    }

    fun registerControllerFuture(future: ListenableFuture<MediaController>) {
        controllerFuture = future
    }

    fun onIsVideoChanged(video: Boolean) {
        currentIsVideo = video
    }

    override fun onDestroy() {
        // 音乐始终保留后台播放；视频若开启「后台播放」也保留（仅声音继续）
        val keepAudio = !currentlyPlayingVideo() || NpPrefs.videoBackgroundEnabled(this)
        if (!keepAudio) {
            runCatching {
                controller?.pause()
                controller?.stop()
            }
        }
        controller?.let { c -> runCatching { c.release() } }
        controller = null
        controllerFuture?.let { f -> runCatching { MediaController.releaseFuture(f) } }
        controllerFuture = null
        if (!keepAudio) {
            runCatching { stopService(Intent(this, PlaybackService::class.java)) }
        }
        super.onDestroy()
    }

    private fun currentlyPlayingVideo(): Boolean {
        val c = controller
        val item = c?.currentMediaItem
        if (item != null) {
            return item.mediaMetadata.extras?.getBoolean(
                PlaybackService.EXTRA_IS_VIDEO, true
            ) ?: true
        }
        return currentIsVideo
    }

    /** 进入画中画小窗播放（Android 8.0+） */
    fun enterPipIfPossible() {
        if (Build.VERSION.SDK_INT < 26) return
        if (!currentlyPlayingVideo()) return
        runCatching {
            enterPictureInPictureMode(
                PictureInPictureParams.Builder()
                    .setAspectRatio(Rational(16, 9))
                    .build()
            )
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // 按 Home 键时：若开启视频后台播放，自动进入画中画
        if (NpPrefs.videoBackgroundEnabled(this)) {
            enterPipIfPossible()
        }
    }

    // ---------- 亮度 / 音量控制（供手势调用） ----------

    /** 当前窗口亮度 0..1；若为系统默认则从 0.5 起调 */
    fun currentBrightnessValue(): Float {
        val b = window.attributes.screenBrightness
        return if (b < 0f) 0.5f else b.coerceIn(0.01f, 1f)
    }

    fun applyBrightness(value: Float) {
        val lp = window.attributes
        lp.screenBrightness = value.coerceIn(0.01f, 1f)
        window.attributes = lp
    }

    /** 当前媒体音量 0..1 */
    fun currentVolumeValue(): Float {
        val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return 0.5f
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        if (max <= 0) return 0.5f
        return am.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / max.toFloat()
    }

    fun applyVolume(value: Float) {
        val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        if (max <= 0) return
        val target = (value * max).toInt().coerceIn(0, max)
        am.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration,
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        pipMode = isInPictureInPictureMode
    }

    companion object {
        const val EXTRA_ENTRIES = "entries"
        const val EXTRA_PARK_WORK = "park_work"
        const val EXTRA_INDEX = "index"
        const val EXTRA_TEMPORARY_MEDIA = "temporary_media"
    }
}

@Composable
private fun PlayerScreen(
    activity: PlayerActivity,
    entries: List<MediaEntry>,
    startIndex: Int,
    recordHistory: Boolean,
) {
    val context = LocalContext.current

    var controller by remember { mutableStateOf<MediaController?>(null) }
    var title by remember {
        mutableStateOf(entries.getOrNull(startIndex)?.displayName ?: "未知媒体")
    }
    var isVideo by remember { mutableStateOf(entries.getOrNull(startIndex)?.isVideo ?: true) }
    var currentIndex by remember { mutableStateOf(startIndex.coerceIn(0, (entries.size - 1).coerceAtLeast(0))) }
    var durationMs by remember { mutableStateOf(0L) }
    var positionMs by remember { mutableStateOf(0L) }
    var isPlaying by remember { mutableStateOf(false) }
    var buffering by remember { mutableStateOf(false) }
    var showReload by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var repeatMode by remember { mutableStateOf(Player.REPEAT_MODE_OFF) }
    var shuffleEnabled by remember { mutableStateOf(false) }
    var speed by remember { mutableStateOf(1f) }
    var controlsVisible by remember { mutableStateOf(true) }
    var fullscreen by remember { mutableStateOf(false) }
    var uiTick by remember { mutableIntStateOf(0) }
    var scrubbing by remember { mutableStateOf(false) }
    var scrubMs by remember { mutableStateOf(0L) }
    var sleepEndAt by remember { mutableStateOf(NpPrefs.sleepTimerEndAt(context)) }
    var sleepRemainingMs by remember { mutableStateOf(0L) }
    var showTimerMenu by remember { mutableStateOf(false) }
    var seekSeconds by remember { mutableStateOf(NpPrefs.seekSeconds(context)) }
    // 快进/快退提示：true=快进，秒数
    var seekHint by remember { mutableStateOf<Pair<Boolean, Int>?>(null) }
    var hintTick by remember { mutableIntStateOf(0) }
    var showSeekMenu by remember { mutableStateOf(false) }
    // 亮度 / 音量滑动手势
    var swipeMode by remember { mutableStateOf(SwipeMode.NONE) }
    var lastSwipeMode by remember { mutableStateOf(SwipeMode.BRIGHTNESS) }
    var gestureValue by remember { mutableStateOf(0f) }
    var showGesture by remember { mutableStateOf(false) }
    var gestureTick by remember { mutableIntStateOf(0) }
    // 拖动进度条时的预览帧
    var previewFrame by remember { mutableStateOf<ImageBitmap?>(null) }

    val itemCount = entries.size
    val currentUri = entries.getOrNull(currentIndex)?.uri
    val parkTrack = remember(currentUri) {
        if (currentUri != null && ParkLibrary.isPark(currentUri)) {
            ParkLibrary.catalog?.tracks?.get(currentUri.pathSegments[1])
        } else null
    }
    val hasCaptions = parkTrack != null && parkTrack.subtitles.isNotEmpty()
    var subtitleIndex by remember(currentUri) { mutableIntStateOf(0) }

    // ---------- 连接后台播放服务 ----------
    DisposableEffect(Unit) {
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        activity.registerControllerFuture(future)
        val done = Runnable {
            runCatching {
                val c = future.get()
                activity.onControllerConnected(c)
                controller = c
            }
        }
        future.addListener(done, ContextCompat.getMainExecutor(context))
        onDispose {
            FramePreviewer.releaseAll()
        }
    }

    // ---------- 建立监听 ----------
    DisposableEffect(controller) {
        val c = controller
        val listener = if (c != null) {
            shuffleEnabled = c.shuffleModeEnabled
            isPlaying = c.isPlaying
            buffering = c.playbackState == Player.STATE_BUFFERING
            // MediaController 实现了 Player，因此这里注册的是 Player.Listener
            object : Player.Listener {
                override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                    shuffleEnabled = shuffleModeEnabled
                }

                override fun onIsPlayingChanged(isPlayingChanged: Boolean) {
                    isPlaying = isPlayingChanged
                    if (isPlayingChanged) errorMsg = null
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    buffering = playbackState == Player.STATE_BUFFERING
                    when (playbackState) {
                        Player.STATE_READY, Player.STATE_BUFFERING -> errorMsg = null
                    }
                }

                override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                    val index = c.currentMediaItemIndex
                    currentIndex = index
                    val entry = entries.getOrNull(index)
                    if (entry != null) {
                        title = entry.displayName
                        val video = entry.isVideo
                        isVideo = video
                        activity.onIsVideoChanged(video)
                    }
                    // 断点恢复由后台服务处理，这里仅重置进度显示
                    scrubbing = false
                    positionMs = 0L
                    if (recordHistory && reason != Player.MEDIA_ITEM_TRANSITION_REASON_SEEK && entry != null) {
                        NpPrefs.pushHistory(context, entry)
                    }
                }

                override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                    buffering = false
                    val reason = "${error.errorCodeName} · ${error.localizedMessage}"
                    val failedItem = c.currentMediaItem
                    errorMsg = if (failedItem != null && ParkLibrary.isPark(Uri.parse(failedItem.mediaId))) {
                        "HentaiPark 播放失败 · $reason。请检查下载文件是否完整并刷新作品列表。"
                    } else if (failedItem != null && RootMedia.isRoot(Uri.parse(failedItem.mediaId))) {
                        "Root 媒体播放失败 · $reason。请检查授权和文件，返回媒体库重新扫描。"
                    } else "播放失败：$reason"
                    isPlaying = false
                }
            }.also { c.addListener(it) }
        } else {
            null
        }
        onDispose {
            if (c != null && listener != null) {
                c.removeListener(listener)
            }
        }
    }

    // 发送播放列表并开始播放
    var playlistSent by remember { mutableStateOf(false) }
    LaunchedEffect(controller) {
        val c = controller ?: return@LaunchedEffect
        if (playlistSent) return@LaunchedEffect
        playlistSent = true
        val items = entries.map { entry ->
            MediaItem.Builder()
                .setMediaId(entry.uri.toString())
                .setUri(entry.uri)
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(entry.displayName)
                        .setExtras(
                            android.os.Bundle().apply {
                                putBoolean(PlaybackService.EXTRA_IS_VIDEO, entry.isVideo)
                            }
                        )
                        .build()
                )
                .build()
        }
        // 仅当目标和整个队列都一致时沿用会话，排序或筛选后的点播同步更新连播顺序。
        if (items.isNotEmpty()) {
            val sameTrack = c.currentMediaItem?.mediaId == items[currentIndex].mediaId
            val sameQueue = sameTrack && c.mediaItemCount == items.size &&
                items.indices.all { c.getMediaItemAt(it).mediaId == items[it].mediaId }
            if (sameQueue && c.playerError == null && c.playbackState != Player.STATE_IDLE) {
                positionMs = c.currentPosition
                return@LaunchedEffect
            }
            val startMs = if (sameTrack) c.currentPosition else 0L
            c.setMediaItems(items, currentIndex, startMs)
            c.shuffleModeEnabled = false
            c.repeatMode = Player.REPEAT_MODE_OFF
            c.playWhenReady = true
            c.prepare()
        }
    }

    val localHls = currentUri != null && ParkLibrary.isHls(currentUri)
    LaunchedEffect(currentUri, buffering, errorMsg, uiTick) {
        showReload = false
        if (localHls && buffering) {
            delay(5_000)
            showReload = true
        }
    }

    // ---------- 进度轮询 ----------
    LaunchedEffect(isPlaying, currentUri) {
        while (isPlaying) {
            val c = controller
            if (c != null && !scrubbing) {
                positionMs = c.currentPosition.coerceAtLeast(0L)
                val d = c.duration
                if (d > 0L) durationMs = d
            }
            delay(if (hasCaptions) 100 else 500)
        }
    }

    // 初始化时长（READY 前没有 duration）
    LaunchedEffect(controller) {
        while (true) {
            val c = controller ?: break
            if (errorMsg != null) break
            val d = c.duration
            if (d > 0L) {
                durationMs = d
                break
            }
            if (c.playbackState == Player.STATE_ENDED) break
            if (c.playbackState == Player.STATE_IDLE) delay(300) else delay(700)
        }
    }

    // ---------- 定时关闭倒计时 ----------
    LaunchedEffect(sleepEndAt) {
        if (sleepEndAt <= 0L) {
            sleepRemainingMs = 0L
            return@LaunchedEffect
        }
        while (sleepEndAt > 0L) {
            val left = sleepEndAt - System.currentTimeMillis()
            if (left <= 0L) {
                // 由 PlaybackService 负责到期暂停并清除计时，避免界面先清除导致服务漏停。
                sleepEndAt = 0L
                sleepRemainingMs = 0L
                break
            }
            sleepRemainingMs = left
            delay(1000)
        }
    }

    // ---------- 快进 / 快退提示自动消失 ----------
    LaunchedEffect(hintTick) {
        if (seekHint != null) {
            delay(900)
            seekHint = null
        }
    }

    // ---------- 亮度 / 音量指示自动隐藏 ----------
    LaunchedEffect(gestureTick) {
        if (!showGesture) return@LaunchedEffect
        if (swipeMode == SwipeMode.NONE) {
            delay(800)
            showGesture = false
        }
    }

    // ---------- 拖动进度条时的预览帧（仅视频） ----------
    // key 每 300ms 一档：滑动时只保留最新一次解码请求，避免堆积
    LaunchedEffect(if (scrubbing) scrubMs / 300 else -1L, isVideo) {
        if (!scrubbing || !isVideo || parkTrack?.file?.endsWith(".m3u8") == true) {
            previewFrame = null
            return@LaunchedEffect
        }
        val uri = entries.getOrNull(currentIndex)?.uri
        if (uri == null || durationMs <= 0) return@LaunchedEffect
        val bmp = FramePreviewer.frame(context, uri, scrubMs, durationMs)
        previewFrame = bmp?.asImageBitmap()
    }

    // ---------- 控制条自动隐藏 ----------
    LaunchedEffect(isPlaying, isVideo, controlsVisible, scrubbing, uiTick) {
        if (isPlaying && isVideo && controlsVisible && !scrubbing) {
            delay(3500)
            controlsVisible = false
        }
    }

    // ---------- 全屏/横屏 ----------
    DisposableEffect(fullscreen) {
        val window = activity.window
        val insetsController = WindowInsetsControllerCompat(window, window.decorView)
        if (fullscreen) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            insetsController.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            insetsController.hide(WindowInsetsCompat.Type.systemBars())
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            insetsController.show(WindowInsetsCompat.Type.systemBars())
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
        onDispose {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    // 返回键策略：先退全屏，再退出页面
    BackHandler(enabled = true) {
        if (fullscreen) {
            fullscreen = false
        } else {
            activity.finishWithPolicy()
        }
    }

    fun togglePlay() {
        val c = controller ?: return
        c.togglePlayback()
        controlsVisible = true
        uiTick++
    }

    fun setSleep(minutes: Int) {
        val end = if (minutes <= 0) 0L else System.currentTimeMillis() + minutes * 60_000L
        if (end <= 0L) NpPrefs.clearSleepTimer(context) else NpPrefs.setSleepTimer(context, end)
        sleepEndAt = end
        uiTick++
    }

    /** 快进 / 快退（正数快进，负数快退，单位秒） */
    fun seekBy(seconds: Int) {
        val c = controller ?: return
        val duration = c.duration
        val raw = c.currentPosition + seconds * 1000L
        val target = if (duration > 0) raw.coerceIn(0L, duration) else raw.coerceAtLeast(0L)
        c.seekLocal(target)
        positionMs = target
        seekHint = (seconds >= 0) to kotlin.math.abs(seconds)
        hintTick++
        controlsVisible = true
        uiTick++
    }

    fun applySeekSeconds(seconds: Int) {
        NpPrefs.setSeekSeconds(context, seconds)
        seekSeconds = seconds
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(if (isVideo) Color.Black else Color.Transparent)
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = {
                        controlsVisible = !controlsVisible
                        uiTick++
                    },
                    onDoubleTap = { offset ->
                        // 左侧 30% 快退、右侧 30% 快进、中间播放/暂停
                        val width = size.width
                        when {
                            offset.x < width * 0.3f -> seekBy(-seekSeconds)
                            offset.x > width * 0.7f -> seekBy(seekSeconds)
                            else -> togglePlay()
                        }
                    },
                )
            }
            // 左侧上下滑调亮度，右侧上下滑调音量
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragStart = { offset ->
                        val mode = if (offset.x < size.width * 0.5f) {
                            SwipeMode.BRIGHTNESS
                        } else {
                            SwipeMode.VOLUME
                        }
                        swipeMode = mode
                        lastSwipeMode = mode
                        gestureValue = if (mode == SwipeMode.BRIGHTNESS) {
                            activity.currentBrightnessValue()
                        } else {
                            activity.currentVolumeValue()
                        }
                        showGesture = true
                        gestureTick++
                    },
                    onVerticalDrag = { _, dragAmount ->
                        // 向上滑动为增加（dragAmount 向上为负）
                        val delta = -dragAmount / (size.height * 0.6f)
                        gestureValue = (gestureValue + delta).coerceIn(0f, 1f)
                        when (swipeMode) {
                            SwipeMode.BRIGHTNESS -> activity.applyBrightness(gestureValue)
                            SwipeMode.VOLUME -> activity.applyVolume(gestureValue)
                            SwipeMode.NONE -> Unit
                        }
                    },
                    onDragEnd = {
                        swipeMode = SwipeMode.NONE
                        gestureTick++
                    },
                )
            },
    ) {
        // ---------- 视频画面 / 音频视觉 ----------
        if (isVideo) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        useController = false
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                        setShutterBackgroundColor(AndroidColor.BLACK)
                    }
                },
                update = { view ->
                    view.player = controller
                },
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            AudioVisual()
        }

        if (hasCaptions && subtitleIndex >= 0) {
            CaptionOverlay(parkTrack.subtitles[subtitleIndex], positionMs, isVideo, controlsVisible)
        }

        // 快进 / 快退提示
        seekHint?.let { (forward, seconds) ->
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color(0xB3000000))
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        if (forward) Icons.Filled.FastForward else Icons.Filled.FastRewind,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(26.dp),
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        "${if (forward) "+" else "-"}$seconds 秒",
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }

        // 亮度 / 音量手势指示
        if (showGesture) {
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color(0xB3000000))
                    .padding(horizontal = 22.dp, vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    if (lastSwipeMode == SwipeMode.BRIGHTNESS) Icons.Filled.Brightness6
                    else Icons.Filled.VolumeUp,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(28.dp),
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    (if (lastSwipeMode == SwipeMode.BRIGHTNESS) "亮度 " else "音量 ") +
                        "${(gestureValue * 100).toInt()}%",
                    color = Color.White,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        fun reloadHere() {
            val c = requireNotNull(controller)
            showReload = false
            uiTick++
            c.seekLocal(c.currentPosition, reload = true)
        }

        // 缓冲指示
        if (buffering) {
            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(modifier = Modifier.size(54.dp), color = Color.White)
                if (showReload) {
                    TextButton(onClick = ::reloadHere, modifier = Modifier.background(Color(0xB3000000))) {
                        Text("从当前位置重新加载分片", color = Color.White)
                    }
                }
            }
        }

        // 错误提示
        errorMsg?.let { msg ->
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xB3000000))
                    .padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(msg, color = Color.White)
                Spacer(Modifier.height(12.dp))
                if (localHls) TextButton(onClick = ::reloadHere) { Text("从当前位置重新加载分片") }
                TextButton(onClick = { activity.finishWithPolicy() }) {
                    Text("返回列表")
                }
            }
        }

        // ---------- 顶部栏 ----------
        AnimatedVisibility(
            visible = controlsVisible && !activity.pipMode,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 10.dp, vertical = 6.dp)
                    .then(if (isVideo) Modifier.frost(30.dp) else Modifier.glass(30.dp)),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "返回",
                        tint = Color.White,
                        modifier = Modifier
                            .size(46.dp)
                            .clip(CircleShape)
                            .clickable(interactionSource = remember { MutableInteractionSource() },
                                indication = null) { activity.finishWithPolicy() }
                            .padding(11.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            title,
                            color = Color.White,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (itemCount > 1) {
                            Text(
                                "${currentIndex + 1} / $itemCount  ·  ${
                                    if (isVideo) "视频" else "音乐"
                                }",
                                color = Color(0xCCFFFFFF),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                    if (hasCaptions) {
                        CaptionMenu(parkTrack.subtitles, subtitleIndex) { subtitleIndex = it }
                    }
                    // 快进 / 快退秒数设置
                    Box {
                        Icon(
                            Icons.Filled.FastForward,
                            contentDescription = "快进秒数",
                            tint = Color.White,
                            modifier = Modifier
                                .size(46.dp)
                                .clip(CircleShape)
                                .clickable { showSeekMenu = true }
                                .padding(11.dp),
                        )
                        DropdownMenu(
                            expanded = showSeekMenu,
                            onDismissRequest = { showSeekMenu = false },
                        ) {
                            listOf(5, 10, 15, 20, 30).forEach { seconds ->
                                DropdownMenuItem(
                                    text = { Text("${seconds} 秒") },
                                    onClick = {
                                        showSeekMenu = false
                                        applySeekSeconds(seconds)
                                    },
                                )
                            }
                        }
                    }
                    // 定时关闭
                    Box {
                        Icon(
                            Icons.Filled.Timer,
                            contentDescription = "定时关闭",
                            tint = if (sleepEndAt > 0L) MaterialTheme.colorScheme.primary else Color.White,
                            modifier = Modifier
                                .size(46.dp)
                                .clip(CircleShape)
                                .clickable { showTimerMenu = true }
                                .padding(11.dp),
                        )
                        DropdownMenu(
                            expanded = showTimerMenu,
                            onDismissRequest = { showTimerMenu = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text("不定时") },
                                onClick = { showTimerMenu = false; setSleep(0) },
                            )
                            listOf(15, 30, 45, 60, 90).forEach { minutes ->
                                DropdownMenuItem(
                                    text = { Text("$minutes 分钟后停止") },
                                    onClick = { showTimerMenu = false; setSleep(minutes) },
                                )
                            }
                        }
                    }
                    if (isVideo) {
                        Icon(
                            if (fullscreen) Icons.Filled.FullscreenExit else Icons.Filled.Fullscreen,
                            contentDescription = if (fullscreen) "退出全屏" else "全屏",
                            tint = Color.White,
                            modifier = Modifier
                                .size(46.dp)
                                .clip(CircleShape)
                                .clickable { fullscreen = !fullscreen }
                                .padding(12.dp),
                        )
                    }
                }
            }
        }

        // ---------- 进度拖动预览（YouTube 风格，跟随手指位置） ----------
        if (scrubbing && isVideo && parkTrack?.file?.endsWith(".m3u8") != true) {
            val configuration = LocalConfiguration.current
            val density = LocalDensity.current
            val screenWidthPx = with(density) { configuration.screenWidthDp.dp.toPx() }
            val previewWidth = 168.dp
            val previewWidthPx = with(density) { previewWidth.toPx() }
            val progress = if (durationMs > 0) {
                (scrubMs.coerceAtLeast(0).toFloat() / durationMs).coerceIn(0f, 1f)
            } else {
                0f
            }
            val maxX = (screenWidthPx - previewWidthPx).coerceAtLeast(0f)
            val offsetX = (progress * screenWidthPx - previewWidthPx / 2).coerceIn(0f, maxX)
            val offsetY = with(density) { (-170).dp.toPx() }
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .offset { IntOffset(offsetX.roundToInt(), offsetY.roundToInt()) }
                    .width(previewWidth),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(previewWidth * 9 / 16)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFF1A1A1A)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (previewFrame != null) {
                        Image(
                            bitmap = previewFrame!!,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        CircularProgressIndicator(
                            modifier = Modifier.size(24.dp),
                            color = Color.White,
                            strokeWidth = 2.dp,
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    formatDuration(scrubMs),
                    color = Color.White,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        // ---------- 底部控制 ----------
        AnimatedVisibility(
            visible = controlsVisible && !activity.pipMode,
            enter = fadeIn() + slideInVertically { it },
            exit = fadeOut() + slideOutVertically { it },
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            BottomControls(
                isPlaying = isPlaying,
                positionMs = positionMs,
                durationMs = durationMs,
                scrubbing = scrubbing,
                scrubMs = scrubMs,
                repeatMode = repeatMode,
                shuffleEnabled = shuffleEnabled,
                speed = speed,
                hasMultipleItems = itemCount > 1,
                sleepRemainingMs = sleepRemainingMs,
                isVideo = isVideo,
                videoBgEnabled = activity.videoBgEnabled,
                onToggleVideoBg = {
                    val next = !activity.videoBgEnabled
                    NpPrefs.setVideoBackgroundEnabled(context, next)
                    activity.videoBgEnabled = next
                    uiTick++
                },
                onPipClick = { activity.enterPipIfPossible() },
                onPlayPause = { togglePlay() },
                onNext = {
                    controller?.seekToNextMediaItem()
                    uiTick++
                },
                onPrev = {
                    val c = controller
                    if (c != null) {
                        if (c.hasPreviousMediaItem() || c.currentPosition > 3000) {
                            c.seekToPreviousMediaItem()
                        } else {
                            c.seekLocal(0L)
                        }
                        uiTick++
                    }
                },
                onRepeatClick = {
                    val c = controller
                    if (c != null) {
                        val next = when (c.repeatMode) {
                            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ONE
                            Player.REPEAT_MODE_ONE -> Player.REPEAT_MODE_ALL
                            else -> Player.REPEAT_MODE_OFF
                        }
                        c.repeatMode = next
                        repeatMode = next
                        uiTick++
                    }
                },
                onShuffleClick = {
                    val c = controller
                    if (c != null) {
                        c.shuffleModeEnabled = !c.shuffleModeEnabled
                        shuffleEnabled = c.shuffleModeEnabled
                        uiTick++
                    }
                },
                onSpeedClick = {
                    val c = controller
                    if (c != null) {
                        val speeds = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
                        val current = speeds.indexOfFirst { kotlin.math.abs(it - speed) < 0.01f }
                        val nextSpeed = speeds[(current + 1) % speeds.size]
                        c.setPlaybackSpeed(nextSpeed)
                        speed = nextSpeed
                        uiTick++
                    }
                },
                onScrubMove = { ms ->
                    scrubbing = true
                    scrubMs = ms
                },
                onScrubEnd = {
                    // 点按可能在同一帧内完成，松手时直接读取本次手势写入的位置。
                    if (scrubbing) {
                        scrubbing = false
                        positionMs = scrubMs
                        controller?.seekLocal(scrubMs)
                        uiTick++
                    }
                },
            )
        }
    }
}

@Composable
private fun AudioVisual() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(bottom = 96.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(224.dp)
                .glass(112.dp)
                .padding(10.dp)
                .drawBehind {
                    val ink = Color(0xFF102039)
                    val teal = Color(0xFF609FAF)
                    val violet = Color(0xFF686399)
                    drawCircle(Brush.sweepGradient(listOf(
                        ink, teal, ink, violet, ink, teal, ink, violet, ink
                    )))
                    repeat(18) { groove ->
                        drawCircle(Color.White.copy(.14f), size.minDimension * (.22f + groove * .015f),
                            style = Stroke(.65.dp.toPx()))
                    }
                }
                .padding(60.dp)
                .frost(42.dp),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Filled.MusicNote,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(40.dp),
            )
        }
    }
}

@Composable
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
private fun BottomControls(
    isPlaying: Boolean,
    positionMs: Long,
    durationMs: Long,
    scrubbing: Boolean,
    scrubMs: Long,
    repeatMode: Int,
    shuffleEnabled: Boolean,
    speed: Float,
    hasMultipleItems: Boolean,
    sleepRemainingMs: Long,
    isVideo: Boolean,
    videoBgEnabled: Boolean,
    onToggleVideoBg: () -> Unit,
    onPipClick: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrev: () -> Unit,
    onRepeatClick: () -> Unit,
    onShuffleClick: () -> Unit,
    onSpeedClick: () -> Unit,
    onScrubMove: (Long) -> Unit,
    onScrubEnd: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .then(if (isVideo) Modifier.frost(32.dp) else Modifier.glass(32.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        val duration = if (durationMs > 0) durationMs.toFloat() else 0f
        val shownMs = if (scrubbing) scrubMs.coerceAtLeast(0) else positionMs.coerceAtLeast(0)
        val sliderValue = if (duration > 0) (shownMs / duration).coerceIn(0f, 1f) else 0f

        Slider(
            value = sliderValue,
            onValueChange = { v -> onScrubMove((v * duration).toLong()) },
            onValueChangeFinished = onScrubEnd,
            enabled = duration > 0,
            modifier = Modifier
                .fillMaxWidth()
                .height(28.dp),
            colors = SliderDefaults.colors(
                thumbColor = Color.White,
                activeTrackColor = MaterialTheme.colorScheme.primary,
                inactiveTrackColor = Color.White.copy(alpha = 0.25f),
            ),
            thumb = {
                Box(Modifier.size(12.dp).clip(CircleShape).background(Color.White))
            },
            track = {
                Box(
                    Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp))
                        .background(Color.White.copy(alpha = 0.25f))
                ) {
                    Box(
                        Modifier.fillMaxWidth(sliderValue).height(4.dp)
                            .background(MaterialTheme.colorScheme.primary)
                    )
                }
            },
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                formatDuration(shownMs),
                color = Color(0xCCFFFFFF),
                style = MaterialTheme.typography.bodySmall,
            )
            if (sleepRemainingMs > 0L) {
                Text(
                    "定时关闭 " + formatDuration(sleepRemainingMs),
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Text(
                if (duration > 0) "-" + formatDuration((duration - shownMs).toLong())
                else formatDuration(durationMs),
                color = Color(0xCCFFFFFF),
                style = MaterialTheme.typography.bodySmall,
            )
        }

        Spacer(Modifier.height(4.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 随机
            ControlButton(
                icon = { tint ->
                    Icon(
                        Icons.Filled.Shuffle,
                        contentDescription = "随机播放",
                        tint = if (shuffleEnabled) MaterialTheme.colorScheme.primary else tint,
                    )
                },
                enabled = hasMultipleItems,
                onClick = onShuffleClick,
            )
            Spacer(Modifier.weight(1f))

            // 上一首
            ControlButton(
                icon = { tint -> Icon(Icons.Filled.SkipPrevious, null, tint = tint) },
                enabled = hasMultipleItems,
                onClick = onPrev,
            )
            Spacer(Modifier.weight(1f))

            // 播放/暂停 主按钮
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary)
                    .clickable(onClick = onPlayPause),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = if (isPlaying) "暂停" else "播放",
                    tint = Color.Black,
                    modifier = Modifier.size(34.dp),
                )
            }
            Spacer(Modifier.weight(1f))

            // 下一首
            ControlButton(
                icon = { tint -> Icon(Icons.Filled.SkipNext, null, tint = tint) },
                enabled = hasMultipleItems,
                onClick = onNext,
            )
            Spacer(Modifier.weight(1f))

            // 倍速
            ControlButton(
                icon = {},
                enabled = true,
                onClick = onSpeedClick,
            ) {
                Text(
                    speedLabel(speed),
                    color = if (speed != 1f) MaterialTheme.colorScheme.primary else Color.White,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        Box(Modifier.align(Alignment.CenterHorizontally)) { LoudnessControl() }

        // 循环模式行（单曲/列表）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            val repeatLabel = when (repeatMode) {
                Player.REPEAT_MODE_ONE -> "单曲循环"
                Player.REPEAT_MODE_ALL -> "列表循环"
                else -> "顺序播放"
            }
            ControlButton(
                icon = { tint ->
                    Icon(
                        if (repeatMode == Player.REPEAT_MODE_ONE) Icons.Filled.RepeatOne
                        else Icons.Filled.Repeat,
                        contentDescription = repeatLabel,
                        tint = if (repeatMode != Player.REPEAT_MODE_OFF)
                            MaterialTheme.colorScheme.primary else tint,
                    )
                },
                enabled = true,
                onClick = onRepeatClick,
            )
            Spacer(Modifier.width(4.dp))
            Text(
                repeatLabel,
                color = if (repeatMode != Player.REPEAT_MODE_OFF)
                    MaterialTheme.colorScheme.primary else Color(0xAAFFFFFF),
                style = MaterialTheme.typography.labelMedium,
            )
            if (isVideo) {
                Spacer(Modifier.weight(1f))
                ControlButton(
                    icon = { tint ->
                        Icon(
                            Icons.Filled.PictureInPictureAlt,
                            contentDescription = "画中画",
                            tint = tint,
                        )
                    },
                    enabled = true,
                    onClick = onPipClick,
                )
            }
        }
        if (isVideo) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    "后台播放",
                    color = Color(0xCCFFFFFF),
                    style = MaterialTheme.typography.labelMedium,
                )
                Switch(
                    checked = videoBgEnabled,
                    onCheckedChange = { onToggleVideoBg() },
                )
            }
        }
        Spacer(Modifier.height(2.dp))
    }
}

private fun speedLabel(speed: Float): String {
    val v = kotlin.math.round(speed * 100) / 100f
    return if (v == 1f) "1.0x" else "${v}x"
}

@Composable
private fun ControlButton(
    enabled: Boolean = true,
    icon: @Composable (Color) -> Unit,
    onClick: () -> Unit,
    customContent: (@Composable () -> Unit)? = null,
) {
    val color = if (enabled) Color.White else Color(0x66FFFFFF)
    Box(
        modifier = Modifier
            .size(52.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled) { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        if (customContent != null) {
            customContent()
        } else {
            icon(color)
        }
    }
}
