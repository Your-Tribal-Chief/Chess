package com.tribalchief.offlinearena.games.chess

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection

/**
 * Vector artwork of the chess set, drawn for this app on a 100 x 100 grid. Each piece is a stack
 * of turned parts, listed from back to front.
 */
object ChessArt {
    private class Art(parts: List<String>, details: List<String>, eye: String?) {
        val parts = parts.map(::path)
        val details = details.map(::path)
        val eye = eye?.let(::path)
        private fun path(d: String): Path = PathParser().parsePathString(d).toPath()
    }

    private val king = Art(listOf(
        "M50 46L61 46C61.5 60 64 70 73 79L50 79L50 79L27 79C36 70 38.5 60 39 46L50 46Z",
        "M50 85L76.5 85C78.42 85 80 86.58 80 88.5L80 90.5C80 92.42 78.42 94 76.5 94L50 94L50 94L23.5 94C21.57 94 20 92.42 20 90.5L20 88.5C20 86.58 21.57 85 23.5 85L50 85Z",
        "M50 78.5L72 78.5C73.65 78.5 75 79.85 75 81.5L75 83C75 84.65 73.65 86 72 86L50 86L50 86L28 86C26.35 86 25 84.65 25 83L25 81.5C25 79.85 26.35 78.5 28 78.5L50 78.5Z",
        "M50 43.5L66.75 43.5C68.26 43.5 69.5 44.74 69.5 46.25L69.5 46.25C69.5 47.76 68.26 49 66.75 49L50 49L50 49L33.25 49C31.74 49 30.5 47.76 30.5 46.25L30.5 46.25C30.5 44.74 31.74 43.5 33.25 43.5L50 43.5Z",
        "M50 39L62 39C63.38 39 64.5 40.12 64.5 41.5L64.5 41.5C64.5 42.88 63.38 44 62 44L50 44L50 44L38 44C36.62 44 35.5 42.88 35.5 41.5L35.5 41.5C35.5 40.12 36.62 39 38 39L50 39Z",
        "M50 3.5L52.9 3.5L52.9 8.3L58 8.3L58 14L52.9 14L52.9 20L50 20L50 20L47.1 20L47.1 14L42 14L42 8.3L47.1 8.3L47.1 3.5L50 3.5Z",
        "M50 18.5C60 18.5 69 20.5 69 25C69 30 65.5 35 64 40.5L50 40.5L50 40.5L36 40.5C34.5 35 31 30 31 25C31 20.5 40 18.5 50 18.5Z",
    ), listOf(
        "M34 30C44 33.500 56 33.500 66 30",
    ), null)
    private val queen = Art(listOf(
        "M50 46L60 46C60.5 60 63 70 72 79L50 79L50 79L28 79C37 70 39.5 60 40 46L50 46Z",
        "M50 85L76.5 85C78.42 85 80 86.58 80 88.5L80 90.5C80 92.42 78.42 94 76.5 94L50 94L50 94L23.5 94C21.57 94 20 92.42 20 90.5L20 88.5C20 86.58 21.57 85 23.5 85L50 85Z",
        "M50 78.5L72 78.5C73.65 78.5 75 79.85 75 81.5L75 83C75 84.65 73.65 86 72 86L50 86L50 86L28 86C26.35 86 25 84.65 25 83L25 81.5C25 79.85 26.35 78.5 28 78.5L50 78.5Z",
        "M50 43.5L65.75 43.5C67.26 43.5 68.5 44.74 68.5 46.25L68.5 46.25C68.5 47.76 67.26 49 65.75 49L50 49L50 49L34.25 49C32.74 49 31.5 47.76 31.5 46.25L31.5 46.25C31.5 44.74 32.74 43.5 34.25 43.5L50 43.5Z",
        "M50 39L61 39C62.38 39 63.5 40.12 63.5 41.5L63.5 41.5C63.5 42.88 62.38 44 61 44L50 44L50 44L39 44C37.62 44 36.5 42.88 36.5 41.5L36.5 41.5C36.5 40.12 37.62 39 39 39L50 39Z",
        "M50 21L54.6 27.5L60.5 17.5L64 26.5L73 18.5C71.5 28 67 34 64.5 40.5L50 40.5L50 40.5L35.5 40.5C33 34 28.5 28 27 18.5L36 26.5L39.5 17.5L45.4 27.5L50 21Z",
        "M23.4 16.5C23.4 14.51 25.01 12.9 27 12.9C28.99 12.9 30.6 14.51 30.6 16.5C30.6 18.49 28.99 20.1 27 20.1C25.01 20.1 23.4 18.49 23.4 16.5Z",
        "M69.4 16.5C69.4 14.51 71.01 12.9 73 12.9C74.99 12.9 76.6 14.51 76.6 16.5C76.6 18.49 74.99 20.1 73 20.1C71.01 20.1 69.4 18.49 69.4 16.5Z",
        "M35.9 14.5C35.9 12.51 37.51 10.9 39.5 10.9C41.49 10.9 43.1 12.51 43.1 14.5C43.1 16.49 41.49 18.1 39.5 18.1C37.51 18.1 35.9 16.49 35.9 14.5Z",
        "M56.9 14.5C56.9 12.51 58.51 10.9 60.5 10.9C62.49 10.9 64.1 12.51 64.1 14.5C64.1 16.49 62.49 18.1 60.5 18.1C58.51 18.1 56.9 16.49 56.9 14.5Z",
        "M45.6 17C45.6 14.57 47.57 12.6 50 12.6C52.43 12.6 54.4 14.57 54.4 17C54.4 19.43 52.43 21.4 50 21.4C47.57 21.4 45.6 19.43 45.6 17Z",
    ), listOf(
        "M36.500 36.500C45 38.500 55 38.500 63.500 36.500",
    ), null)
    private val rook = Art(listOf(
        "M50 36L65 36C65.5 50 68 70 72 79L50 79L50 79L28 79C32 70 34.5 50 35 36L50 36Z",
        "M50 85L76.5 85C78.42 85 80 86.58 80 88.5L80 90.5C80 92.42 78.42 94 76.5 94L50 94L50 94L23.5 94C21.57 94 20 92.42 20 90.5L20 88.5C20 86.58 21.57 85 23.5 85L50 85Z",
        "M50 78.5L72 78.5C73.65 78.5 75 79.85 75 81.5L75 83C75 84.65 73.65 86 72 86L50 86L50 86L28 86C26.35 86 25 84.65 25 83L25 81.5C25 79.85 26.35 78.5 28 78.5L50 78.5Z",
        "M50 33L68.5 33C69.88 33 71 34.12 71 35.5L71 36.5C71 37.88 69.88 39 68.5 39L50 39L50 39L31.5 39C30.12 39 29 37.88 29 36.5L29 35.5C29 34.12 30.12 33 31.5 33L50 33Z",
        "M50 17L56.5 17L56.5 22L62.5 22L62.5 16L72.5 16L72 30C71.5 33 70 34.5 67 34.5L50 34.5L50 34.5L33 34.5C30 34.5 28.5 33 28 30L27.5 16L37.5 16L37.5 22L43.5 22L43.5 17L50 17Z",
    ), listOf(
        "M36 41H64",
    ), null)
    private val bishop = Art(listOf(
        "M50 48L59 48C59.5 62 62 70 71 79L50 79L50 79L29 79C38 70 40.5 62 41 48L50 48Z",
        "M50 85L76.5 85C78.42 85 80 86.58 80 88.5L80 90.5C80 92.42 78.42 94 76.5 94L50 94L50 94L23.5 94C21.57 94 20 92.42 20 90.5L20 88.5C20 86.58 21.57 85 23.5 85L50 85Z",
        "M50 78.5L72 78.5C73.65 78.5 75 79.85 75 81.5L75 83C75 84.65 73.65 86 72 86L50 86L50 86L28 86C26.35 86 25 84.65 25 83L25 81.5C25 79.85 26.35 78.5 28 78.5L50 78.5Z",
        "M50 46L64.25 46C65.76 46 67 47.24 67 48.75L67 48.75C67 50.26 65.76 51.5 64.25 51.5L50 51.5L50 51.5L35.75 51.5C34.24 51.5 33 50.26 33 48.75L33 48.75C33 47.24 34.24 46 35.75 46L50 46Z",
        "M50 41.5L60 41.5C61.38 41.5 62.5 42.62 62.5 44L62.5 44C62.5 45.38 61.38 46.5 60 46.5L50 46.5L50 46.5L40 46.5C38.62 46.5 37.5 45.38 37.5 44L37.5 44C37.5 42.62 38.62 41.5 40 41.5L50 41.5Z",
        "M50 13C58 18 66.5 26 66.5 34C66.5 39 64 42 60 43L50 43L50 43L40 43C36 42 33.5 39 33.5 34C33.5 26 42 18 50 13Z",
        "M45.4 11C45.4 8.46 47.46 6.4 50 6.4C52.54 6.4 54.6 8.46 54.6 11C54.6 13.54 52.54 15.6 50 15.6C47.46 15.6 45.4 13.54 45.4 11Z",
    ), listOf(
        "M50 21.500V33.500M44.300 27.500H55.700",
    ), null)
    private val knight = Art(listOf(
        "M50 85L76.5 85C78.42 85 80 86.58 80 88.5L80 90.5C80 92.42 78.42 94 76.5 94L50 94L50 94L23.5 94C21.57 94 20 92.42 20 90.5L20 88.5C20 86.58 21.57 85 23.5 85L50 85Z",
        "M50 78.5L72 78.5C73.65 78.5 75 79.85 75 81.5L75 83C75 84.65 73.65 86 72 86L50 86L50 86L28 86C26.35 86 25 84.65 25 83L25 81.5C25 79.85 26.35 78.5 28 78.5L50 78.5Z",
        "M31 79C30 66 42 60 45 50C40 52.5 35 55 31.5 58.5C29.5 61 26 61 23.5 58C20.5 54.5 20.500 51 22.500 47.500C25 43 28 38.500 29.500 32.500C31 26 35.500 21.500 40 18.500L39.500 10C44 11.500 47.500 14 49.500 17.200C63 18.500 73.500 30 75.500 46C77 58 73 69 73.500 79Z",
    ), listOf(
        "M51 24C61 28 67.500 38 68 50C68.400 60 66 68 66.500 76",
        "M26.500 53.500L28.500 52",
    ), "M37 31C37 29.62 38.12 28.5 39.5 28.5C40.88 28.5 42 29.62 42 31C42 32.38 40.88 33.5 39.5 33.5C38.12 33.5 37 32.38 37 31Z")
    private val pawn = Art(listOf(
        "M50 48L58 48C58.5 62 61 70 70 79L50 79L50 79L30 79C39 70 41.5 62 42 48L50 48Z",
        "M50 85L76.5 85C78.42 85 80 86.58 80 88.5L80 90.5C80 92.42 78.42 94 76.5 94L50 94L50 94L23.5 94C21.57 94 20 92.42 20 90.5L20 88.5C20 86.58 21.57 85 23.5 85L50 85Z",
        "M50 78.5L72 78.5C73.65 78.5 75 79.85 75 81.5L75 83C75 84.65 73.65 86 72 86L50 86L50 86L28 86C26.35 86 25 84.65 25 83L25 81.5C25 79.85 26.35 78.5 28 78.5L50 78.5Z",
        "M50 44L62 44C63.65 44 65 45.35 65 47L65 47C65 48.65 63.65 50 62 50L50 50L50 50L38 50C36.35 50 35 48.65 35 47L35 47C35 45.35 36.35 44 38 44L50 44Z",
        "M35.5 31C35.5 22.99 41.99 16.5 50 16.5C58.01 16.5 64.5 22.99 64.5 31C64.5 39.01 58.01 45.5 50 45.5C41.99 45.5 35.5 39.01 35.5 31Z",
    ), emptyList(), null)

