package com.handover.core.designsystem.icon

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * The app's own line icons: 24 dp grid, 1.9 dp round strokes, tinted by `Icon`. They share one
 * weight with the thread and the item art; use them for navigation and frequent actions, and the
 * outlined Material icons for everything else.
 */
object HoIcons {
    val Home by icon("Home", "M4 11 12 4l8 7v8a1 1 0 0 1-1 1h-4v-6H9v6H5a1 1 0 0 1-1-1z")
    val Box by icon("Box", "M4 8l8-4 8 4v8l-8 4-8-4zM4 8l8 4 8-4M12 12v8")
    val Swap by icon("Swap", "M4 9h15l-4-4M20 15H5l4 4", mirrored = true)
    val Person by icon("Person", circle(12f, 8f, 4f) + "M4 20c1-4 4-6 8-6s7 2 8 6")
    val Scan by icon("Scan", "M4 8V5a1 1 0 0 1 1-1h3M16 4h3a1 1 0 0 1 1 1v3M20 16v3a1 1 0 0 1-1 1h-3M8 20H5a1 1 0 0 1-1-1v-3M4 12h16")
    val Bell by icon("Bell", "M6 16V11a6 6 0 0 1 12 0v5l2 2H4zM10 21h4")
    val Back by icon("Back", "M20 12H5l6-6M5 12l6 6", mirrored = true)
    val Close by icon("Close", "M5 5l14 14M19 5 5 19")
    val Check by icon("Check", "M5 13l4 4L19 7")
    val Plus by icon("Plus", "M12 5v14M5 12h14")
    val Search by icon("Search", circle(11f, 11f, 6f) + "M16 16l4 4")
    val Camera by icon("Camera", "M4 8h4l2-3h4l2 3h4v11H4z" + circle(12f, 13f, 3.4f))
    val Flash by icon("Flash", "M13 3 6 13h5l-1 8 7-11h-5z")
    val Chevron by icon("Chevron", "M9 6l6 6-6 6", mirrored = true)
    val Edit by icon("Edit", "M5 19l1-4L16 5l3 3L9 18z")
    val Share by icon("Share", "M12 15V4M8 8l4-4 4 4M5 13v6h14v-6")
    val Document by icon("Document", "M6 3h8l4 4v14H6zM9 12h6M9 16h6")
    val Eye by icon("Eye", "M3 12c3-5 6-7 9-7s6 2 9 7c-3 5-6 7-9 7s-6-2-9-7z" + circle(12f, 12f, 3f))
    val EyeOff by icon("EyeOff", "M3 12c3-5 6-7 9-7s6 2 9 7c-3 5-6 7-9 7s-6-2-9-7z" + circle(12f, 12f, 3f) + "M4 4l16 16")
    val SignOut by icon("SignOut", "M10 4H5v16h5M9 12h11l-4-4M20 12l-4 4", mirrored = true)
    val Team by icon("Team", circle(9f, 9f, 3.4f) + "M3 19c.6-3 3-5 6-5s5.4 2 6 5M16 6a3 3 0 0 1 0 6M18 14c2 1 3 3 3 5")
    val Moon by icon("Moon", "M20 14A8 8 0 1 1 10 4a7 7 0 0 0 10 10z")
    val Building by icon("Building", "M5 20V5a1 1 0 0 1 1-1h8a1 1 0 0 1 1 1v15M15 10h3a1 1 0 0 1 1 1v9M3 20h18M9 8h2M9 12h2M9 16h2")
    val Mail by icon("Mail", "M5 5h14a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V7a2 2 0 0 1 2-2zM3.5 7.5l8.5 6 8.5-6")
    val Blocked by icon("Blocked", circle(12f, 12f, 8.5f) + "M6 6l12 12")
}

private fun circle(cx: Float, cy: Float, r: Float) =
    "M${cx - r} $cy a$r $r 0 1 0 ${2 * r} 0 a$r $r 0 1 0 ${-2 * r} 0z"

private fun icon(name: String, path: String, mirrored: Boolean = false): Lazy<ImageVector> = lazy(LazyThreadSafetyMode.NONE) {
    ImageVector.Builder("Ho$name", 24.dp, 24.dp, 24f, 24f, autoMirror = mirrored)
        .addPath(
            pathData = addPathNodes(path),
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.9f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        )
        .build()
}
