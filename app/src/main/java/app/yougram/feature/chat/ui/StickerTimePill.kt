package app.yougram.feature.chat.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.yougram.core.ui.DeviceTier
import app.yougram.core.ui.rememberDeviceTier
import kotlin.math.ceil

/** Радиус размытия под «таблеткой» времени, в пикселях. */
private const val PillBlurPx = 12f

/** Источник размытия для плашек, которые лежат поверх обоев (например, дата в чате). */
val LocalPillBackdrop = staticCompositionLocalOf<PillBackdrop?> { null }

/** Копия медиа под «таблеткой»: [layer] пишется самим медиа, [origin] — его позиция в окне. */
@Stable
class PillBackdrop(val layer: GraphicsLayer) {
    var origin by mutableStateOf(Offset.Zero)
}

@Composable
fun rememberPillBackdrop(): PillBackdrop {
    val layer = rememberGraphicsLayer()
    return remember(layer) { PillBackdrop(layer) }
}

/** Помечает медиа как источник для размытия. Саму «таблетку» внутрь класть нельзя (рекурсия слоя). */
@Composable
fun Modifier.pillSource(backdrop: PillBackdrop): Modifier {
    if (rememberDeviceTier() == DeviceTier.Low) return this
    return this
        .onGloballyPositioned { backdrop.origin = it.positionInRoot() }
        .drawWithContent {
            backdrop.layer.record { this@drawWithContent.drawContent() }
            drawLayer(backdrop.layer)
        }
}

/** Размытая копия медиа под «таблеткой» (радиус [PillBlurPx] px). Рисуется до подкраски Surface. */
@Composable
fun Modifier.pillBlur(backdrop: PillBackdrop, radiusPx: Float = PillBlurPx): Modifier {
    if (rememberDeviceTier() == DeviceTier.Low) return this
    val blurLayer = rememberGraphicsLayer()
    var myOrigin by remember { mutableStateOf(Offset.Zero) }
    SideEffect { blurLayer.renderEffect = BlurEffect(radiusPx, radiusPx, TileMode.Clamp) }
    return this
        .onGloballyPositioned { myOrigin = it.positionInRoot() }
        .clip(CircleShape)
        .drawBehind {
            val src = backdrop.layer
            if (src.isReleased || src.size == IntSize.Zero) return@drawBehind
            // Запас вокруг таблетки, чтобы края размывались настоящими пикселями, а не растягивались.
            val pad = ceil(radiusPx * 3f)
            val delta = backdrop.origin - myOrigin
            val w = ceil(size.width + pad * 2).toInt().coerceAtLeast(1)
            val h = ceil(size.height + pad * 2).toInt().coerceAtLeast(1)
            runCatching {
                blurLayer.record(this, layoutDirection, IntSize(w, h)) {
                    translate(delta.x + pad, delta.y + pad) { drawLayer(src) }
                }
                translate(-pad, -pad) { drawLayer(blurLayer) }
            }
        }
}

/** Время сообщения поверх стикера без пузыря: полупрозрачная «таблетка» с лёгким размытием медиа под ней. */
@Composable
fun StickerTimePill(
    time: String,
    edited: Boolean,
    showTicks: Boolean,
    read: Boolean,
    modifier: Modifier = Modifier,
    backdrop: PillBackdrop? = null,
) {
    Surface(
        modifier = if (backdrop != null) modifier.pillBlur(backdrop) else modifier,
        shape = CircleShape,
        color = Color.Black.copy(alpha = 0.38f),
        contentColor = Color.White,
    ) {
        Row(
            Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (edited) {
                Text("изм.", style = MaterialTheme.typography.labelSmall)
                Spacer(Modifier.width(4.dp))
            }
            Text(time, style = MaterialTheme.typography.labelSmall)
            if (showTicks) {
                Spacer(Modifier.width(4.dp))
                Icon(
                    if (read) Icons.Filled.DoneAll else Icons.Filled.Done,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
    }
}
