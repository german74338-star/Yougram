package app.yougram.core.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.sqrt
import kotlin.random.Random

/** Частицы «пыли»: пиксели снимка сообщения, которые разлетаются вправо при удалении. */
class DustParticles(
    val n: Int,
    val x: FloatArray,
    val y: FloatArray,
    val color: IntArray,
    val vx: FloatArray,
    val vy: FloatArray,
    val delay: FloatArray,
    val cell: Float,
)

/** Разбирает снимок на частицы (в фоне). Задержка растёт слева направо — сообщение «осыпается» по волне. */
suspend fun buildDust(bmp: ImageBitmap, toLeft: Boolean = false): DustParticles? = withContext(Dispatchers.Default) {
    val w = bmp.width
    val h = bmp.height
    if (w <= 0 || h <= 0) return@withContext null
    val map = bmp.toPixelMap()
    val step = max(2, ceil(sqrt(w.toDouble() * h / 3500.0)).toInt())
    val cap = (w / step + 1) * (h / step + 1)
    val xs = FloatArray(cap); val ys = FloatArray(cap); val cs = IntArray(cap)
    val vxs = FloatArray(cap); val vys = FloatArray(cap); val ds = FloatArray(cap)
    val rnd = Random(w * 31 + h)
    val dir = if (toLeft) -1f else 1f
    var n = 0
    var yy = 0
    while (yy < h) {
        var xx = 0
        while (xx < w) {
            val c = map[xx, yy]
            if (c.alpha > 0.1f) {
                xs[n] = xx.toFloat(); ys[n] = yy.toFloat()
                cs[n] = c.toArgb()
                vxs[n] = dir * (0.35f + rnd.nextFloat() * 0.9f)
                vys[n] = (rnd.nextFloat() - 0.65f) * 0.5f
                ds[n] = 0.45f * (if (toLeft) 1f - xx.toFloat() / w else xx.toFloat() / w) + rnd.nextFloat() * 0.05f
                n++
            }
            xx += step
        }
        yy += step
    }
    if (n == 0) null else DustParticles(n, xs, ys, cs, vxs, vys, ds, step.toFloat())
}

/** Рисует частицы при прогрессе p∈[0,1]: летят вправо, чуть вверх, мельчают и гаснут. */
fun DrawScope.drawDust(d: DustParticles, p: Float) {
    val dist = 150.dp.toPx()
    for (i in 0 until d.n) {
        val t = ((p - d.delay[i]) / 0.5f).coerceIn(0f, 1f)
        val a = 1f - t * t
        if (a <= 0.01f) continue
        val c = Color(d.color[i])
        val s = d.cell * (1f - 0.5f * t)
        drawRect(
            c.copy(alpha = c.alpha * a),
            Offset(d.x[i] + d.vx[i] * dist * t, d.y[i] + d.vy[i] * dist * t),
            Size(s, s),
        )
    }
}

/** Сколько длится эффект «пыли» по умолчанию (совпадает с удалением сообщений). */
const val DUST_VANISH_MS = 650

/**
 * Общий эффект удаления: пока [vanishing] = true, элемент снимается в картинку и рассыпается
 * на частицы, которые разлетаются вправо. Вешается на любой элемент списка/экрана — так удаление
 * выглядит одинаково по всему клиенту. После окончания анимации элемент нужно убрать самому.
 * При отключённых анимациях (слабое устройство / системная настройка) эффект не включается.
 */
fun Modifier.dustVanish(vanishing: Boolean, durationMs: Int = DUST_VANISH_MS, toLeft: Boolean = false): Modifier = composed {
    val reduce = rememberReduceMotion()
    val layer = rememberGraphicsLayer()
    var dust by remember { mutableStateOf<DustParticles?>(null) }
    var capturing by remember { mutableStateOf(false) }
    val progress = remember { Animatable(0f) }
    LaunchedEffect(vanishing, reduce) {
        if (!vanishing || reduce) {
            dust = null
            progress.snapTo(0f)
            return@LaunchedEffect
        }
        capturing = true
        withFrameNanos { }
        withFrameNanos { }
        val bmp = runCatching { layer.toImageBitmap() }.getOrNull()
        val built = bmp?.let { buildDust(it, toLeft) }
        dust = built
        capturing = false
        if (built != null) {
            progress.animateTo(1f, tween((durationMs - 60).coerceAtLeast(100), easing = LinearEasing))
        }
    }
    Modifier.drawWithContent {
        val d = dust
        if (d != null) {
            drawDust(d, progress.value)
        } else if (capturing) {
            layer.record { this@drawWithContent.drawContent() }
            drawLayer(layer)
        } else {
            drawContent()
        }
    }
}


