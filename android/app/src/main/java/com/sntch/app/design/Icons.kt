package com.sntch.app.design

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * The prototype's eight outline icons, rebuilt from its SVG path data:
 * 24 dp box, 1.8 dp stroke, round caps and joins, no fill.
 */
object SnIcons {
    private fun icon(name: String, build: PathBuilder.() -> Unit): ImageVector =
        ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.8f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
                pathBuilder = build,
            )
        }.build()

    /** Four cubic curves, matching an SVG circle of the same radius. */
    private fun PathBuilder.circle(cx: Float, cy: Float, r: Float) {
        val k = 0.5522848f * r
        moveTo(cx, cy - r)
        curveTo(cx + k, cy - r, cx + r, cy - k, cx + r, cy)
        curveTo(cx + r, cy + k, cx + k, cy + r, cx, cy + r)
        curveTo(cx - k, cy + r, cx - r, cy + k, cx - r, cy)
        curveTo(cx - r, cy - k, cx - k, cy - r, cx, cy - r)
        close()
    }

    val Home: ImageVector = icon("home") {
        moveTo(3f, 11f); lineTo(12f, 4f); lineTo(21f, 11f); verticalLineTo(20f)
        horizontalLineTo(15f); verticalLineTo(14f); horizontalLineTo(9f)
        verticalLineTo(20f); horizontalLineTo(3f); close()
    }

    val Plus: ImageVector = icon("plus") {
        moveTo(12f, 5f); verticalLineTo(19f)
        moveTo(5f, 12f); horizontalLineTo(19f)
    }

    val Classes: ImageVector = icon("classes") {
        circle(9f, 8f, 3.5f)
        moveTo(2.5f, 20f)
        curveTo(3.1f, 16.4f, 5.7f, 14.5f, 9f, 14.5f)
        curveTo(12.3f, 14.5f, 14.9f, 16.4f, 15.5f, 20f)
        moveTo(16f, 4.6f)
        curveTo(17.6f, 5.3f, 18.4f, 7f, 18.4f, 8.4f)
        curveTo(18.4f, 9.8f, 17.6f, 11.1f, 16f, 11.4f)
        moveTo(18f, 14.6f)
        curveTo(20f, 15.5f, 21.2f, 17.3f, 21.5f, 20f)
    }

    val Learn: ImageVector = icon("learn") {
        moveTo(4f, 5.5f)
        arcTo(2.5f, 2.5f, 0f, false, true, 6.5f, 3f)
        lineTo(20f, 3f); lineTo(20f, 18f); lineTo(6.5f, 18f)
        arcTo(2.5f, 2.5f, 0f, false, false, 4f, 20.5f)
        close()
        moveTo(4f, 20.5f)
        arcTo(2.5f, 2.5f, 0f, false, false, 6.5f, 23f)
        lineTo(20f, 23f); lineTo(20f, 18f)
    }

    val Session: ImageVector = icon("sessions") {
        moveTo(4f, 4f); lineTo(10f, 4f); lineTo(10f, 10f); lineTo(4f, 10f); close()
        moveTo(14f, 4f); lineTo(20f, 4f); lineTo(20f, 10f); lineTo(14f, 10f); close()
        moveTo(4f, 14f); lineTo(10f, 14f); lineTo(10f, 20f); lineTo(4f, 20f); close()
        moveTo(14f, 14f); lineTo(16f, 14f); lineTo(16f, 16f); lineTo(14f, 16f); close()
        moveTo(18f, 14f); lineTo(20f, 14f); lineTo(20f, 20f); lineTo(14f, 20f); lineTo(14f, 18f)
    }

    val Records: ImageVector = icon("records") {
        moveTo(4f, 20f); lineTo(4f, 10f)
        moveTo(10f, 20f); lineTo(10f, 4f)
        moveTo(16f, 20f); lineTo(16f, 13f)
        moveTo(2f, 20f); lineTo(22f, 20f)
    }

    val Work: ImageVector = icon("work") {
        moveTo(7f, 4f); lineTo(17f, 4f)
        arcTo(2f, 2f, 0f, false, true, 19f, 6f)
        lineTo(19f, 19f)
        arcTo(2f, 2f, 0f, false, true, 17f, 21f)
        lineTo(7f, 21f)
        arcTo(2f, 2f, 0f, false, true, 5f, 19f)
        lineTo(5f, 6f)
        arcTo(2f, 2f, 0f, false, true, 7f, 4f)
        close()
        moveTo(9f, 4f); lineTo(9f, 3f); lineTo(15f, 3f); lineTo(15f, 4f)
        moveTo(9f, 12f); lineTo(11f, 14f); lineTo(15f, 10f)
        moveTo(9f, 17f); lineTo(15f, 17f)
    }

    val Results: ImageVector = icon("results") {
        circle(12f, 9f, 6f)
        moveTo(8.5f, 14f); lineTo(7f, 21f); lineTo(12f, 18.5f); lineTo(17f, 21f); lineTo(15.5f, 14f)
    }

    val Profile: ImageVector = icon("profile") {
        circle(12f, 8f, 4f)
        moveTo(4f, 21f)
        curveTo(4.8f, 17f, 8f, 15f, 12f, 15f)
        curveTo(16f, 15f, 19.2f, 17f, 20f, 21f)
    }

    val ChevronLeft: ImageVector = icon("chevron-left") {
        moveTo(15f, 5f); lineTo(8f, 12f); lineTo(15f, 19f)
    }

    val ChevronRight: ImageVector = icon("chevron-right") {
        moveTo(9f, 5f); lineTo(16f, 12f); lineTo(9f, 19f)
    }

    val Close: ImageVector = icon("close") {
        moveTo(6f, 6f); lineTo(18f, 18f)
        moveTo(18f, 6f); lineTo(6f, 18f)
    }

    val Check: ImageVector = icon("check") {
        moveTo(5f, 13f); lineTo(10f, 18f); lineTo(19f, 6f)
    }

    val Camera: ImageVector = icon("camera") {
        moveTo(4f, 8f); lineTo(8f, 8f); lineTo(10f, 5f); lineTo(14f, 5f); lineTo(16f, 8f); lineTo(20f, 8f)
        arcTo(1.5f, 1.5f, 0f, false, true, 21.5f, 9.5f)
        lineTo(21.5f, 18.5f)
        arcTo(1.5f, 1.5f, 0f, false, true, 20f, 20f)
        lineTo(4f, 20f)
        arcTo(1.5f, 1.5f, 0f, false, true, 2.5f, 18.5f)
        lineTo(2.5f, 9.5f)
        arcTo(1.5f, 1.5f, 0f, false, true, 4f, 8f)
        close()
        circle(12f, 13.5f, 3.5f)
    }

    val Bell: ImageVector = icon("bell") {
        moveTo(6f, 16f)
        verticalLineTo(11f)
        arcTo(6f, 6f, 0f, true, true, 18f, 11f)
        verticalLineTo(16f)
        lineTo(20f, 18f)
        horizontalLineTo(4f)
        lineTo(6f, 16f)
        close()
        moveTo(10f, 20f)
        arcTo(2f, 2f, 0f, false, true, 14f, 20f)
    }

    val Person: ImageVector = Profile
}
