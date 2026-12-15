package com.novaplayer.app.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/**
 * 文件名过长时自动横向滚动（跑马灯），放得下时静止显示。
 * 同时支持手动横向拖动查看完整名称。
 *
 * 通过滚动容器的 maxValue 判断是否溢出，无需手动测量文本宽度。
 */
@Composable
fun MarqueeText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodyLarge,
    color: Color = Color.Unspecified,
    fontWeight: FontWeight? = null,
    maxLines: Int = 1,
    edgeFade: Boolean = true,
    fadeColor: Color = Color.Unspecified,
) {
    val scrollState = rememberScrollState()
    val overflow = scrollState.maxValue > 0

    LaunchedEffect(overflow, text) {
        if (!overflow) {
            scrollState.scrollTo(0)
            return@LaunchedEffect
        }
        delay(1000)
        while (true) {
            val max = scrollState.maxValue
            if (max <= 0) break
            // 滚动时长与溢出宽度成正比，保证不同长度的名称观感一致（约 125 px/秒）
            val durationMs = (max * 8).coerceAtLeast(1500)
            scrollState.animateScrollTo(
                max,
                animationSpec = tween(durationMillis = durationMs, easing = LinearEasing),
            )
            delay(1400)
            scrollState.animateScrollTo(
                0,
                animationSpec = tween(durationMillis = durationMs, easing = LinearEasing),
            )
            delay(800)
        }
    }

    Box(modifier = modifier.clipToBounds()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(scrollState, enabled = true),
        ) {
            Text(
                text = text,
                modifier = Modifier.padding(end = if (overflow) 40.dp else 0.dp),
                style = style,
                color = color,
                fontWeight = fontWeight,
                maxLines = maxLines,
                softWrap = false,
            )
        }
        if (overflow && edgeFade) {
            val fade = if (fadeColor != Color.Unspecified) fadeColor else MaterialTheme.colorScheme.surface
            // 使用 matchParentSize()，确保遮罩只匹配由 Text 内容撑开的尺寸，
            // 绝不反向参与父级 Box 的尺寸测量，从而彻底杜绝父容器被撑成全屏高的问题
            Box(
                modifier = Modifier.matchParentSize()
            ) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .fillMaxHeight()
                        .width(22.dp)
                        .background(
                            Brush.horizontalGradient(0f to fade, 1f to Color.Transparent),
                        ),
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .fillMaxHeight()
                        .width(22.dp)
                        .background(
                            Brush.horizontalGradient(0f to Color.Transparent, 1f to fade),
                        ),
                )
            }
        }
    }
}
