package com.novaplayer.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

private const val EMPTY_ART_WIDTH = 288f
private const val EMPTY_ART_HEIGHT = 200f
private const val JACKET_CANVAS_SIZE = 200f

/**
 * 青播首次进入 / 空媒体库主插画（默认比例 288:200，无外层背景框、无文字）。
 *
 * 呈现「海湾落日风景唱片封套 + 右侧半露黑胶唱片」的立体构图，支持深浅主题背景并等比缩放。
 * 调用方可通过 [modifier] 指定任意目标尺寸（推荐 `Modifier.size(288.dp, 200.dp)` 或等比宽度约束）。
 */
@Composable
internal fun EmptyLibraryArt(
    modifier: Modifier = Modifier,
) {
    val isDark = isSystemInDarkTheme()

    Canvas(
        modifier = modifier.size(288.dp, 200.dp),
    ) {
        val scale = min(size.width / EMPTY_ART_WIDTH, size.height / EMPTY_ART_HEIGHT)

        val offsetX = (size.width - EMPTY_ART_WIDTH * scale) * 0.5f
        val offsetY = (size.height - EMPTY_ART_HEIGHT * scale) * 0.5f

        withTransform(
            transformBlock = {
                translate(left = offsetX, top = offsetY)
                scale(scaleX = scale, scaleY = scale, pivot = Offset.Zero)
            },
        ) {
            drawEmptyLibraryComposition(isDark = isDark)
        }
    }
}

private fun DrawScope.drawEmptyLibraryComposition(isDark: Boolean) {
    val sleeveLeft = 36f
    val sleeveTop = 20f
    val sleeveSize = 152f
    val sleeveRight = sleeveLeft + sleeveSize
    val sleeveBottom = sleeveTop + sleeveSize
    val sleeveCorner = 12f

    val vinylCenter = Offset(186f, 96f)
    val vinylRadius = 68f

    // 1. 底部柔和环境投影（无外框，使封套与黑胶自然悬浮于深浅界面之上）
    val shadowColor = if (isDark) Color(0xFF020907) else Color(0xFF0A241D)
    val sleeveShadowAlpha = if (isDark) 0.52f else 0.18f
    val vinylShadowAlpha = if (isDark) 0.42f else 0.14f

    drawOval(
        brush = Brush.radialGradient(
            colorStops = arrayOf(
                0.0f to shadowColor.copy(alpha = sleeveShadowAlpha),
                0.65f to shadowColor.copy(alpha = sleeveShadowAlpha * 0.45f),
                1.0f to Color.Transparent,
            ),
            center = Offset(sleeveLeft + sleeveSize * 0.52f, sleeveBottom + 11f),
            radius = 96f,
        ),
        topLeft = Offset(sleeveLeft - 12f, sleeveBottom + 1f),
        size = Size(sleeveSize + 28f, 20f),
    )

    drawOval(
        brush = Brush.radialGradient(
            colorStops = arrayOf(
                0.0f to shadowColor.copy(alpha = vinylShadowAlpha),
                0.7f to shadowColor.copy(alpha = vinylShadowAlpha * 0.35f),
                1.0f to Color.Transparent,
            ),
            center = Offset(vinylCenter.x + 12f, sleeveBottom + 9f),
            radius = 64f,
        ),
        topLeft = Offset(vinylCenter.x - 42f, sleeveBottom + 1f),
        size = Size(116f, 16f),
    )

    // 深色背景下的极轻薄荷氛围光晕，提升深墨黑胶与暗底的层次分离度
    if (isDark) {
        drawCircle(
            brush = Brush.radialGradient(
                colorStops = arrayOf(
                    0.0f to Color(0xFF4ED4AD).copy(alpha = 0.10f),
                    0.7f to Color(0xFF1F6F5C).copy(alpha = 0.04f),
                    1.0f to Color.Transparent,
                ),
                center = vinylCenter,
                radius = vinylRadius + 16f,
            ),
            radius = vinylRadius + 16f,
            center = vinylCenter,
        )
    }

    // 2. 右侧半露黑胶唱片（位于封套下层）
    drawEmergingVinyl(
        center = vinylCenter,
        radius = vinylRadius,
        sleeveRight = sleeveRight,
        isDark = isDark,
    )

    // 3. 封套本体柔和背影（增强立体前后层次）
    drawRoundRect(
        color = shadowColor.copy(alpha = if (isDark) 0.40f else 0.14f),
        topLeft = Offset(sleeveLeft + 2f, sleeveTop + 5f),
        size = Size(sleeveSize, sleeveSize),
        cornerRadius = CornerRadius(sleeveCorner, sleeveCorner),
    )

    // 4. 海湾落日唱片封套主体
    val sleeveRect = Rect(sleeveLeft, sleeveTop, sleeveRight, sleeveBottom)
    val sleevePath = Path().apply {
        addRoundRect(
            RoundRect(
                rect = sleeveRect,
                cornerRadius = CornerRadius(sleeveCorner, sleeveCorner),
            ),
        )
    }

    clipPath(sleevePath) {
        drawCoveSunsetLandscape(rect = sleeveRect)
        drawSleeveMaterialOverlay(rect = sleeveRect)
    }

    // 5. 封套外沿微弱高光描边（适配浅色与深色表面）
    drawRoundRect(
        brush = Brush.linearGradient(
            colors = listOf(
                Color(0xFFE7FFF5).copy(alpha = if (isDark) 0.34f else 0.65f),
                Color(0xFF6CDCB9).copy(alpha = if (isDark) 0.16f else 0.18f),
                Color(0xFF0A241D).copy(alpha = if (isDark) 0.35f else 0.14f),
            ),
            start = Offset(sleeveLeft, sleeveTop),
            end = Offset(sleeveRight, sleeveBottom),
        ),
        topLeft = Offset(sleeveLeft, sleeveTop),
        size = Size(sleeveSize, sleeveSize),
        cornerRadius = CornerRadius(sleeveCorner, sleeveCorner),
        style = Stroke(width = 1.0f),
    )
}

