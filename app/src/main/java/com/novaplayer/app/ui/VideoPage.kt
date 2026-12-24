package com.novaplayer.app.ui

import android.graphics.Color as AndroidColor
import android.graphics.Rect
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.novaplayer.app.data.FramePreviewer
import com.novaplayer.app.data.ParkLibrary
import com.novaplayer.app.data.ParkSubtitle
import com.novaplayer.app.util.formatDuration
import kotlin.math.roundToInt

@Composable
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun VideoPage(state: PlaybackUi, allowReload: Boolean, subtitles: List<ParkSubtitle>) {
    val activity = state.activity
    val pip = activity.pipMode
    val controls = !pip && state.controls
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { context ->
                PlayerView(context).apply {
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    setShutterBackgroundColor(AndroidColor.BLACK)
                    requireNotNull(videoSurfaceView).addOnLayoutChangeListener { surface, _, _, _, _, _, _, _, _ ->
                        val bounds = Rect()
                        if (!activity.pipMode && surface.getGlobalVisibleRect(bounds)) activity.videoRect = bounds
                    }
                }
            },
            update = { view -> view.player = state.player },
            onRelease = { view ->
                view.player = null
                activity.videoRect = null
            },
            modifier = Modifier.fillMaxSize(),
        )
        if (!pip) {
            VideoGestures(state)
            if (controls) VideoChrome(state, subtitles)
            if (state.target != null) ScrubPreview(state)
            if (allowReload && state.buffering && state.target == null) {
                Button(onClick = state::retry, modifier = Modifier.align(Alignment.Center)
                    .offset(y = 60.dp)) { Text("重新加载当前位置") }
            } else if (state.buffering && !controls) {
                CircularProgressIndicator(Modifier.align(Alignment.Center))
            }
        }
        if (state.subtitle in subtitles.indices && state.target == null) {
            CaptionOverlay(subtitles[state.subtitle], state.position, video = true, controls = controls)
        }
    }
}

@Composable
private fun VideoGestures(state: PlaybackUi) {
    val activity = state.activity
    var brightness by remember { mutableStateOf(false) }
    var value by remember { mutableFloatStateOf(0f) }
    Box(Modifier.fillMaxSize().semantics {
        onClick(if (state.controls) "隐藏控制栏" else "显示控制栏") {
            state.controls = !state.controls
            true
        }
    }.pointerInput(state) {
        detectTapGestures(
            onTap = { if (state.controls) state.controls = false else state.showControls() },
            onDoubleTap = { offset ->
                when {
                    offset.x < size.width * .3f -> state.seekBy(-state.skipSeconds)
                    offset.x > size.width * .7f -> state.seekBy(state.skipSeconds)
                    else -> state.toggle()
                }
            })
    }.pointerInput(state) {
        detectVerticalDragGestures(
            onDragStart = {
                brightness = it.x < size.width * .5f
                value = if (brightness) activity.brightness() else activity.volume()
            },
            onVerticalDrag = { change, dy ->
                change.consume()
                value = (value - dy / (size.height * .6f)).coerceIn(0f, 1f)
                if (brightness) activity.setBrightness(value) else activity.setVolume(value)
                state.interaction++
                state.hint = "${if (brightness) "亮度" else "音量"}  ${(value * 100).roundToInt()}%"
            })
    })
}

@Composable
private fun BoxScope.VideoChrome(state: PlaybackUi, subtitles: List<ParkSubtitle>) {
    val activity = state.activity
    val scrim = Color.Black.copy(alpha = .76f)
    val insets = if (state.fullscreen) WindowInsets.displayCutout else WindowInsets.safeDrawing
    val previewing = state.target != null
    CompositionLocalProvider(LocalContentColor provides Color.White) {
        if (!previewing) {
            Row(Modifier.fillMaxWidth().align(Alignment.TopCenter)
                .background(Brush.verticalGradient(listOf(scrim, Color.Transparent)))
                .windowInsetsPadding(insets.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .padding(start = 4.dp, end = 4.dp, top = 6.dp, bottom = 18.dp),
                verticalAlignment = Alignment.CenterVertically) {
                ActionIcon(Icons.AutoMirrored.Filled.ArrowBack, "返回") {
                    if (state.fullscreen) state.fullscreen = false else activity.finish()
                }
                Text(state.entry.displayName, Modifier.weight(1f).basicMarquee(),
                    fontWeight = FontWeight.SemiBold, maxLines = 1, style = MaterialTheme.typography.titleMedium)
                if (subtitles.isNotEmpty()) ActionIcon(Icons.Default.Subtitles, "字幕") { state.panel = Panel.CAPTIONS }
                ActionIcon(Icons.Default.PictureInPictureAlt, "画中画", onClick = activity::enterMiniWindow)
                ActionIcon(Icons.Default.MoreVert, "播放设置") { state.panel = Panel.TOOLS }
            }
            if (state.error == null) {
                Box(Modifier.widthIn(max = 340.dp).align(Alignment.Center)) { Transport(state, video = true) }
            }
        }
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, scrim)))
            .windowInsetsPadding(insets.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
            .padding(start = 16.dp, end = 16.dp, bottom = 6.dp, top = 8.dp)) {
            TimeBar(state)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { state.panel = Panel.SPEED }, modifier = Modifier.semantics {
                    contentDescription = "播放速度"
                }) { Text(speedLabel(state.speed), color = Color.White, fontSize = 16.sp) }
                ActionIcon(Icons.Default.Bedtime, "定时关闭") { state.panel = Panel.TIMER }
                Spacer(Modifier.weight(1f))
                ActionIcon(Icons.AutoMirrored.Filled.QueueMusic, "播放队列") { state.panel = Panel.QUEUE }
                ActionIcon(if (state.fullscreen) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                    if (state.fullscreen) "退出全屏" else "全屏") {
                    state.fullscreen = !state.fullscreen
                    state.showControls()
                }
            }
        }
    }
}

@Composable
private fun BoxScope.ScrubPreview(state: PlaybackUi) {
    val uri = state.entry.uri
    val time = state.displayed
    var frame by remember(uri) { mutableStateOf<ImageBitmap?>(null) }
    if (!ParkLibrary.isHls(uri)) {
        LaunchedEffect(uri, time / 300L) {
            frame = FramePreviewer.frame(state.activity, uri, time, state.duration)?.asImageBitmap()
        }
    }
    Column(Modifier.align(Alignment.Center).background(Color.Black.copy(alpha = .8f), RoundedCornerShape(14.dp))
        .padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        frame?.let { Image(it, "目标画面", Modifier.size(152.dp, 86.dp).clip(RoundedCornerShape(8.dp))) }
        Text(formatDuration(time), Modifier.padding(4.dp), color = Color.White,
            style = MaterialTheme.typography.titleMedium)
    }
}
