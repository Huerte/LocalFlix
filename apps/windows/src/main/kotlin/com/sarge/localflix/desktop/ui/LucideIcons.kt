package com.sarge.localflix.desktop.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.unit.dp

/**
 * Clean 24x24 Lucide SVG stroke vector icons (zero emoji usage).
 */
object LucideIcons {
    private fun strokeIcon(name: String, block: PathBuilder.() -> Unit): ImageVector {
        return ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = PathBuilder().apply(block).nodes,
                fill = null,
                stroke = SolidColor(Color.White),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
        }.build()
    }

    private fun filledIcon(name: String, block: PathBuilder.() -> Unit): ImageVector {
        return ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = PathBuilder().apply(block).nodes,
                fill = SolidColor(Color.White),
            )
        }.build()
    }

    val PlayFilled: ImageVector = filledIcon("PlayFilled") {
        moveTo(7f, 4.5f)
        lineTo(20f, 12f)
        lineTo(7f, 19.5f)
        close()
    }

    val Stop: ImageVector = strokeIcon("Stop") {
        moveTo(6f, 6f); lineTo(18f, 6f); lineTo(18f, 18f); lineTo(6f, 18f); close()
    }

    val Folder: ImageVector = strokeIcon("Folder") {
        moveTo(3f, 6f); lineTo(9f, 6f); lineTo(11f, 8.5f); lineTo(21f, 8.5f)
        lineTo(21f, 19f); lineTo(3f, 19f); close()
    }

    val Film: ImageVector = strokeIcon("Film") {
        moveTo(3f, 4f); lineTo(21f, 4f); lineTo(21f, 20f); lineTo(3f, 20f); close()
        moveTo(7f, 4f); lineTo(7f, 20f)
        moveTo(17f, 4f); lineTo(17f, 20f)
        moveTo(3f, 12f); lineTo(21f, 12f)
        moveTo(3f, 8f); lineTo(7f, 8f); moveTo(3f, 16f); lineTo(7f, 16f)
        moveTo(17f, 8f); lineTo(21f, 8f); moveTo(17f, 16f); lineTo(21f, 16f)
    }

    val Image: ImageVector = strokeIcon("Image") {
        moveTo(3f, 4f); lineTo(21f, 4f); lineTo(21f, 20f); lineTo(3f, 20f); close()
        moveTo(8.5f, 8.5f); lineTo(8.51f, 8.5f)
        moveTo(21f, 15f); lineTo(16f, 10f); lineTo(5f, 20f)
    }

    val Sliders: ImageVector = strokeIcon("Sliders") {
        moveTo(4f, 21f); lineTo(4f, 14f); moveTo(4f, 10f); lineTo(4f, 3f)
        moveTo(12f, 21f); lineTo(12f, 12f); moveTo(12f, 8f); lineTo(12f, 3f)
        moveTo(20f, 21f); lineTo(20f, 16f); moveTo(20f, 12f); lineTo(20f, 3f)
        moveTo(1f, 14f); lineTo(7f, 14f)
        moveTo(9f, 8f); lineTo(15f, 8f)
        moveTo(17f, 16f); lineTo(23f, 16f)
    }

    val Wifi: ImageVector = strokeIcon("Wifi") {
        moveTo(2f, 8.8f); quadTo(12f, 1f, 22f, 8.8f)
        moveTo(5.5f, 12.5f); quadTo(12f, 7f, 18.5f, 12.5f)
        moveTo(9f, 16.2f); quadTo(12f, 13.5f, 15f, 16.2f)
        moveTo(12f, 20f); lineTo(12.01f, 20f)
    }

    val Shield: ImageVector = strokeIcon("Shield") {
        moveTo(12f, 22f)
        quadTo(4f, 18f, 4f, 11f)
        lineTo(4f, 5f); lineTo(12f, 2f); lineTo(20f, 5f); lineTo(20f, 11f)
        quadTo(20f, 18f, 12f, 22f)
    }

    val Zap: ImageVector = strokeIcon("Zap") {
        moveTo(13f, 2f); lineTo(3f, 14f); lineTo(12f, 14f); lineTo(11f, 22f)
        lineTo(21f, 10f); lineTo(12f, 10f); close()
    }

    val Tv: ImageVector = strokeIcon("Tv") {
        moveTo(2f, 7f); lineTo(22f, 7f); lineTo(22f, 18f); lineTo(2f, 18f); close()
        moveTo(8f, 21f); lineTo(16f, 21f)
        moveTo(12f, 18f); lineTo(12f, 21f)
    }

    val ArrowLeft: ImageVector = strokeIcon("ArrowLeft") {
        moveTo(19f, 12f); lineTo(5f, 12f)
        moveTo(12f, 19f); lineTo(5f, 12f); lineTo(12f, 5f)
    }

    val ChevronLeft: ImageVector = strokeIcon("ChevronLeft") {
        moveTo(15f, 18f); lineTo(9f, 12f); lineTo(15f, 6f)
    }

    val ChevronRight: ImageVector = strokeIcon("ChevronRight") {
        moveTo(9f, 18f); lineTo(15f, 12f); lineTo(9f, 6f)
    }

    val Copy: ImageVector = strokeIcon("Copy") {
        moveTo(9f, 9f); lineTo(21f, 9f); lineTo(21f, 21f); lineTo(9f, 21f); close()
        moveTo(5f, 15f); lineTo(3f, 15f); lineTo(3f, 3f); lineTo(15f, 3f); lineTo(15f, 5f)
    }

    val ExternalLink: ImageVector = strokeIcon("ExternalLink") {
        moveTo(18f, 13f); lineTo(18f, 19f); lineTo(5f, 19f); lineTo(5f, 6f); lineTo(11f, 6f)
        moveTo(15f, 3f); lineTo(21f, 3f); lineTo(21f, 9f)
        moveTo(10f, 14f); lineTo(21f, 3f)
    }

    val Refresh: ImageVector = strokeIcon("Refresh") {
        moveTo(21f, 4f); lineTo(21f, 10f); lineTo(15f, 10f)
        moveTo(20.49f, 15f)
        quadTo(18f, 21f, 12f, 21f)
        quadTo(4f, 21f, 4f, 12f)
        quadTo(4f, 4f, 12f, 4f)
        quadTo(17f, 4f, 21f, 10f)
    }

    val Coffee: ImageVector = strokeIcon("Coffee") {
        moveTo(17f, 8f); lineTo(19f, 8f); quadTo(22f, 8f, 22f, 11f); quadTo(22f, 14f, 19f, 14f); lineTo(17f, 14f)
        moveTo(3f, 8f); lineTo(17f, 8f); lineTo(17f, 16f); quadTo(17f, 20f, 10f, 20f); quadTo(3f, 20f, 3f, 16f); close()
    }

    val Code: ImageVector = strokeIcon("Code") {
        moveTo(16f, 18f); lineTo(22f, 12f); lineTo(16f, 6f)
        moveTo(8f, 6f); lineTo(2f, 12f); lineTo(8f, 18f)
    }

    val Key: ImageVector = strokeIcon("Key") {
        moveTo(21f, 2f); lineTo(11.5f, 11.5f)
        moveTo(7.5f, 11.5f); quadTo(3f, 11.5f, 3f, 16f); quadTo(3f, 20.5f, 7.5f, 20.5f)
        quadTo(12f, 20.5f, 12f, 16f); quadTo(12f, 11.5f, 7.5f, 11.5f)
        moveTo(16f, 7f); lineTo(19f, 10f)
    }

    val Users: ImageVector = strokeIcon("Users") {
        moveTo(16f, 21f); lineTo(16f, 19f); quadTo(16f, 15f, 9f, 15f); quadTo(2f, 15f, 2f, 19f); lineTo(2f, 21f)
        moveTo(9f, 11f); quadTo(5f, 11f, 5f, 7f); quadTo(5f, 3f, 9f, 3f); quadTo(13f, 3f, 13f, 7f); quadTo(13f, 11f, 9f, 11f)
        moveTo(22f, 21f); lineTo(22f, 19f); quadTo(22f, 15.5f, 18f, 15f)
    }

    val Upload: ImageVector = strokeIcon("Upload") {
        moveTo(21f, 15f); lineTo(21f, 19f); lineTo(3f, 19f); lineTo(3f, 15f)
        moveTo(17f, 8f); lineTo(12f, 3f); lineTo(7f, 8f)
        moveTo(12f, 3f); lineTo(12f, 15f)
    }

    val Plus: ImageVector = strokeIcon("Plus") {
        moveTo(12f, 5f); lineTo(12f, 19f)
        moveTo(5f, 12f); lineTo(19f, 12f)
    }

    val Trash: ImageVector = strokeIcon("Trash") {
        moveTo(3f, 6f); lineTo(21f, 6f)
        moveTo(8f, 6f); lineTo(8f, 4f); lineTo(16f, 4f); lineTo(16f, 6f)
        moveTo(19f, 6f); lineTo(18f, 20f); lineTo(6f, 20f); lineTo(5f, 6f)
    }

    val Close: ImageVector = strokeIcon("Close") {
        moveTo(18f, 6f); lineTo(6f, 18f)
        moveTo(6f, 6f); lineTo(18f, 18f)
    }

    val LayoutDashboard: ImageVector = strokeIcon("LayoutDashboard") {
        moveTo(3f, 3f); lineTo(10f, 3f); lineTo(10f, 12f); lineTo(3f, 12f); close()
        moveTo(14f, 3f); lineTo(21f, 3f); lineTo(21f, 8f); lineTo(14f, 8f); close()
        moveTo(14f, 12f); lineTo(21f, 12f); lineTo(21f, 21f); lineTo(14f, 21f); close()
        moveTo(3f, 16f); lineTo(10f, 16f); lineTo(10f, 21f); lineTo(3f, 21f); close()
    }

    val Search: ImageVector = strokeIcon("Search") {
        moveTo(11f, 4f); arcTo(7f, 7f, 0f, true, true, 10.99f, 4f)
        moveTo(21f, 21f); lineTo(16.65f, 16.65f)
    }

    val Info: ImageVector = strokeIcon("Info") {
        moveTo(12f, 2f); quadTo(22f, 2f, 22f, 12f); quadTo(22f, 22f, 12f, 22f)
        quadTo(2f, 22f, 2f, 12f); quadTo(2f, 2f, 12f, 2f)
        moveTo(12f, 16f); lineTo(12f, 12f)
        moveTo(12f, 8f); lineTo(12.01f, 8f)
    }
}