private fun DrawScope.drawEmergingVinyl(
    center: Offset,
    radius: Float,
    sleeveRight: Float,
    isDark: Boolean,
) {
    val vinylClip = Path().apply {
        addOval(
            Rect(
                left = center.x - radius,
                top = center.y - radius,
                right = center.x + radius,
                bottom = center.y + radius,
            ),
        )
    }

    // 底色完整绘制，避免圆形裁剪路径的接缝透出浅色背景。
    drawCircle(
        brush = Brush.radialGradient(
            colorStops = arrayOf(
                0.0f to Color(0xFF1A2824),
                0.55f to Color(0xFF111A17),
                0.88f to Color(0xFF0A110F),
                1.0f to Color(0xFF1D2C27),
            ),
            center = center,
            radius = radius,
        ),
        radius = radius,
        center = center,
    )

    clipPath(vinylClip) {
        // 各向异性盘面反光（模拟黑胶密纹高光扇面）
        drawCircle(
            brush = Brush.sweepGradient(
                colorStops = arrayOf(
                    0.00f to Color.Transparent,
                    0.08f to Color(0xFF8BEAD0).copy(alpha = 0.14f),
                    0.16f to Color.Transparent,
                    0.34f to Color.Transparent,
                    0.42f to Color(0xFFFFE1A1).copy(alpha = 0.11f),
                    0.50f to Color.Transparent,
                    0.62f to Color(0xFF8BEAD0).copy(alpha = 0.10f),
                    0.72f to Color.Transparent,
                    0.88f to Color(0xFFE7FFF7).copy(alpha = 0.08f),
                    1.00f to Color.Transparent,
                ),
                center = center,
            ),
            radius = radius,
            center = center,
        )

        // 同心音轨密纹（带自然曲目间隔）
        val grooveRadii = floatArrayOf(
            30.5f, 33.0f, 35.5f, 38.0f,
            42.0f, 44.5f, 47.0f, 49.5f, 52.0f,
            56.0f, 58.5f, 61.0f, 63.5f,
        )
        for (i in grooveRadii.indices) {
            val r = grooveRadii[i]
            val alpha = if (i % 2 == 0) 0.12f else 0.06f
            drawCircle(
                color = Color(0xFFC8F7E8).copy(alpha = alpha),
                radius = r,
                center = center,
                style = Stroke(width = 0.65f),
            )
        }

        // 右上局部高光弧，增强盘面微弧立体感
        drawArc(
            color = Color(0xFFE9FFF8).copy(alpha = 0.22f),
            startAngle = -52f,
            sweepAngle = 58f,
            useCenter = false,
            topLeft = Offset(center.x - 54f, center.y - 54f),
            size = Size(108f, 108f),
            style = Stroke(width = 1.1f, cap = StrokeCap.Round),
        )

        // 唱片中心标签（暖黄落日与青播深墨绿双环呼应）
        val labelRadius = 23.5f
        drawCircle(
            brush = Brush.linearGradient(
                colors = listOf(
                    Color(0xFFFBE1A4),
                    Color(0xFFEBB659),
                    Color(0xFFD59348),
                ),
                start = Offset(center.x - labelRadius, center.y - labelRadius),
                end = Offset(center.x + labelRadius, center.y + labelRadius),
            ),
            radius = labelRadius,
            center = center,
        )

        // 标签装饰深墨绿细环与薄荷内环
        drawCircle(
            color = Color(0xFF10372E),
            radius = 18.2f,
            center = center,
            style = Stroke(width = 2.0f),
        )
        drawCircle(
            color = Color(0xFF6CE0BD).copy(alpha = 0.85f),
            radius = 12.6f,
            center = center,
            style = Stroke(width = 1.1f),
        )

        // 中心主轴孔
        drawCircle(
            color = Color(0xFF0A1411),
            radius = 4.6f,
            center = center,
        )
        drawCircle(
            color = Color(0xFFFDF2D2).copy(alpha = 0.55f),
            radius = 4.6f,
            center = center,
            style = Stroke(width = 0.7f),
        )

        // 封套右侧投射在黑胶盘面上的立体阴影
        drawRect(
            brush = Brush.horizontalGradient(
                colorStops = arrayOf(
                    0.0f to Color(0xFF030A08).copy(alpha = 0.62f),
                    0.45f to Color(0xFF030A08).copy(alpha = 0.22f),
                    1.0f to Color.Transparent,
                ),
                startX = sleeveRight - 1f,
                endX = sleeveRight + 17f,
            ),
            topLeft = Offset(sleeveRight - 1f, center.y - radius),
            size = Size(18f, radius * 2f),
        )
    }

    // 黑胶外缘倒角高光描边（保证深色模式下外轮廓清晰精致）
    drawCircle(
        color = if (isDark) Color(0xFF83DEC2).copy(alpha = 0.26f) else Color(0xFF28423A).copy(alpha = 0.35f),
        radius = radius - 0.5f,
        center = center,
        style = Stroke(width = 1.0f),
    )
}

