package com.tribalchief.offlinearena.core.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** Line icons drawn on a 24 px grid. */
object ArenaIcons {
    private fun line(name: String, vararg d: String, fill: String? = null): ImageVector = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
        d.forEach { addPath(addPathNodes(it), stroke = SolidColor(Color.White), strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) }
        fill?.let { addPath(addPathNodes(it), fill = SolidColor(Color.White)) }
    }.build()

    private fun dot(x: Float, y: Float, r: Float) = "M${x - r} ${y}a$r $r 0 1 0 ${2 * r} 0a$r $r 0 1 0 ${-2 * r} 0z"

    val Back = line("back", "M15 5l-7 7 7 7")
    val Close = line("close", "M6 6l12 12M18 6L6 18")
    val Check = line("check", "M5 12.5l4.5 4.5L19 7.5")
    val Undo = line("undo", "M4 9h10a5.5 5.5 0 0 1 0 11H9", "M8 5L4 9l4 4")
    val Restart = line("restart", "M19.5 12a7.5 7.5 0 1 1-2.4-5.5L19.5 9", "M19.5 4v5h-5")
    val Flag = line("flag", "M6 21V4", "M6 4.5c4-2 7 2 12 0v8.500c-5 2-8-2-12 0")
    val Handshake = line("draw", "M5 9h14M5 15h14")
    val Menu = line("menu", "M5 7h14M5 12h14M5 17h9")
    val Settings = line("settings", "M4 7h9M17 7h3M4 17h3M11 17h9", "M13 7a2 2 0 1 0 4 0a2 2 0 1 0-4 0z", "M7 17a2 2 0 1 0 4 0a2 2 0 1 0-4 0z")
    val Bluetooth = line("bluetooth", "M7 7.500l10 9L12 21V3l5 4.500-10 9")
    val Cpu = line("cpu", "M7 9a2 2 0 0 1 2-2h6a2 2 0 0 1 2 2v6a2 2 0 0 1-2 2H9a2 2 0 0 1-2-2z", "M10 3.500V7M14 3.500V7M10 17v3.500M14 17v3.500M3.500 10H7M3.500 14H7M17 10h3.500M17 14h3.500")
    val People = line("people", "M5 19.500c0-3.500 2-5.500 4.500-5.500s4.500 2 4.500 5.500", "M6.500 8.500a3 3 0 1 0 6 0a3 3 0 1 0-6 0z", "M15.500 5.700a3 3 0 0 1 0 5.600M17 14.300c1.800.6 3 2.500 3 5.200")
    val Trophy = line("trophy", "M7.500 4h9v5.500a4.500 4.500 0 0 1-9 0z", "M7.500 5.500H4.500c0 3 1 4.700 3.300 5M16.500 5.500h3c0 3-1 4.700-3.300 5M12 14v3.500M8.500 20.500h7c0-2-1.500-3-3.500-3s-3.500 1-3.500 3z")
    val Info = line("info", "M12 11.500V17", dot(12f, 12f, 8.5f), fill = dot(12f, 8f, 1.2f))
    val Sound = line("sound", "M4.500 9.500v5h3l4.500 4v-13l-4.500 4z", "M15.500 9a4.200 4.200 0 0 1 0 6M18 6.500a8 8 0 0 1 0 11")
    val Haptic = line("haptic", "M9 5h6a1.500 1.500 0 0 1 1.500 1.500v11A1.500 1.500 0 0 1 15 19H9a1.500 1.500 0 0 1-1.500-1.500v-11A1.500 1.500 0 0 1 9 5z", "M4 9v6M20 9v6")
    val Search = line("search", "M5 10.500a5.500 5.500 0 1 0 11 0a5.500 5.500 0 1 0-11 0z", "M14.700 14.700L19.500 19.500")
    val Phone = line("phone", "M8.500 3.500h7A1.500 1.500 0 0 1 17 5v14a1.500 1.500 0 0 1-1.500 1.500h-7A1.500 1.500 0 0 1 7 19V5a1.500 1.500 0 0 1 1.500-1.500z", "M11 17.500h2")
    val Host = line("host", "M12 13.500V20M8.500 20h7", dot(12f, 11f, 2f), "M7.500 15.500a6.300 6.300 0 0 1 0-9M16.500 15.500a6.300 6.300 0 0 0 0-9")
    val Play = line("play", fill = "M8 5.200v13.600a1 1 0 0 0 1.500.86l11-6.800a1 1 0 0 0 0-1.720l-11-6.800A1 1 0 0 0 8 5.200z")
    val Pause = line("pause", "M9 6v12M15 6v12")
    val Chart = line("chart", "M5 19.500V13M12 19.500V5M19 19.500V9.500")
    val Home = line("home", "M4.500 11L12 4.500 19.500 11", "M6.500 9.500V19.500h11V9.500")
}