/**
 * Разбирает «разницу» между полем с текстом и тем же полем после очистки: в частицы попадают только
 * пиксели текста, а контейнер, рамка и фон поля остаются на месте. Ячейка мельче, чем у [buildDust], —
 * иначе буквы превращаются в крупные квадраты.
 */
suspend fun buildDustDiff(old: ImageBitmap, new: ImageBitmap?): DustParticles? = withContext(Dispatchers.Default) {
    val w = old.width
    val h = old.height
    if (w <= 0 || h <= 0) return@withContext null
    val a = old.toPixelMap()
    val b = new?.toPixelMap()
    val step = max(2, ceil(sqrt(w.toDouble() * h / 20000.0)).toInt())
    val cap = (w / step + 1) * (h / step + 1)
    val xs = FloatArray(cap); val ys = FloatArray(cap); val cs = IntArray(cap)
    val vxs = FloatArray(cap); val vys = FloatArray(cap); val ds = FloatArray(cap)
    val rnd = Random(w * 31 + h)
    var n = 0
    var yy = 0
    while (yy < h) {
        var xx = 0
        while (xx < w) {
            val c = a[xx, yy]
            if (c.alpha > 0.1f) {
                val d = if (b != null && xx < b.width && yy < b.height) b[xx, yy] else null
                val same = d != null &&
                    kotlin.math.abs(c.red - d.red) + kotlin.math.abs(c.green - d.green) +
                    kotlin.math.abs(c.blue - d.blue) + kotlin.math.abs(c.alpha - d.alpha) < 0.25f
                if (!same) {
                    xs[n] = xx.toFloat(); ys[n] = yy.toFloat()
                    cs[n] = c.toArgb()
                    vxs[n] = 0.35f + rnd.nextFloat() * 0.9f
                    vys[n] = (rnd.nextFloat() - 0.65f) * 0.5f
                    ds[n] = 0.45f * xx.toFloat() / w + rnd.nextFloat() * 0.05f
                    n++
                }
            }
            xx += step
        }
        yy += step
    }
    if (n == 0) null else DustParticles(n, xs, ys, cs, vxs, vys, ds, step.toFloat())
}

/**
 * Эффект «пыли» для текста в поле ввода: когда текст исчезает целиком (очистка, отправка, удаление
 * выделенного), прежний текст рассыпается на частицы и разлетается вправо. Контейнер поля не трогается.
 * Вешается на любое текстовое поле, [text] — его текущее значение. При отключённых анимациях не работает.
 */
fun Modifier.dustOnClear(text: String, durationMs: Int = DUST_VANISH_MS): Modifier = composed {
    val reduce = rememberReduceMotion()
    val before = rememberGraphicsLayer() // последний кадр поля с текстом
    val after = rememberGraphicsLayer()  // кадр поля сразу после очистки
    val armed = remember { BooleanArray(1) } // true, пока в `before` лежит кадр с текстом
    var dust by remember { mutableStateOf<DustParticles?>(null) }
    val progress = remember { Animatable(0f) }
    val empty = text.isEmpty()
    LaunchedEffect(empty, reduce) {
        if (!empty) {
            dust = null
            progress.snapTo(0f)
            return@LaunchedEffect
        }
        if (reduce || !armed[0]) {
            armed[0] = false
            return@LaunchedEffect
        }
        withFrameNanos { }
        withFrameNanos { }
        val old = runCatching { before.toImageBitmap() }.getOrNull()
        val new = runCatching { after.toImageBitmap() }.getOrNull()
        armed[0] = false
        val built = old?.let { buildDustDiff(it, new) }
        dust = built
        if (built != null) {
            progress.animateTo(1f, tween((durationMs - 60).coerceAtLeast(100), easing = LinearEasing))
        }
    }
    Modifier.drawWithContent {
        if (reduce) {
            drawContent()
            return@drawWithContent
        }
        if (!empty) {
            // Пока текст есть, кадр поля пишется в слой: после очистки в нём остаётся старый текст.
            before.record { this@drawWithContent.drawContent() }
            drawLayer(before)
            armed[0] = true
        } else if (armed[0]) {
            after.record { this@drawWithContent.drawContent() }
            drawLayer(after)
        } else {
            drawContent()
        }
        dust?.let { drawDust(it, progress.value) }
    }
}