private fun DrawScope.drawCoveSunsetLandscape(rect: Rect) {
    val l = rect.left
    val t = rect.top
    val r = rect.right
    val b = rect.bottom
    val w = rect.width
    val h = rect.height
    val horizonY = t + h * 0.555f
    val sunCenter = Offset(l + w * 0.57f, horizonY - 9f)

    // 天空渐变：深墨青顶空过渡至薄荷雾与暖金霞光
    drawRect(
        brush = Brush.verticalGradient(
            colorStops = arrayOf(
                0.00f to Color(0xFF0E3830),
                0.28f to Color(0xFF1F5D50),
                0.56f to Color(0xFF5FA791),
                0.80f to Color(0xFFE7C883),
                1.00f to Color(0xFFFDE8B4),
            ),
            startY = t,
            endY = horizonY + 8f,
        ),
        topLeft = Offset(l, t),
        size = Size(w, horizonY - t + 10f),
    )

    // 落日外层暖黄光晕
    drawCircle(
        brush = Brush.radialGradient(
            colorStops = arrayOf(
                0.0f to Color(0xFFFFEEB8).copy(alpha = 0.68f),
                0.45f to Color(0xFFF6C86E).copy(alpha = 0.28f),
                1.0f to Color.Transparent,
            ),
            center = sunCenter,
            radius = 54f,
        ),
        radius = 54f,
        center = sunCenter,
    )

    // 暖黄落日圆盘
    drawCircle(
        brush = Brush.verticalGradient(
            colors = listOf(
                Color(0xFFFFF7D9),
                Color(0xFFF8CB6B),
                Color(0xFFEA9F4A),
            ),
            startY = sunCenter.y - 20f,
            endY = sunCenter.y + 20f,
        ),
        radius = 19.5f,
        center = sunCenter,
    )

    // 远景薄雾山脊（大气透视层）
    val farRidge = Path().apply {
        moveTo(l, horizonY + 2f)
        lineTo(l, horizonY - 12f)
        cubicTo(
            l + w * 0.16f, horizonY - 26f,
            l + w * 0.34f, horizonY - 22f,
            l + w * 0.49f, horizonY - 8f,
        )
        cubicTo(
            l + w * 0.66f, horizonY - 15f,
            l + w * 0.82f, horizonY - 20f,
            r, horizonY - 9f,
        )
        lineTo(r, horizonY + 2f)
        close()
    }
    drawPath(
        path = farRidge,
        brush = Brush.verticalGradient(
            colors = listOf(
                Color(0xFF2E6E60).copy(alpha = 0.82f),
                Color(0xFF1D4F45).copy(alpha = 0.92f),
            ),
            startY = horizonY - 26f,
            endY = horizonY + 2f,
        ),
    )

    // 海湾水面底色
    drawRect(
        brush = Brush.verticalGradient(
            colorStops = arrayOf(
                0.00f to Color(0xFF1F6659),
                0.35f to Color(0xFF11443B),
                0.72f to Color(0xFF0A2D27),
                1.00f to Color(0xFF061E1A),
            ),
            startY = horizonY,
            endY = b,
        ),
        topLeft = Offset(l, horizonY),
        size = Size(w, b - horizonY),
    )

    // 海面金色落日倒影（逐级收窄的轻盈光带）
    val shimmerSpecs = arrayOf(
        Triple(4.5f, 34f, 0.72f),
        Triple(10.0f, 27f, 0.58f),
        Triple(15.5f, 20f, 0.45f),
        Triple(21.5f, 14f, 0.34f),
        Triple(27.5f, 9f, 0.25f),
    )
    for ((dy, halfW, alpha) in shimmerSpecs) {
        val y = horizonY + dy
        drawLine(
            brush = Brush.horizontalGradient(
                colors = listOf(
                    Color.Transparent,
                    Color(0xFFFFE59E).copy(alpha = alpha),
                    Color(0xFFF5BF60).copy(alpha = alpha),
                    Color.Transparent,
                ),
                startX = sunCenter.x - halfW,
                endX = sunCenter.x + halfW,
            ),
            start = Offset(sunCenter.x - halfW, y),
            end = Offset(sunCenter.x + halfW, y),
            strokeWidth = 2.1f,
            cap = StrokeCap.Round,
        )
    }

    // 中景左侧深墨绿海湾山岬（形成怀抱海湾的构图张力）
    val leftCape = Path().apply {
        moveTo(l, horizonY + 10f)
        lineTo(l, horizonY - 27f)
        cubicTo(
            l + w * 0.14f, horizonY - 29f,
            l + w * 0.28f, horizonY - 11f,
            l + w * 0.44f, horizonY + 4f,
        )
        cubicTo(
            l + w * 0.30f, horizonY + 7f,
            l + w * 0.14f, horizonY + 9f,
            l, horizonY + 10f,
        )
        close()
    }
    drawPath(
        path = leftCape,
        brush = Brush.linearGradient(
            colors = listOf(
                Color(0xFF17493E),
                Color(0xFF0B2B24),
            ),
            start = Offset(l, horizonY - 28f),
            end = Offset(l + w * 0.44f, horizonY + 8f),
        ),
    )

    // 中景右侧低缓岬角
    val rightCape = Path().apply {
        moveTo(r, horizonY + 6f)
        lineTo(r, horizonY - 12f)
        cubicTo(
            l + w * 0.87f, horizonY - 11f,
            l + w * 0.78f, horizonY - 1f,
            l + w * 0.71f, horizonY + 4f,
        )
        lineTo(r, horizonY + 6f)
        close()
    }
    drawPath(
        path = rightCape,
        color = Color(0xFF0E332B),
    )

    // 潮汐波层 1（薄荷渐变浅浪）
    val tideBack = Path().apply {
        moveTo(l, b)
        lineTo(l, horizonY + 25f)
        cubicTo(
            l + w * 0.25f, horizonY + 16f,
            l + w * 0.56f, horizonY + 37f,
            r, horizonY + 26f,
        )
        lineTo(r, b)
        close()
    }
    drawPath(
        path = tideBack,
        brush = Brush.verticalGradient(
            colors = listOf(
                Color(0xFF287D6B).copy(alpha = 0.85f),
                Color(0xFF0F3B32),
            ),
            startY = horizonY + 18f,
            endY = b,
        ),
    )

    // 潮汐波层 1 白色薄荷浪缘线
    val tideBackFoam = Path().apply {
        moveTo(l, horizonY + 25f)
        cubicTo(
            l + w * 0.25f, horizonY + 16f,
            l + w * 0.56f, horizonY + 37f,
            r, horizonY + 26f,
        )
    }
    drawPath(
        path = tideBackFoam,
        brush = Brush.horizontalGradient(
            colors = listOf(
                Color(0xFF7BE3C4).copy(alpha = 0.35f),
                Color(0xFFD6FFF1).copy(alpha = 0.68f),
                Color(0xFF7BE3C4).copy(alpha = 0.30f),
            ),
            startX = l,
            endX = r,
        ),
        style = Stroke(width = 1.4f, cap = StrokeCap.Round),
    )

    // 潮汐波层 2（深墨绿与青薄荷交错）
    val tideMid = Path().apply {
        moveTo(l, b)
        lineTo(l, horizonY + 42f)
        cubicTo(
            l + w * 0.32f, horizonY + 48f,
            l + w * 0.62f, horizonY + 29f,
            r, horizonY + 39f,
        )
        lineTo(r, b)
        close()
    }
    drawPath(
        path = tideMid,
        brush = Brush.verticalGradient(
            colors = listOf(
                Color(0xFF154E42),
                Color(0xFF09251F),
            ),
            startY = horizonY + 32f,
            endY = b,
        ),
    )

    val tideMidFoam = Path().apply {
        moveTo(l, horizonY + 42f)
        cubicTo(
            l + w * 0.32f, horizonY + 48f,
            l + w * 0.62f, horizonY + 29f,
            r, horizonY + 39f,
        )
    }
    drawPath(
        path = tideMidFoam,
        brush = Brush.horizontalGradient(
            colors = listOf(
                Color(0xFF66D9B7).copy(alpha = 0.28f),
                Color(0xFFB5F7E3).copy(alpha = 0.72f),
                Color(0xFF66D9B7).copy(alpha = 0.42f),
            ),
            startX = l,
            endX = r,
        ),
        style = Stroke(width = 1.5f, cap = StrokeCap.Round),
    )

    // 潮汐波层 3（前景温柔弧形潮岸）
    val tideFront = Path().apply {
        moveTo(l, b)
        lineTo(l, b - 15f)
        cubicTo(
            l + w * 0.28f, b - 24f,
            l + w * 0.68f, b - 8f,
            r, b - 18f,
        )
        lineTo(r, b)
        close()
    }
    drawPath(
        path = tideFront,
        brush = Brush.verticalGradient(
            colors = listOf(
                Color(0xFF0C3129),
                Color(0xFF061B16),
            ),
            startY = b - 22f,
            endY = b,
        ),
    )

    val tideFrontFoam = Path().apply {
        moveTo(l, b - 15f)
        cubicTo(
            l + w * 0.28f, b - 24f,
            l + w * 0.68f, b - 8f,
            r, b - 18f,
        )
    }
    drawPath(
        path = tideFrontFoam,
        color = Color(0xFF83E5C7).copy(alpha = 0.48f),
        style = Stroke(width = 1.15f, cap = StrokeCap.Round),
    )

    // 少量克制细节 1：海湾中段一叶极简白帆（赋予空间尺度与宁静感）
    val boatX = l + w * 0.38f
    val boatY = horizonY + 14.5f
    val mainSail = Path().apply {
        moveTo(boatX, boatY - 9.5f)
        lineTo(boatX + 4.8f, boatY - 1.2f)
        lineTo(boatX, boatY - 1.2f)
        close()
    }
    val jibSail = Path().apply {
        moveTo(boatX - 0.8f, boatY - 7.0f)
        lineTo(boatX - 3.6f, boatY - 1.2f)
        lineTo(boatX - 0.8f, boatY - 1.2f)
        close()
    }
    drawPath(path = mainSail, color = Color(0xFFFFF8E6).copy(alpha = 0.92f))
    drawPath(path = jibSail, color = Color(0xFFD5F5E9).copy(alpha = 0.78f))
    drawLine(
        color = Color(0xFF0B251F),
        start = Offset(boatX - 4.2f, boatY),
        end = Offset(boatX + 5.2f, boatY),
        strokeWidth = 1.4f,
        cap = StrokeCap.Round,
    )

    // 少量克制细节 2：落日上方两只极简海鸥掠影
    drawGull(origin = Offset(l + w * 0.73f, t + h * 0.25f), span = 7.5f, alpha = 0.62f)
    drawGull(origin = Offset(l + w * 0.81f, t + h * 0.31f), span = 5.5f, alpha = 0.45f)
}

