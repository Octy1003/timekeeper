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

/** The same icon the app draws on screen, as a white shape for the status bar. */
fun notificationIcon(vector: ImageVector): Icon {
    val bitmap = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.scale(SIZE / vector.viewportWidth, SIZE / vector.viewportHeight)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    paint.color = android.graphics.Color.WHITE
    fun draw(node: VectorNode) {
        when (node) {
            is VectorPath -> canvas.drawPath(PathParser().addPathNodes(node.pathData).toPath().asAndroidPath(), paint)
            is VectorGroup -> node.forEach { draw(it) }
        }
    }
    draw(vector.root)
    return Icon.createWithBitmap(bitmap)
}
