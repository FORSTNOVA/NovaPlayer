package com.novaplayer.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens

private val LocalGlass = staticCompositionLocalOf<Backdrop> { error("GlassScene required") }

@Composable
internal fun GlassScene(dark: Boolean, content: @Composable () -> Unit) {
    val layer = rememberLayerBackdrop()
    val base = MaterialTheme.colorScheme.background
    Box(Modifier.fillMaxSize()) {
        Canvas(Modifier.matchParentSize().layerBackdrop(layer)) {
            val w = size.width
            val h = size.height
            drawRect(base)
            fun glow(x: Float, y: Float, color: Color) {
                drawRect(Brush.radialGradient(
                    listOf(color, color.copy(alpha = 0f)),
                    Offset(w * x, h * y), size.maxDimension * .64f
                ))
            }
            glow(.04f, .03f, if (dark) Color(0xFF136069) else Color(0xFF93EBE1))
            glow(.97f, .32f, if (dark) Color(0xFF393779) else Color(0xFFC7C4FF))
            glow(.16f, .92f, if (dark) Color(0xFF113C5A) else Color(0xFFBCDFFF))
            repeat(9) { i ->
                val path = Path().apply {
                    moveTo(0f, h * (.28f + i * .025f))
                    cubicTo(w * .42f, h * (.12f + i * .018f),
                        w * .53f, h * (.84f - i * .035f), w, h * (.61f - i * .032f))
                }
                drawPath(path, Color.White.copy(alpha = if (dark) .055f else .22f), style = Stroke(1.dp.toPx()))
            }
        }
        CompositionLocalProvider(LocalGlass provides layer, content = content)
    }
}

// Only fixed controls sample the scene. Scrolling rows share a lightweight translucent finish.
@Composable
internal fun Modifier.glass(radius: Dp): Modifier {
    val shape = RoundedCornerShape(radius)
    val surface = MaterialTheme.colorScheme.surface
    val tint = surface.copy(alpha = if (surface.luminance() < .5f) .52f else .42f)
    return drawBackdrop(
        backdrop = LocalGlass.current,
        shape = { shape },
        effects = {
            blur(5.dp.toPx())
            lens(10.dp.toPx(), 16.dp.toPx())
        },
        onDrawSurface = {
            drawRect(tint)
            drawRect(Brush.linearGradient(listOf(Color.White.copy(.16f), Color.Transparent)))
        }
    ).clip(shape)
}

@Composable
internal fun Modifier.frost(radius: Dp): Modifier {
    val shape = RoundedCornerShape(radius)
    return clip(shape)
        .background(MaterialTheme.colorScheme.surface.copy(alpha = .58f))
        .border(1.dp, Color.White.copy(.26f), shape)
}