private fun DrawScope.drawGull(origin: Offset, span: Float, alpha: Float) {
    val half = span * 0.5f
    val path = Path().apply {
        moveTo(origin.x - half, origin.y + span * 0.14f)
        cubicTo(
            origin.x - half * 0.65f, origin.y - span * 0.14f,
            origin.x - half * 0.25f, origin.y - span * 0.16f,
            origin.x, origin.y,
        )
        cubicTo(
            origin.x + half * 0.25f, origin.y - span * 0.16f,
            origin.x + half * 0.65f, origin.y - span * 0.14f,
            origin.x + half, origin.y + span * 0.14f,
        )
    }
    drawPath(
        path = path,
        color = Color(0xFF0C2B24).copy(alpha = alpha),
        style = Stroke(width = 1.05f, cap = StrokeCap.Round, join = StrokeJoin.Round),
    )
}

private fun DrawScope.drawSleeveMaterialOverlay(rect: Rect) {
    // 左侧封套书脊压痕高光（模拟实体纸质黑胶封套折边）
    drawRect(
        brush = Brush.horizontalGradient(
            colorStops = arrayOf(
                0.00f to Color.White.copy(alpha = 0.22f),
                0.55f to Color.White.copy(alpha = 0.06f),
                0.85f to Color.Black.copy(alpha = 0.14f),
                1.00f to Color.Transparent,
            ),
            startX = rect.left,
            endX = rect.left + 8.5f,
        ),
        topLeft = Offset(rect.left, rect.top),
        size = Size(8.5f, rect.height),
    )

    // 右侧封套开口微暗斜角（呼应黑胶抽出方向）
    drawRect(
        brush = Brush.horizontalGradient(
            colors = listOf(
                Color.Transparent,
                Color(0xFF030C09).copy(alpha = 0.24f),
            ),
            startX = rect.right - 7f,
            endX = rect.right,
        ),
        topLeft = Offset(rect.right - 7f, rect.top),
        size = Size(7f, rect.height),
    )

    // 顶缘极淡天光折反
    drawRect(
        brush = Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.12f),
                Color.Transparent,
            ),
            startY = rect.top,
            endY = rect.top + 14f,
        ),
        topLeft = Offset(rect.left, rect.top),
        size = Size(rect.width, 14f),
    )
}

// ============================================================================
// RecordJacket: 无内嵌封面的音乐方形封套（稳定映射、多配色、多构图、兼顾 50dp 与 320dp）
// ============================================================================

@Immutable
private data class JacketPalette(
    val deep: Color,
    val mid: Color,
    val accent: Color,
    val sun: Color,
    val highlight: Color,
)

private enum class JacketMotif {
    COVE_HORIZON,
    VINYL_ECLIPSE,
    TIDAL_RIBBONS,
    COASTAL_ARCH,
    RESONANT_DISCS,
    CAPE_BEACON,
}

@Immutable
private data class JacketSpec(
    val palette: JacketPalette,
    val motif: JacketMotif,
    val flipped: Boolean,
    val primaryOffset: Float,
    val secondaryOffset: Float,
    val wavePhase: Float,
)

