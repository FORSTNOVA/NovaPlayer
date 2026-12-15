package com.novaplayer.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.novaplayer.app.data.ParkCaptions
import com.novaplayer.app.data.ParkLibrary
import com.novaplayer.app.data.ParkSubtitle
import java.io.IOException

@Composable
internal fun CaptionMenu(subs: List<ParkSubtitle>, current: Int, select: (Int) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(Icons.Default.Subtitles, "字幕", tint = if (current >= 0) Color.White else Color.LightGray)
        }
        DropdownMenu(expanded, { expanded = false }) {
            DropdownMenuItem(text = { Text("关闭字幕") }, onClick = { select(-1); expanded = false })
            subs.forEachIndexed { index, sub ->
                DropdownMenuItem(text = { Text(if (index == current) "✓ ${sub.title}" else sub.title) },
                    onClick = { select(index); expanded = false })
            }
        }
    }
}

@Composable
internal fun BoxScope.CaptionOverlay(sub: ParkSubtitle, position: Long, video: Boolean, controls: Boolean) {
    val context = LocalContext.current.applicationContext
    var captions by remember(sub) { mutableStateOf<ParkCaptions?>(null) }
    var error by remember(sub) { mutableStateOf<String?>(null) }
    LaunchedEffect(sub) {
        try {
            captions = ParkLibrary.captions(context, sub)
        } catch (e: IOException) {
            error = "读取字幕失败 · ${e.message}"
        } catch (e: IllegalArgumentException) {
            error = "字幕解析失败 · ${e.message}"
        }
    }
    val cue = captions?.at(position)
    val body = if (error != null) error else cue
    if (!body.isNullOrBlank()) {
        Box(Modifier.fillMaxSize().padding(horizontal = 18.dp),
            contentAlignment = if (!video || controls) Alignment.Center else Alignment.BottomCenter) {
            Text(body, Modifier.padding(bottom = if (video && !controls) 42.dp else 0.dp)
                .background(Color.Black.copy(alpha = 0.74f), RoundedCornerShape(8.dp))
                .padding(horizontal = 14.dp, vertical = 6.dp),
                color = Color.White, fontSize = 18.sp, textAlign = TextAlign.Center)
        }
    }
}