    private val whiteFill = Brush.linearGradient(0f to Color(0xFFEFE2C4), 0.28f to Color(0xFFFFFDF6), 0.6f to Color(0xFFEEDDB9), 1f to Color(0xFFBE9E6C), start = Offset(22f, 0f), end = Offset(80f, 12f))
    private val blackFill = Brush.linearGradient(0f to Color(0xFF3F3533), 0.28f to Color(0xFF83726A), 0.55f to Color(0xFF3B312E), 1f to Color(0xFF14100F), start = Offset(22f, 0f), end = Offset(80f, 12f))
    private val gloss = Brush.linearGradient(listOf(Color.White.copy(alpha = 0.55f), Color.Transparent), Offset(30f, 10f), Offset(52f, 60f))

    private fun art(p: Char) = when (p.lowercaseChar()) { 'k' -> king; 'q' -> queen; 'r' -> rook; 'b' -> bishop; 'n' -> knight; else -> pawn }

    /** Draws [piece] into a square of [side] pixels at the origin. */
    fun DrawScope.piece(piece: Char, side: Float) {
        val white = piece.isUpperCase()
        val a = art(piece)
        val ink = if (white) Color(0xFF4A3420) else Color(0xFF0C0807)
        val detail = if (white) Color(0xFF8A6A42) else Color(0xFFA08C80)
        scale(side / 100f, side / 100f, Offset.Zero) {
            a.parts.forEach {
                drawPath(it, if (white) whiteFill else blackFill)
                drawPath(it, gloss, alpha = if (white) 0.5f else 0.35f)
                drawPath(it, ink, style = Stroke(2.2f, join = StrokeJoin.Round))
            }
            a.details.forEach { drawPath(it, detail, style = Stroke(2.2f, cap = StrokeCap.Round)) }
            a.eye?.let { drawPath(it, if (white) ink else Color(0xFFE9D9C6)) }
        }
    }

    /** All twelve pieces rendered once at [px] pixels, so moving them costs one bitmap each. */
    fun render(px: Int): Map<Char, ImageBitmap> = "KQRBNPkqrbnp".associateWith { p ->
        ImageBitmap(px, px).also { image ->
            CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(image), Size(px.toFloat(), px.toFloat())) { piece(p, px.toFloat()) }
        }
    }
}