private val JacketPalettes = listOf(
    // 0: 青湾薄荷（品牌核心色）
    JacketPalette(
        deep = Color(0xFF0C2E27),
        mid = Color(0xFF1D5B4D),
        accent = Color(0xFF66DBB8),
        sun = Color(0xFFF6CB72),
        highlight = Color(0xFFE9FCF5),
    ),
    // 1: 落日海湾
    JacketPalette(
        deep = Color(0xFF13332E),
        mid = Color(0xFF2B675E),
        accent = Color(0xFF93E3CA),
        sun = Color(0xFFF3B358),
        highlight = Color(0xFFFDF0CF),
    ),
    // 2: 潮汐雾青
    JacketPalette(
        deep = Color(0xFF122C36),
        mid = Color(0xFF2A626D),
        accent = Color(0xFF7FDCC9),
        sun = Color(0xFFE9B07F),
        highlight = Color(0xFFF2F3E4),
    ),
    // 3: 月夜松湾
    JacketPalette(
        deep = Color(0xFF0A1E24),
        mid = Color(0xFF1A464F),
        accent = Color(0xFF53C2AE),
        sun = Color(0xFFEAD79A),
        highlight = Color(0xFFD6F7EE),
    ),
    // 4: 晨曦苔绿
    JacketPalette(
        deep = Color(0xFF193525),
        mid = Color(0xFF36694E),
        accent = Color(0xFF9BE0B4),
        sun = Color(0xFFF2C26C),
        highlight = Color(0xFFFAF1D4),
    ),
    // 5: 琥珀礁石
    JacketPalette(
        deep = Color(0xFF1F2B25),
        mid = Color(0xFF39594D),
        accent = Color(0xFF9DD9C2),
        sun = Color(0xFFE4955D),
        highlight = Color(0xFFF7DEC0),
    ),
    // 6: 深海碧波
    JacketPalette(
        deep = Color(0xFF07231E),
        mid = Color(0xFF125F50),
        accent = Color(0xFF4ED4AD),
        sun = Color(0xFFF7D986),
        highlight = Color(0xFFDCF9F0),
    ),
    // 7: 霞光浅滩
    JacketPalette(
        deep = Color(0xFF192830),
        mid = Color(0xFF365E68),
        accent = Color(0xFF83D5C2),
        sun = Color(0xFFE8A486),
        highlight = Color(0xFFF8E6CA),
    ),
)

private fun buildJacketSpec(seed: String): JacketSpec {
    val choices = Random(seed.hashCode())
    return JacketSpec(
        palette = JacketPalettes.random(choices),
        motif = JacketMotif.entries.random(choices),
        flipped = choices.nextBoolean(),
        primaryOffset = choices.nextFloat() * 2f - 1f,
        secondaryOffset = choices.nextFloat() * 2f - 1f,
        wavePhase = choices.nextFloat() * 2f * PI.toFloat(),
    )
}

/**
 * 青播无内嵌封面音乐的方形唱片封套组件（无文字、原创矢量绘图）。
 *
 * 根据 [seed] 确定性映射多组和谐海湾/唱片配色与 6 种几何艺术构图，
 * 针对 `50dp` 小缩略图（强主体轮廓、清晰辨识）与 `320dp` 播放页大封面（精细压纹、唱片密纹与书脊质感）均做了细节自适应。
 */
@Composable
internal fun RecordJacket(
    seed: String,
    modifier: Modifier = Modifier,
) {
    val isDark = isSystemInDarkTheme()
    val spec = remember(seed) { buildJacketSpec(seed) }

    Canvas(
        modifier = modifier.size(160.dp),
    ) {
        val side = min(size.width, size.height)

        val scale = side / JACKET_CANVAS_SIZE
        val offsetX = (size.width - side) * 0.5f
        val offsetY = (size.height - side) * 0.5f

        // 根据实际渲染物理像素平滑启用大尺寸精细细节，避免 50dp 缩略图产生高频噪点
        val minDetailPx = 68.dp.toPx()
        val maxDetailPx = 148.dp.toPx()
        val detailFactor = ((side - minDetailPx) / (maxDetailPx - minDetailPx)).coerceIn(0f, 1f)

        withTransform(
            transformBlock = {
                translate(left = offsetX, top = offsetY)
                scale(scaleX = scale, scaleY = scale, pivot = Offset.Zero)
            },
        ) {
            clipRect(
                left = 0f,
                top = 0f,
                right = JACKET_CANVAS_SIZE,
                bottom = JACKET_CANVAS_SIZE,
            ) {
                if (spec.flipped) {
                    withTransform(
                        transformBlock = {
                            scale(
                                scaleX = -1f,
                                scaleY = 1f,
                                pivot = Offset(JACKET_CANVAS_SIZE * 0.5f, JACKET_CANVAS_SIZE * 0.5f),
                            )
                        },
                    ) {
                        drawJacketMotif(spec = spec, detailFactor = detailFactor)
                    }
                } else {
                    drawJacketMotif(spec = spec, detailFactor = detailFactor)
                }

                // 实体黑胶封套质感层（不随水平翻转，始终保持统一光照与左侧书脊）
                drawJacketTactileFinish(
                    palette = spec.palette,
                    detailFactor = detailFactor,
                    isDark = isDark,
                )
            }
        }
    }
}

private fun DrawScope.drawJacketMotif(
    spec: JacketSpec,
    detailFactor: Float,
) {
    when (spec.motif) {
        JacketMotif.COVE_HORIZON -> drawCoveHorizonMotif(spec, detailFactor)
        JacketMotif.VINYL_ECLIPSE -> drawVinylEclipseMotif(spec, detailFactor)
        JacketMotif.TIDAL_RIBBONS -> drawTidalRibbonsMotif(spec, detailFactor)
        JacketMotif.COASTAL_ARCH -> drawCoastalArchMotif(spec, detailFactor)
        JacketMotif.RESONANT_DISCS -> drawResonantDiscsMotif(spec, detailFactor)
        JacketMotif.CAPE_BEACON -> drawCapeBeaconMotif(spec, detailFactor)
    }
}

