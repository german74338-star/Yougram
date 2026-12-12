package app.yougram.feature.settings

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

private fun PathBuilder.roundRect(x: Float, y: Float, w: Float, h: Float, r: Float) {
    moveTo(x + r, y)
    horizontalLineTo(x + w - r)
    arcTo(r, r, 0f, false, true, x + w, y + r)
    verticalLineTo(y + h - r)
    arcTo(r, r, 0f, false, true, x + w - r, y + h)
    horizontalLineTo(x + r)
    arcTo(r, r, 0f, false, true, x, y + h - r)
    verticalLineTo(y + r)
    arcTo(r, r, 0f, false, true, x + r, y)
    close()
}

/** «Внешний вид и чаты»: три скруглённые панели и карандаш (как dashboard + edit). */
internal val AppearanceChatsIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "AppearanceChats",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(fill = SolidColor(Color.Black), pathFillType = PathFillType.EvenOdd) {
            roundRect(3f, 3f, 6f, 6f, 1.6f)
            roundRect(11f, 3f, 10f, 6f, 1.6f)
            roundRect(3f, 11f, 10f, 6f, 1.6f)
            // Карандаш: корпус, остриё и отверстие у ластика.
            moveTo(18.19f, 12.16f)
            lineTo(21.01f, 14.24f)
            lineTo(17.31f, 19.26f)
            lineTo(14.0f, 20.8f)
            lineTo(14.49f, 17.19f)
            close()
            moveTo(19.19f, 14.57f)
            arcTo(0.6f, 0.6f, 0f, true, false, 17.99f, 14.57f)
            arcTo(0.6f, 0.6f, 0f, true, false, 19.19f, 14.57f)
            close()
        }
    }.build()
}
