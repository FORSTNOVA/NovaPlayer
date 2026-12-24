package com.novaplayer.app.ui

import androidx.compose.runtime.*
import androidx.media3.common.Player
import com.novaplayer.app.data.NpPrefs
import com.novaplayer.app.data.ParkLibrary
import com.novaplayer.app.data.RootMedia
import com.novaplayer.app.model.MediaEntry
import com.novaplayer.app.playback.recordInHistory
import com.novaplayer.app.playback.recordsHistory
import com.novaplayer.app.playback.sessionItem
import com.novaplayer.app.playback.toEntry

internal enum class Panel { TOOLS, QUEUE, SPEED, TIMER, SKIP, LOUDNESS, CAPTIONS, GESTURES }

/** 控制层只读取 Media3 的实际状态。队列、进度和后台续播由播放服务持有。 */
@Stable
internal class PlaybackUi(val activity: PlayerActivity, val player: Player) : Player.Listener {
    var ready by mutableStateOf(false)
        private set
    var queue by mutableStateOf<List<MediaEntry>>(emptyList())
        private set
    var index by mutableIntStateOf(0)
        private set
    val current get() = if (queue.isEmpty()) null else queue[index]
    val entry get() = queue[index]
    var duration by mutableLongStateOf(0L)
        private set
    var position by mutableLongStateOf(0L)
        private set
    var target by mutableStateOf<Long?>(null)
    val displayed get() = target ?: position
    var buffering by mutableStateOf(false)
        private set
    var playing by mutableStateOf(false)
        private set
    var ended by mutableStateOf(false)
        private set
    var seekable by mutableStateOf(false)
        private set
    var previous by mutableStateOf(false)
        private set
    var next by mutableStateOf(false)
        private set
    var repeat by mutableIntStateOf(Player.REPEAT_MODE_OFF)
        private set
    var shuffle by mutableStateOf(false)
        private set
    var speed by mutableFloatStateOf(1f)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var controls by mutableStateOf(true)
    var fullscreen by mutableStateOf(false)
    var interaction by mutableIntStateOf(0)
    var panel by mutableStateOf<Panel?>(null)
    var skipSeconds by mutableIntStateOf(NpPrefs.seekSeconds(activity))
        private set
    var sleepUntil by mutableLongStateOf(NpPrefs.sleepTimerEndAt(activity))
    var remaining by mutableLongStateOf(0L)
    var subtitle by mutableIntStateOf(0)
    var hint by mutableStateOf<String?>(null)

    fun start(request: List<MediaEntry>, startIndex: Int, temporary: Boolean) {
        val current = player.currentMediaItem
        val selected = request[startIndex]
        val sameTrack = current != null && current.mediaId == selected.uri.toString()
        // 同一 URI 可由临时分享或媒体库打开。复用会话时必须保留本次入口的历史记录范围。
        val sameQueue = sameTrack && current.recordsHistory == selected.recordInHistory(temporary) &&
            player.mediaItemCount == request.size && request.indices.all {
                player.getMediaItemAt(it).mediaId == request[it].uri.toString()
            }
        if (sameQueue && player.playerError == null && player.playbackState != Player.STATE_IDLE) {
            if (player.playbackState == Player.STATE_ENDED) player.seekToDefaultPosition()
            player.play()
        } else {
            val items = request.map { it.sessionItem(temporary) }
            val keepPosition = sameTrack && player.playbackState != Player.STATE_ENDED
            player.setMediaItems(items, startIndex, if (keepPosition) player.currentPosition else 0L)
            player.shuffleModeEnabled = false
            player.repeatMode = Player.REPEAT_MODE_OFF
            player.prepare()
            player.play()
        }
    }

    fun attach() {
        queue = player.entries()
        update()
        ready = true
        player.addListener(this)
    }

    fun detach() { player.removeListener(this) }

    override fun onEvents(player: Player, events: Player.Events) {
        if (events.contains(Player.EVENT_TIMELINE_CHANGED)) queue = player.entries()
        if (events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION)) {
            target = null
            subtitle = 0
            hint = null
            if (player.currentMediaItem?.toEntry()?.isVideo == false) fullscreen = false
            showControls()
        }
        update()
    }

    private fun update() {
        index = player.currentMediaItemIndex
        ended = player.playbackState == Player.STATE_ENDED
        buffering = player.playbackState == Player.STATE_BUFFERING
        playing = player.playWhenReady && !ended && player.playbackState != Player.STATE_IDLE
        previous = player.hasPreviousMediaItem()
        next = player.hasNextMediaItem()
        speed = player.playbackParameters.speed
        repeat = player.repeatMode
        shuffle = player.shuffleModeEnabled
        seekable = player.isCurrentMediaItemSeekable
        error = player.playerError?.let { failure ->
            val reason = "${failure.errorCodeName} · ${failure.localizedMessage}"
            val uri = current?.uri
            when {
                uri != null && ParkLibrary.isPark(uri) -> "HentaiPark 播放失败 · $reason\n请检查离线文件并刷新下载。"
                uri != null && RootMedia.isRoot(uri) -> "Root 媒体播放失败 · $reason\n请检查授权和文件并重新扫描。"
                else -> "播放失败 · $reason"
            }
        }
        if (error != null || ended) controls = true
        tick()
    }

    fun tick() {
        position = player.currentPosition.coerceAtLeast(0L)
        duration = player.duration.coerceAtLeast(0L)
    }

    fun showControls() { controls = true; interaction++ }

    fun toggle() {
        player.togglePlayback()
        showControls()
    }

    fun seekTo(ms: Long) {
        player.seekLocal(ms)
        position = ms
        target = null
        showControls()
    }

    fun seekBy(seconds: Int) {
        if (!seekable || duration <= 0L) {
            hint = "当前媒体暂不可跳转"
            showControls()
            return
        }
        seekTo((player.currentPosition + seconds * 1000L).coerceIn(0L, duration))
        hint = if (seconds > 0) "快进 $seconds 秒" else "快退 ${-seconds} 秒"
    }

    fun skip(forward: Boolean) {
        if (forward) player.seekToNextMediaItem() else player.seekToPreviousMediaItem()
        if (player.playbackState == Player.STATE_IDLE) player.prepare()
        player.play()
        showControls()
    }

    fun jump(row: Int) {
        if (row != index) {
            player.seekToDefaultPosition(row)
            if (player.playbackState == Player.STATE_IDLE) player.prepare()
            player.play()
        }
        panel = null
        showControls()
    }

    fun retry() {
        if (ParkLibrary.isHls(entry.uri)) player.seekLocal(displayed, reload = true)
        else player.prepare()
        player.play()
        showControls()
    }

    fun cycleRepeat() {
        player.repeatMode = when (repeat) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
        showControls()
    }

    fun setTimer(minutes: Int) {
        if (minutes == 0) {
            NpPrefs.clearSleepTimer(activity)
            sleepUntil = 0L
        } else {
            sleepUntil = System.currentTimeMillis() + minutes * 60_000L
            NpPrefs.setSleepTimer(activity, sleepUntil)
        }
        panel = null
    }

    fun setSkip(seconds: Int) {
        NpPrefs.setSeekSeconds(activity, seconds)
        skipSeconds = seconds
        panel = null
    }
}