/** 构图 1：海湾地平线（落日、岬角、潮汐波影） */
private fun DrawScope.drawCoveHorizonMotif(spec: JacketSpec, detailFactor: Float) {
    val p = spec.palette
    val s = JACKET_CANVAS_SIZE
    val horizonY = s * (0.54f + spec.secondaryOffset * 0.05f)
    val sunCenter = Offset(s * (0.60f + spec.primaryOffset * 0.14f), horizonY - 16f)

    // 天空
    drawRect(
        brush = Brush.verticalGradient(
            colorStops = arrayOf(
                0.00f to p.deep,
                0.48f to p.mid,
                0.85f to p.accent.copy(alpha = 0.78f),
                1.00f to p.highlight,
            ),
            startY = 0f,
            endY = horizonY + 8f,
        ),
        size = Size(s, horizonY + 8f),
    )

    // 落日光晕与圆盘
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(p.sun.copy(alpha = 0.55f), Color.Transparent),
            center = sunCenter,
            radius = 66f,
        ),
        radius = 66f,
        center = sunCenter,
    )
    drawCircle(
        brush = Brush.verticalGradient(
            colors = listOf(p.highlight, p.sun),
            startY = sunCenter.y - 26f,
            endY = sunCenter.y + 26f,
        ),
        radius = 25f,
        center = sunCenter,
    )

    // 海面
    drawRect(
        brush = Brush.verticalGradient(
            colors = listOf(p.mid, p.deep),
            startY = horizonY,
            endY = s,
        ),
        topLeft = Offset(0f, horizonY),
        size = Size(s, s - horizonY),
    )

    // 左侧岬角
    val cape = Path().apply {
        moveTo(0f, horizonY + 14f)
        lineTo(0f, horizonY - 38f)
        cubicTo(s * 0.20f, horizonY - 40f, s * 0.36f, horizonY - 8f, s * 0.54f, horizonY + 8f)
        cubicTo(s * 0.32f, horizonY + 12f, s * 0.16f, horizonY + 14f, 0f, horizonY + 14f)
        close()
    }
    drawPath(path = cape, color = p.deep)

    // 前景潮汐曲线
    val wave1 = Path().apply {
        moveTo(0f, s)
        lineTo(0f, horizonY + 34f)
        cubicTo(s * 0.34f, horizonY + 18f, s * 0.64f, horizonY + 52f, s, horizonY + 32f)
        lineTo(s, s)
        close()
    }
    drawPath(
        path = wave1,
        brush = Brush.verticalGradient(
            colors = listOf(p.accent.copy(alpha = 0.38f), p.deep),
            startY = horizonY + 22f,
            endY = s,
        ),
    )

    val waveStroke = Path().apply {
        moveTo(0f, horizonY + 34f)
        cubicTo(s * 0.34f, horizonY + 18f, s * 0.64f, horizonY + 52f, s, horizonY + 32f)
    }
    drawPath(
        path = waveStroke,
        color = p.highlight.copy(alpha = 0.55f),
        style = Stroke(width = 2.2f, cap = StrokeCap.Round),
    )

    // 水面光影细纹
    val shimmerCount = if (detailFactor > 0.25f) 5 else 3
    for (i in 0 until shimmerCount) {
        val dy = 8f + i * 7.5f
        val halfW = (34f - i * 5.5f).coerceAtLeast(8f)
        drawLine(
            color = p.sun.copy(alpha = (0.62f - i * 0.10f).coerceAtLeast(0.18f)),
            start = Offset(sunCenter.x - halfW, horizonY + dy),
            end = Offset(sunCenter.x + halfW, horizonY + dy),
            strokeWidth = 2.4f,
            cap = StrokeCap.Round,
        )
    }
}

/** 构图 2：黑胶日蚀（巨幅唱片弧线与暖阳交叠） */
private fun DrawScope.drawVinylEclipseMotif(spec: JacketSpec, detailFactor: Float) {
    val p = spec.palette
    val s = JACKET_CANVAS_SIZE

    // 深邃渐变底
    drawRect(
        brush = Brush.linearGradient(
            colors = listOf(p.deep, p.mid),
            start = Offset(0f, 0f),
            end = Offset(s, s),
        ),
        size = Size(s, s),
    )

    // 偏心暖阳大圆
    val orbCenter = Offset(s * (0.34f + spec.primaryOffset * 0.08f), s * (0.36f + spec.secondaryOffset * 0.06f))
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(p.highlight, p.sun, p.sun.copy(alpha = 0.0f)),
            center = orbCenter,
            radius = 74f,
        ),
        radius = 74f,
        center = orbCenter,
    )
    drawCircle(
        brush = Brush.linearGradient(
            colors = listOf(p.highlight, p.sun),
            start = Offset(orbCenter.x - 36f, orbCenter.y - 36f),
            end = Offset(orbCenter.x + 36f, orbCenter.y + 36f),
        ),
        radius = 38f,
        center = orbCenter,
    )

    // 右下大尺度黑胶弧盘
    val discCenter = Offset(s * 0.78f, s * 0.72f)
    val discRadius = 96f
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(p.mid, p.deep),
            center = discCenter,
            radius = discRadius,
        ),
        radius = discRadius,
        center = discCenter,
    )

    // 黑胶亮色外环与中心芯
    drawCircle(
        color = p.accent.copy(alpha = 0.72f),
        radius = discRadius - 1.5f,
        center = discCenter,
        style = Stroke(width = 3.0f),
    )
    drawCircle(
        color = p.accent,
        radius = 28f,
        center = discCenter,
    )
    drawCircle(
        color = p.deep,
        radius = 8f,
        center = discCenter,
    )

    // 唱片同心密纹（大尺寸时展现更密集的艺术沟槽）
    val grooveStep = if (detailFactor > 0.35f) 8.5f else 16f
    var r = 40f
    while (r < discRadius - 8f) {
        drawCircle(
            color = p.highlight.copy(alpha = 0.18f + detailFactor * 0.10f),
            radius = r,
            center = discCenter,
            style = Stroke(width = 1.2f),
        )
        r += grooveStep
    }
}

