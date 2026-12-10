package com.pocketllm.chat.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/** Thin, square-capped line icons that sit comfortably next to monospace text. */
object AppIcons {

    val Menu: ImageVector by lazy {
        stroke("Menu") {
            moveTo(4f, 7f); lineTo(20f, 7f)
            moveTo(4f, 12f); lineTo(14f, 12f)
            moveTo(4f, 17f); lineTo(18f, 17f)
        }
    }

    val Plus: ImageVector by lazy {
        stroke("Plus") {
            moveTo(12f, 5f); lineTo(12f, 19f)
            moveTo(5f, 12f); lineTo(19f, 12f)
        }
    }

    /** Settings rendered as config sliders. */
    val Tune: ImageVector by lazy {
        stroke("Tune") {
            moveTo(4f, 7f); lineTo(20f, 7f)
            moveTo(15f, 4.5f); lineTo(15f, 9.5f)
            moveTo(4f, 12f); lineTo(20f, 12f)
            moveTo(9f, 9.5f); lineTo(9f, 14.5f)
            moveTo(4f, 17f); lineTo(20f, 17f)
            moveTo(13f, 14.5f); lineTo(13f, 19.5f)
        }
    }

    val More: ImageVector by lazy {
        fill("More") {
            moveTo(11f, 5f); lineTo(13f, 5f); lineTo(13f, 7f); lineTo(11f, 7f); close()
            moveTo(11f, 11f); lineTo(13f, 11f); lineTo(13f, 13f); lineTo(11f, 13f); close()
            moveTo(11f, 17f); lineTo(13f, 17f); lineTo(13f, 19f); lineTo(11f, 19f); close()
        }
    }

    /** Return-key arrow used for "send". */
    val Return: ImageVector by lazy {
        stroke("Return", width = 2f) {
            moveTo(19f, 5f); lineTo(19f, 13f); lineTo(6f, 13f)
            moveTo(10f, 9f); lineTo(6f, 13f); lineTo(10f, 17f)
        }
    }

    val Stop: ImageVector by lazy {
        fill("Stop") {
            moveTo(7f, 7f); lineTo(17f, 7f); lineTo(17f, 17f); lineTo(7f, 17f); close()
        }
    }

    val ArrowDown: ImageVector by lazy {
        stroke("ArrowDown") {
            moveTo(12f, 5f); lineTo(12f, 19f)
            moveTo(6f, 13f); lineTo(12f, 19f); lineTo(18f, 13f)
        }
    }

    val Back: ImageVector by lazy {
        stroke("Back") {
            moveTo(19f, 12f); lineTo(5f, 12f)
            moveTo(11f, 6f); lineTo(5f, 12f); lineTo(11f, 18f)
        }
    }

    val Close: ImageVector by lazy {
        stroke("Close") {
            moveTo(7f, 7f); lineTo(17f, 17f)
            moveTo(17f, 7f); lineTo(7f, 17f)
        }
    }

    private fun stroke(
        name: String,
        width: Float = 1.8f,
        block: PathBuilder.() -> Unit
    ): ImageVector = ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply {
        path(
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = width,
            strokeLineCap = StrokeCap.Square,
            strokeLineJoin = StrokeJoin.Miter,
            pathBuilder = block
        )
    }.build()

    private fun fill(
        name: String,
        block: PathBuilder.() -> Unit
    ): ImageVector = ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply {
        path(fill = SolidColor(Color.Black), pathBuilder = block)
    }.build()
}
