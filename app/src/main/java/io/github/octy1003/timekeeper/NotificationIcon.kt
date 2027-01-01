package io.github.octy1003.timekeeper

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.Icon
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.graphics.vector.VectorNode
import androidx.compose.ui.graphics.vector.VectorPath

private const val SIZE = 96
private const val LARGE = 144

/** The icon for the opened notification: white on a dark disc, so it shows on light and dark themes. */
fun largeNotificationIcon(vector: ImageVector): Icon {
    val bitmap = Bitmap.createBitmap(LARGE, LARGE, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    paint.color = 0xFF202020.toInt()
    canvas.drawCircle(LARGE / 2f, LARGE / 2f, LARGE / 2f, paint)
    canvas.translate(LARGE * 0.2f, LARGE * 0.2f)
    canvas.scale(LARGE * 0.6f / vector.viewportWidth, LARGE * 0.6f / vector.viewportHeight)
    paint.color = android.graphics.Color.WHITE
    draw(canvas, paint, vector.root)
    return Icon.createWithBitmap(bitmap)
}

private fun draw(canvas: Canvas, paint: Paint, node: VectorNode) {
    when (node) {
        is VectorPath -> canvas.drawPath(PathParser().addPathNodes(node.pathData).toPath().asAndroidPath(), paint)
        is VectorGroup -> node.forEach { draw(canvas, paint, it) }
    }
}

/** The same icon the app draws on screen, as a white shape for the status bar. */
fun notificationIcon(vector: ImageVector): Icon {
    val bitmap = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.scale(SIZE / vector.viewportWidth, SIZE / vector.viewportHeight)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    paint.color = android.graphics.Color.WHITE
    draw(canvas, paint, vector.root)
    return Icon.createWithBitmap(bitmap)
}
