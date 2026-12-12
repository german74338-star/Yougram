package app.yougram.navbar

import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect as PlatformRenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader as PlatformShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.min

private const val LIQUID_AGSL = """
uniform shader content;
uniform float2 size;
uniform float4 cornerRadii;
uniform float refractionHeight;
uniform float refractionAmount;

float radiusAt(float2 p, float4 r) {
    if (p.x >= 0.0) { return p.y <= 0.0 ? r.y : r.z; }
    return p.y <= 0.0 ? r.x : r.w;
}
float sdRoundedRect(float2 p, float2 halfSize, float radius) {
    float2 q = abs(p) - (halfSize - float2(radius));
    return length(max(q, 0.0)) - radius + min(max(q.x, q.y), 0.0);
}
// Нормаль к границе (наружу). Без NaN в точке q == 0.
float2 gradSd(float2 p, float2 halfSize, float radius) {
    float2 q = abs(p) - (halfSize - float2(radius));
    float2 m = max(q, 0.0);
    float l = length(m);
    if (l > 0.0001) return sign(p) * (m / l);
    float gx = step(q.y, q.x);
    return sign(p) * float2(gx, 1.0 - gx);
}
half4 main(float2 coord) {
    float2 halfSize = size * 0.5;
    float2 p = coord - halfSize;
    float radius = radiusAt(p, cornerRadii);
    float sd = sdRoundedRect(p, halfSize, radius);
    float inside = max(-sd, 0.0);
    if (inside >= refractionHeight) return content.eval(coord);

    float gr = min(radius * 1.5, min(halfSize.x, halfSize.y));
    float2 grad = gradSd(p, halfSize, gr);

    // Профиль линзы: у самого края сильный «заворот» фона внутрь, к центру плавно сходит на нет.
    float x = 1.0 - inside / refractionHeight;
    float d = (1.0 - sqrt(1.0 - x * x)) * refractionAmount;
    float2 off = grad * d;

    return content.eval(coord + off);
}"""

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class LiquidFx {
    private val shader = RuntimeShader(LIQUID_AGSL)
    private var key: List<Any>? = null

    fun update(layer: GraphicsLayer, w: Float, h: Float, radii: FloatArray, blurPx: Float, heightPx: Float, amountPx: Float) {
        val k = listOf<Any>(w, h, radii.toList(), blurPx, heightPx, amountPx)
        if (k == key) return
        key = k
        shader.setFloatUniform("size", w, h)
        shader.setFloatUniform("cornerRadii", radii)
        shader.setFloatUniform("refractionHeight", heightPx)
        shader.setFloatUniform("refractionAmount", -amountPx)
        val lens = PlatformRenderEffect.createRuntimeShaderEffect(shader, "content")
        var inner = PlatformRenderEffect.createColorFilterEffect(
            ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(1.5f) })
        )
        if (blurPx > 0.5f) {
            inner = PlatformRenderEffect.createChainEffect(
                inner, PlatformRenderEffect.createBlurEffect(blurPx, blurPx, PlatformShader.TileMode.CLAMP)
            )
        }
        layer.renderEffect = PlatformRenderEffect.createChainEffect(lens, inner).asComposeRenderEffect()
        layer.clip = true
    }
}

/** Размытие жидкого стекла по умолчанию, dp. */
const val DEFAULT_LIQUID_BLUR_DP = 3f

val liquidGlassSupported: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

/**
 * Жидкое стекло: копия экрана [source] с лёгким размытием, насыщением и линзовым преломлением у краёв формы,
 * поверх — лёгкая подкраска и блик по контуру. На Android < 13 ничего не меняет.
 */
@Composable
fun Modifier.liquidGlass(
    source: GraphicsLayer,
    sourceOffset: () -> Offset,
    shape: Shape,
    tint: Color,
    tintAlpha: Float,
    showBackdrop: Boolean = true,
    /** Сила размытия фона внутри стекла, dp (0 — без размытия). */
    blurDp: Float = DEFAULT_LIQUID_BLUR_DP,
): Modifier {
    if (!liquidGlassSupported) return this
    return liquidGlassApi33(source, sourceOffset, shape, tint, tintAlpha, showBackdrop, blurDp)
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun Modifier.liquidGlassApi33(
    source: GraphicsLayer,
    sourceOffset: () -> Offset,
    shape: Shape,
    tint: Color,
    tintAlpha: Float,
    showBackdrop: Boolean,
    blurDp: Float,
): Modifier {
    val panel = rememberGraphicsLayer()
    val fx = remember { LiquidFx() }
    var myOffset by remember { mutableStateOf(Offset.Zero) }

    return this
        .onGloballyPositioned { myOffset = it.positionInRoot() }
        .clip(shape)
        .drawBehind {
            val w = size.width.toInt()
            val h = size.height.toInt()
            val outline = shape.createOutline(size, layoutDirection, this)
            if (showBackdrop && w > 0 && h > 0 && !source.isReleased && source.size != IntSize.Zero) {
                val half = min(size.width, size.height) / 2f
                val radii = if (outline is Outline.Rounded) {
                    val r = outline.roundRect
                    floatArrayOf(
                        r.topLeftCornerRadius.x, r.topRightCornerRadius.x,
                        r.bottomRightCornerRadius.x, r.bottomLeftCornerRadius.x,
                    ).also { for (i in it.indices) it[i] = it[i].coerceAtMost(half) }
                } else floatArrayOf(0f, 0f, 0f, 0f)
                val heightPx = min(half, 16.dp.toPx())
                fx.update(panel, size.width, size.height, radii, blurDp.dp.toPx(), heightPx, heightPx * 1.8f)
                val delta = sourceOffset() - myOffset
                runCatching {
                    panel.record(this, layoutDirection, IntSize(w, h)) {
                        translate(delta.x, delta.y) { drawLayer(source) }
                    }
                    drawLayer(panel)
                }
            }
            drawRect(tint.copy(alpha = tintAlpha))
        }
}