/** 构图 3：层叠潮汐（流动等高波带与浮动明月/落日） */
private fun DrawScope.drawTidalRibbonsMotif(spec: JacketSpec, detailFactor: Float) {
    val p = spec.palette
    val s = JACKET_CANVAS_SIZE

    drawRect(
        brush = Brush.verticalGradient(
            colors = listOf(p.deep, p.mid),
            startY = 0f,
            endY = s,
        ),
        size = Size(s, s),
    )

    // 顶部留白区悬挂暖阳
    val sunCenter = Offset(s * (0.70f + spec.primaryOffset * 0.12f), s * 0.25f)
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(p.highlight, p.sun),
            center = sunCenter,
            radius = 24f,
        ),
        radius = 24f,
        center = sunCenter,
    )

    // 4 层流畅有机潮汐波带
    val layers = listOf(
        Triple(0.42f, p.accent.copy(alpha = 0.48f), 18f),
        Triple(0.56f, p.mid, 22f),
        Triple(0.70f, p.accent.copy(alpha = 0.72f), 16f),
        Triple(0.83f, p.deep, 14f),
    )
    for (idx in layers.indices) {
        val (baseRatio, fillColor, amp) = layers[idx]
        val baseY = s * baseRatio
        val phase = spec.wavePhase + idx * 1.15f
        val c1y = baseY - sin(phase) * amp
        val c2y = baseY + cos(phase) * amp

        val ribbon = Path().apply {
            moveTo(0f, s)
            lineTo(0f, baseY + sin(phase * 0.7f) * 8f)
            cubicTo(s * 0.34f, c1y, s * 0.66f, c2y, s, baseY - cos(phase * 0.7f) * 8f)
            lineTo(s, s)
            close()
        }
        drawPath(path = ribbon, color = fillColor)

        val crest = Path().apply {
            moveTo(0f, baseY + sin(phase * 0.7f) * 8f)
            cubicTo(s * 0.34f, c1y, s * 0.66f, c2y, s, baseY - cos(phase * 0.7f) * 8f)
        }
        drawPath(
            path = crest,
            color = p.highlight.copy(alpha = 0.38f + detailFactor * 0.18f),
            style = Stroke(width = 1.8f, cap = StrokeCap.Round),
        )
    }
}

/** 构图 4：港湾拱窗（现代留白拱门框景海湾与落日） */
private fun DrawScope.drawCoastalArchMotif(spec: JacketSpec, detailFactor: Float) {
    val p = spec.palette
    val s = JACKET_CANVAS_SIZE

    // 现代留白外框底色
    drawRect(
        brush = Brush.verticalGradient(
            colors = listOf(p.deep, Color(0xFF061613).copy(alpha = 0.85f)),
            startY = 0f,
            endY = s,
        ),
        size = Size(s, s),
    )

    val archLeft = 32f
    val archRight = s - 32f
    val archTop = 26f
    val archBottom = s - 22f
    val archRadius = (archRight - archLeft) * 0.5f

    val archPath = Path().apply {
        moveTo(archLeft, archBottom)
        lineTo(archLeft, archTop + archRadius)
        arcTo(
            rect = Rect(archLeft, archTop, archRight, archTop + archRadius * 2f),
            startAngleDegrees = 180f,
            sweepAngleDegrees = 180f,
            forceMoveTo = false,
        )
        lineTo(archRight, archBottom)
        close()
    }

    clipPath(archPath) {
        val horizonY = s * 0.58f
        // 拱窗内天空
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(p.mid, p.accent, p.highlight),
                startY = archTop,
                endY = horizonY,
            ),
            topLeft = Offset(archLeft, archTop),
            size = Size(archRight - archLeft, horizonY - archTop),
        )

        // 拱窗内落日
        val sunCenter = Offset(s * (0.50f + spec.primaryOffset * 0.10f), horizonY - 14f)
        drawCircle(
            brush = Brush.verticalGradient(
                colors = listOf(p.highlight, p.sun),
                startY = sunCenter.y - 24f,
                endY = sunCenter.y + 24f,
            ),
            radius = 24f,
            center = sunCenter,
        )

        // 拱窗内海面与曲线潮浪
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(p.mid, p.deep),
                startY = horizonY,
                endY = archBottom,
            ),
            topLeft = Offset(archLeft, horizonY),
            size = Size(archRight - archLeft, archBottom - horizonY),
        )

        val coveWave = Path().apply {
            moveTo(archLeft, archBottom)
            lineTo(archLeft, horizonY + 18f)
            cubicTo(
                s * 0.42f, horizonY + 8f,
                s * 0.60f, horizonY + 28f,
                archRight, horizonY + 14f,
            )
            lineTo(archRight, archBottom)
            close()
        }
        drawPath(path = coveWave, color = p.deep.copy(alpha = 0.78f))
    }

    // 精致拱门双线描边
    drawPath(
        path = archPath,
        color = p.accent.copy(alpha = 0.65f),
        style = Stroke(width = 2.2f),
    )
    if (detailFactor > 0.2f) {
        val outerArch = Path().apply {
            val pad = 7f
            val r = archRadius + pad
            moveTo(archLeft - pad, archBottom + pad * 0.6f)
            lineTo(archLeft - pad, archTop - pad + r)
            arcTo(
                rect = Rect(archLeft - pad, archTop - pad, archRight + pad, archTop - pad + r * 2f),
                startAngleDegrees = 180f,
                sweepAngleDegrees = 180f,
                forceMoveTo = false,
            )
            lineTo(archRight + pad, archBottom + pad * 0.6f)
        }
        drawPath(
            path = outerArch,
            color = p.highlight.copy(alpha = 0.24f * detailFactor),
            style = Stroke(width = 1.1f, cap = StrokeCap.Round),
        )
    }
}

