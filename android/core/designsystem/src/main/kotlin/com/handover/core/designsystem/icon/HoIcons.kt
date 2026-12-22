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
 * weight with the thread and the item art, so prefer them over Material's thinner outlines.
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

    // Messages and states
    val Error by icon("Error", circle(12f, 12f, 9f) + "M12 7.5v5M12 16.3v.1")
    val Info by icon("Info", circle(12f, 12f, 9f) + "M12 11.5v5M12 7.7v.1")
    val CheckCircle by icon("CheckCircle", circle(12f, 12f, 9f) + "M8 12.5l2.8 2.8L16 9.5")
    val Block by icon("Block", circle(12f, 12f, 9f) + "M5.7 5.7l12.6 12.6")
    val CloudOff by icon("CloudOff", "M7.5 18.5h9.5a4 4 0 0 0 .8-7.9A6 6 0 0 0 6.4 9.6a4.5 4.5 0 0 0 1.1 8.9zM4 4l16 16")
    val SearchOff by icon("SearchOff", circle(11f, 11f, 6.5f) + "M16 16l4 4M9 9l4 4M13 9l-4 4")
    val Inbox by icon("Inbox", "M4 13l2.5-8h11L20 13v6H4zM4 13h5l1.3 2.5h3.4L15 13h5")
    val Hourglass by icon("Hourglass", "M6 4h12M6 20h12M7.5 4v3.5L12 12l4.5-4.5V4M7.5 20v-3.5L12 12l4.5 4.5V20")
    val Clock by icon("Clock", circle(12f, 12f, 8.5f) + "M12 7.5V12l3 2")
    val History by icon("History", "M4 4.5V9h4.5M4.4 9A8 8 0 1 1 4 12.6M12 8v4.5l3 2")
    val Mail by icon("Mail", "M4 6h16v12H4zM4 7l8 6 8-6")
    val Lock by icon("Lock", "M6 11h12v9H6zM8.5 11V8a3.5 3.5 0 0 1 7 0v3")

    // Actions
    val More by icon("More", circle(12f, 5f, .7f) + circle(12f, 12f, .7f) + circle(12f, 19f, .7f))
    val Minus by icon("Minus", "M5 12h14")
    val Delete by icon("Delete", "M4 7h16M9 7V4h6v3M6 7l1 13h10l1-13M10 11v5M14 11v5")
    val Archive by icon("Archive", "M4 5h16v4H4zM5.5 9v10h13V9M10 13h4")
    val Unarchive by icon("Unarchive", "M4 5h16v4H4zM5.5 9v10h13V9M12 16.5V12M9.5 14l2.5-2.5 2.5 2.5")
    val Print by icon("Print", "M7 9V4h10v5M7 17H4V9h16v8h-3M7 14h10v6H7z")
    val QrCode by icon("QrCode", "M4 4h6v6H4zM14 4h6v6h-6zM4 14h6v6H4zM14 14h2.5M20 14v2.5M14 17.5V20M17.5 20H20M17.2 17.2v.1")
    val Photos by icon("Photos", "M7 4h13v13H7zM4 8v12h12M7 14.5l4-4 6 6" + circle(16f, 8f, .7f))
    val Signature by icon("Signature", "M4 17c3-3 6-9 5-11s-3 1-3 5 1 6 3 6 2-4 4-4 0 4 2 4 2-2 5-2")
    val FlashOff by icon("FlashOff", "M13 3 6 13h5l-1 8 7-11h-5zM4 4l16 16")
    val FlashAuto by icon("FlashAuto", "M10 4 4 13h4.5l-1 7 6-9.5H9.5zM15 11l2.5-7L20 11M15.9 8.6h3.2")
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
