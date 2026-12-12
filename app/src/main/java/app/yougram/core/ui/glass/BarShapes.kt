package app.yougram.core.ui.glass

import android.os.Build
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.offset
import app.yougram.core.settings.GlassSettings
import app.yougram.core.ui.DeviceTier
import app.yougram.core.ui.rememberDeviceTier

/** Единая форма верхних панелей на всех экранах: скруглены снизу. */
val TopBarShape = RoundedCornerShape(bottomStart = 24.dp, bottomEnd = 24.dp)

/** Форма плавающей верхней панели (жидкое стекло): скруглена со всех сторон. */
val FloatingTopBarShape = RoundedCornerShape(28.dp)

/** Отступ плавающей панели от боковых краёв экрана. */
val FloatingTopBarMargin = 10.dp

/** Единая форма нижних панелей (поле ввода): скруглены сверху. */
val BottomBarShape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)

/** Цвет панелей на всю ширину: чуть светлее поверхности (как у прямоугольных панелей по умолчанию). */
@Composable
fun barTint(): Color = lerp(MaterialTheme.colorScheme.surface, Color.White, 0.10f)

/**
 * Включено ли жидкое стекло — тогда верхняя панель «плавает»: отступы от краёв и статус-бара, скруглена со всех сторон.
 * Условие совпадает с тем, по которому [glass] выбирает жидкое стекло вместо размытия.
 */
@Composable
fun isFloatingTopBar(): Boolean =
    LocalGlass.current.liquid &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        rememberDeviceTier() != DeviceTier.Low

/**
 * Стеклянная верхняя панель. Обычно — на всю ширину со скруглёнными нижними углами и заходом под статус-бар.
 * При включённом жидком стекле — плавающая: ниже статус-бара, с боковыми отступами и скруглением со всех сторон.
 *
 * Размер панели для родителя не меняется (по-прежнему включает высоту статус-бара), поэтому отступы списков
 * под панелью остаются прежними. Содержимое экранов уже отступает от верха на высоту статус-бара,
 * так что в плавающем режиме оно ложится ровно внутрь «таблетки».
 */
@Composable
fun Modifier.glassTopBar(state: BackdropState, settings: GlassSettings, tint: Color = barTint()): Modifier {
    if (!isFloatingTopBar()) return glass(state, settings, TopBarShape, tint)
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    return this
        .shrinkBy(FloatingTopBarMargin, top)
        .glass(state, settings, FloatingTopBarShape, tint)
        .growTop(top)
}

/** Сжимает область ребёнка: [side] слева и справа, [top] сверху. Собственный размер — прежний. */
private fun Modifier.shrinkBy(side: Dp, top: Dp): Modifier = layout { measurable, constraints ->
    val s = side.roundToPx()
    val t = top.roundToPx()
    val p = measurable.measure(constraints.offset(-2 * s, -t))
    layout(
        constraints.constrainWidth(p.width + 2 * s),
        constraints.constrainHeight(p.height + t),
    ) { p.place(s, t) }
}

/**
 * Обратное к [shrinkBy] по вертикали: внутреннее содержимое получает высоту с учётом [top] и сдвигается вверх,
 * поэтому его верхний отступ под статус-бар приходится за пределы панели, а строки — внутрь неё.
 */
private fun Modifier.growTop(top: Dp): Modifier = layout { measurable, constraints ->
    val t = top.roundToPx()
    val p = measurable.measure(constraints.offset(0, t))
    layout(p.width, (p.height - t).coerceAtLeast(0)) { p.place(0, -t) }
}