/** 构图 5：声波唱片（交叠半透明几何圆盘与平静海平线） */
private fun DrawScope.drawResonantDiscsMotif(spec: JacketSpec, detailFactor: Float) {
    val p = spec.palette
    val s = JACKET_CANVAS_SIZE

    drawRect(
        brush = Brush.linearGradient(
            colors = listOf(p.deep, p.mid),
            start = Offset(0f, 0f),
            end = Offset(s, s),
        ),
        size = Size(s, s),
    )

    val c1 = Offset(s * (0.40f + spec.primaryOffset * 0.08f), s * 0.44f)
    val c2 = Offset(s * (0.64f - spec.primaryOffset * 0.06f), s * 0.50f)

    // 后景半透明薄荷唱片圆
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(p.accent.copy(alpha = 0.85f), p.mid.copy(alpha = 0.25f)),
            center = c1,
            radius = 58f,
        ),
        radius = 58f,
        center = c1,
    )

    // 前景暖金唱片圆
    drawCircle(
        brush = Brush.linearGradient(
            colors = listOf(p.highlight, p.sun),
            start = Offset(c2.x - 42f, c2.y - 42f),
            end = Offset(c2.x + 42f, c2.y + 42f),
        ),
        radius = 42f,
        center = c2,
    )

    // 中心唱片孔与呼应环
    drawCircle(
        color = p.deep,
        radius = 11f,
        center = c2,
    )
    drawCircle(
        color = p.highlight.copy(alpha = 0.65f),
        radius = 58f,
        center = c1,
        style = Stroke(width = 1.8f),
    )

    // 下部平静海面带（切分空间，带来呼吸留白）
    val seaTop = s * 0.74f
    drawRect(
        color = p.deep.copy(alpha = 0.88f),
        topLeft = Offset(0f, seaTop),
        size = Size(s, s - seaTop),
    )
    drawLine(
        color = p.highlight.copy(alpha = 0.55f),
        start = Offset(0f, seaTop),
        end = Offset(s, seaTop),
        strokeWidth = 1.8f,
    )

    if (detailFactor > 0.2f) {
        for (i in 1..3) {
            drawCircle(
                color = p.highlight.copy(alpha = 0.16f * detailFactor),
                radius = 58f + i * 11f,
                center = c1,
                style = Stroke(width = 1.0f),
            )
        }
    }
}

/** 构图 6：岬角微光（斜向灯塔光束与静谧海湾） */
private fun DrawScope.drawCapeBeaconMotif(spec: JacketSpec, detailFactor: Float) {
    val p = spec.palette
    val s = JACKET_CANVAS_SIZE
    val horizonY = s * 0.62f

    // 暮色天空
    drawRect(
        brush = Brush.verticalGradient(
            colors = listOf(p.deep, p.mid),
            startY = 0f,
            endY = horizonY,
        ),
        size = Size(s, horizonY),
    )

    // 岬角微光扇形光束
    val beaconOrigin = Offset(s * 0.26f, horizonY - 24f)
    val beamPath = Path().apply {
        moveTo(beaconOrigin.x, beaconOrigin.y)
        lineTo(s, s * (0.06f + spec.secondaryOffset * 0.08f))
        lineTo(s, s * (0.44f + spec.secondaryOffset * 0.08f))
        close()
    }
    drawPath(
        path = beamPath,
        brush = Brush.linearGradient(
            colors = listOf(
                p.highlight.copy(alpha = 0.72f),
                p.sun.copy(alpha = 0.34f),
                Color.Transparent,
            ),
            start = beaconOrigin,
            end = Offset(s, s * 0.26f),
        ),
    )

    // 光源点
    drawCircle(
        color = p.highlight,
        radius = 7.5f,
        center = beaconOrigin,
    )

    // 左侧岬角与极简灯塔柱
    val cape = Path().apply {
        moveTo(0f, horizonY + 12f)
        lineTo(0f, horizonY - 12f)
        cubicTo(
            s * 0.14f, horizonY - 15f,
            s * 0.30f, horizonY - 9f,
            s * 0.44f, horizonY + 4f,
        )
        lineTo(s * 0.44f, horizonY + 12f)
        close()
    }
    drawPath(path = cape, color = p.deep)
    drawLine(
        color = p.accent,
        start = Offset(beaconOrigin.x, horizonY - 10f),
        end = Offset(beaconOrigin.x, beaconOrigin.y + 5f),
        strokeWidth = 5.5f,
        cap = StrokeCap.Round,
    )

    // 下方海面与水平潮线
    drawRect(
        brush = Brush.verticalGradient(
            colors = listOf(p.mid.copy(alpha = 0.85f), p.deep),
            startY = horizonY,
            endY = s,
        ),
        topLeft = Offset(0f, horizonY),
        size = Size(s, s - horizonY),
    )

    val lineCount = if (detailFactor > 0.25f) 4 else 2
    for (i in 0 until lineCount) {
        val y = horizonY + 14f + i * 15f
        val startX = s * (0.14f + i * 0.08f)
        val endX = s * (0.86f - i * 0.06f)
        drawLine(
            color = p.accent.copy(alpha = 0.46f - i * 0.09f),
            start = Offset(startX, y),
            end = Offset(endX, y),
            strokeWidth = 2.0f,
            cap = StrokeCap.Round,
        )
    }
}

/** 实体唱片封套通用质感修饰（左侧书脊折痕、大尺寸黑胶压印环、深浅背景自适应边缘） */
private fun DrawScope.drawJacketTactileFinish(
    palette: JacketPalette,
    detailFactor: Float,
    isDark: Boolean,
) {
    val s = JACKET_CANVAS_SIZE

    // 左侧纸质封套书脊折光
    drawRect(
        brush = Brush.horizontalGradient(
            colorStops = arrayOf(
                0.0f to Color.White.copy(alpha = 0.18f),
                0.6f to Color.White.copy(alpha = 0.04f),
                1.0f to Color.Transparent,
            ),
            startX = 0f,
            endX = 9f,
        ),
        size = Size(9f, s),
    )

    // 大尺寸（如 320dp 播放页）呈现极柔和的实体黑胶封套环形压印
    if (detailFactor > 0.05f) {
        drawCircle(
            color = palette.highlight.copy(alpha = 0.09f * detailFactor),
            radius = s * 0.44f,
            center = Offset(s * 0.5f, s * 0.5f),
            style = Stroke(width = 1.2f),
        )
    }

    // 自适应深浅界面的极细内描边，确保深色封套在暗色模式、浅色封套在亮色模式下边缘利落
    drawRect(
        color = if (isDark) {
            Color(0xFFE6FFF6).copy(alpha = 0.16f)
        } else {
            Color(0xFF0A241D).copy(alpha = 0.12f)
        },
        topLeft = Offset(0.75f, 0.75f),
        size = Size(s - 1.5f, s - 1.5f),
        style = Stroke(width = 1.5f),
    )
}
