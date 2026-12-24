package com.novaplayer.app.ui

import android.content.ComponentName
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.novaplayer.app.data.ParkCatalog
import com.novaplayer.app.data.ParkLibrary
import com.novaplayer.app.model.MediaEntry
import com.novaplayer.app.playback.PlaybackService
import com.novaplayer.app.playback.toEntry
import java.util.concurrent.CancellationException
import java.util.concurrent.ExecutionException
import kotlinx.coroutines.delay

@Stable
internal class SessionLink {
    var player by mutableStateOf<MediaController?>(null)
    var error by mutableStateOf<String?>(null)
    var attempt by mutableIntStateOf(0)
    fun retry() { error = null; attempt++ }
}

@Composable
internal fun rememberSession(): SessionLink {
    val context = LocalContext.current.applicationContext
    val link = remember { SessionLink() }
    DisposableEffect(link.attempt) {
        var active = true
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context, token)
            .setListener(object : MediaController.Listener {
                override fun onDisconnected(controller: MediaController) {
                    if (active) {
                        link.player = null
                        link.error = "播放服务已断开"
                    }
                }
            }).buildAsync()
        future.addListener({
            if (active) {
                try {
                    link.player = future.get()
                } catch (failure: ExecutionException) {
                    link.error = "无法连接播放服务 · ${failure.cause}"
                } catch (failure: CancellationException) {
                    link.error = "播放服务取消了连接 · ${failure.message}"
                }
            }
        }, ContextCompat.getMainExecutor(context))
        onDispose {
            active = false
            MediaController.releaseFuture(future)
        }
    }
    return link
}

internal fun Player.entries() = List(mediaItemCount) { getMediaItemAt(it).toEntry() }

@Stable
internal class MiniSession(val link: SessionLink) {
    var entry by mutableStateOf<MediaEntry?>(null)
    var playing by mutableStateOf(false)
    var hasNext by mutableStateOf(false)
    var progress by mutableFloatStateOf(0f)
    var failed by mutableStateOf(false)
    var buffering by mutableStateOf(false)

    fun update(player: Player) {
        entry = player.currentMediaItem?.toEntry()
        playing = player.playWhenReady && player.playbackState != Player.STATE_ENDED
        hasNext = player.hasNextMediaItem()
        failed = player.playerError != null
        buffering = player.playbackState == Player.STATE_BUFFERING
        updateProgress(player)
    }

    fun updateProgress(player: Player) {
        val duration = player.duration
        progress = if (duration > 0) (player.currentPosition.toFloat() / duration).coerceIn(0f, 1f) else 0f
    }
}

@Composable
internal fun rememberMiniSession(park: ParkCatalog?): MiniSession {
    val link = rememberSession()
    val mini = remember { MiniSession(link) }
    val player = link.player
    if (player != null) {
        DisposableEffect(player) {
            val listener = object : Player.Listener {
                override fun onEvents(player: Player, events: Player.Events) = mini.update(player)
            }
            player.addListener(listener)
            mini.update(player)
            onDispose { player.removeListener(listener) }
        }
        LaunchedEffect(player, mini.playing) {
            while (mini.playing) {
                mini.updateProgress(player)
                delay(500)
            }
        }
        LaunchedEffect(player, park) {
            // 从后往前移除已断开的区间，普通文件和它们原有的相对顺序保持不变。
            var end = player.mediaItemCount
            for (i in player.mediaItemCount - 1 downTo 0) {
                val uri = player.getMediaItemAt(i).mediaId.toUri()
                if (ParkLibrary.isPark(uri) && park?.contains(uri) != true) {
                    if (i == player.currentMediaItemIndex) player.pause()
                } else {
                    if (end > i + 1) player.removeMediaItems(i + 1, end)
                    end = i
                }
            }
            if (end > 0) player.removeMediaItems(0, end)
        }
    }
    return mini
}

@Composable
internal fun MiniPlayerBar(mini: MiniSession) {
    val context = LocalContext.current
    val entry = mini.entry
    val player = mini.link.player
    val failure = mini.link.error
    if (failure != null) {
        ErrorNotice(failure, mini.link::retry)
    } else if (entry != null && player != null) {
        fun open() {
            context.startActivity(Intent(context, PlayerActivity::class.java).apply {
                putExtra(PlayerActivity.EXTRA_SESSION, true)
            })
        }
        val colors = MaterialTheme.colorScheme
        Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(18.dp)).background(colors.secondaryContainer)
            .clickable(onClickLabel = "展开播放器", onClick = ::open)) {
            Row(Modifier.fillMaxWidth().padding(start = 10.dp, end = 4.dp, top = 8.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                MediaArt(entry, Modifier.size(46.dp).clip(RoundedCornerShape(10.dp)))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(entry.displayName, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleSmall,
                        maxLines = 1, modifier = Modifier.basicMarquee())
                    val large = LocalDensity.current.fontScale >= 1.6f
                    Text(when {
                        mini.failed -> "播放失败，点按查看"
                        mini.buffering -> "缓冲中"
                        !mini.playing -> "已暂停"
                        large -> "播放中"
                        entry.isVideo -> "正在播放视频"
                        else -> "正在播放音乐"
                    }, color = colors.onSecondaryContainer, style = MaterialTheme.typography.bodySmall,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (mini.failed) ActionIcon(Icons.Default.ErrorOutline, "查看播放错误", onClick = ::open)
                else ActionIcon(if (mini.playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                    if (mini.playing) "暂停" else "播放") { player.togglePlayback() }
                ActionIcon(Icons.Default.SkipNext, "下一项", mini.hasNext) { player.seekToNextMediaItem() }
                ActionIcon(Icons.Default.Close, "停止并关闭") {
                    player.stop()
                    player.clearMediaItems()
                    context.stopService(Intent(context, PlaybackService::class.java))
                }
            }
            LinearProgressIndicator(progress = { mini.progress },
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(3.dp),
                trackColor = Color.Transparent, drawStopIndicator = {})
        }
    }
}
