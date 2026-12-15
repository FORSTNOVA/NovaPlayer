package com.novaplayer.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.material3.RadioButton
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.novaplayer.app.data.NpPrefs
import com.novaplayer.app.playback.LoudnessNormalization

@Composable
internal fun LoudnessControl() {
    val context = LocalContext.current
    val status by LoudnessNormalization.status.collectAsState()
    var showDialog by remember { mutableStateOf(false) }
    TextButton(onClick = { showDialog = true }) {
        Text("音量均衡：${status.text}", style = MaterialTheme.typography.labelMedium)
    }
    if (showDialog) {
        AlertDialog(
            onDismissRequest = { showDialog = false },
            title = { Text("音量均衡") },
            text = {
                Column(androidx.compose.ui.Modifier.verticalScroll(rememberScrollState())) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("开启音量均衡", modifier = androidx.compose.ui.Modifier.weight(1f))
                        Switch(checked = status.enabled,
                            onCheckedChange = { NpPrefs.setLoudnessEnabled(context, it) })
                    }
                    Spacer(androidx.compose.ui.Modifier.height(12.dp))
                    listOf(true to "实时均衡", false to "按文件统一").forEach { (realtime, label) ->
                        Row(verticalAlignment = Alignment.CenterVertically,
                            modifier = androidx.compose.ui.Modifier.clickable {
                                NpPrefs.setLoudnessRealtime(context, realtime)
                            }) {
                            RadioButton(selected = status.realtime == realtime, onClick = null)
                            Text(label)
                        }
                    }
                    Spacer(androidx.compose.ui.Modifier.height(12.dp))
                    if (status.realtime) {
                        Text("边播放边提高轻声、降低响声，无需等待整段分析。音乐和视频均适用，切换文件后保持开启。增益会平滑调整，通常需要短暂适应时间。")
                        Spacer(androidx.compose.ui.Modifier.height(12.dp))
                        Text("会改变部分强弱对比。内置静音保护、最高 20 dB 放大和峰值控制，以减少底噪放大、音量抽动和削波。极小声内容不会被无限放大。")
                        Spacer(androidx.compose.ui.Modifier.height(12.dp))
                        Text("支持单声道和立体声音频。特殊音频输出可能无法处理，界面会显示提示。关闭后恢复原音频，不修改原文件。")
                    } else {
                        Text("分析完整音轨后，用固定增益提高偏小文件、降低偏响文件，保留文件内的强弱变化。峰值余量不足时会限制放大，可能无法完全达到目标。")
                        Spacer(androidx.compose.ui.Modifier.height(12.dp))
                        Text("首次分析完成前暂用原音量；长文件可能需要较久，结果会缓存。放大需要 Android 9 或更新系统及设备音效支持。关闭后恢复原音量，不修改原文件。")
                    }
                    Spacer(androidx.compose.ui.Modifier.height(12.dp))
                    Text(status.text)
                }
            },
            confirmButton = { TextButton(onClick = { showDialog = false }) { Text("完成") } },
        )
    }
}
