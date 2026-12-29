package io.github.baggychani.jasoseorab.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

private fun outline(data: String) = PathParser().parsePathString(data).toPath()

private val boxSide = outline("M4 15 L8 9 L39 10 L44 16 L40 37 L7 37Z")
private val manila = outline("M8 21 L8 5 Q8 3 10 3 L20 3 L23 6 L37 6 Q40 6 39 9 L39 20Z")
private val letter = outline("M11 20 L10 10 L35 8 L37 18Z")
private val folder = outline("M8 19 L9 13 L24 13 L27 10 L39 10 L39 19Z")
private val front = outline("M4 16 Q23 17 44 16 L42 34 Q42 38 39 38 L9 38 Q6 38 6 35Z")
private val handle = outline("M17 22 Q24 21 31 22 Q33 26 30 27 L18 27 Q15 26 17 22Z")

/** 위에 서류가 살짝 보이는 보관 상자. */
@Composable
internal fun ArchiveBox(count: Int, modifier: Modifier) {
    Row(modifier.size(112.dp, 48.dp), Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
        Canvas(Modifier.size(43.dp, 38.dp)) {
            scale(size.width / 48f, size.height / 42f, Offset.Zero) {
                val ink = Crayon.FixedInk
                val edge = Stroke(2.2f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                drawPath(boxSide, Color(0xFF956B4A))
                drawPath(boxSide, ink, style = edge)
                drawPath(manila, Crayon.Yellow)
                drawPath(manila, ink, style = edge)
                drawPath(letter, Crayon.Cream)
                drawPath(letter, ink, style = Stroke(1.5f))
                drawPath(folder, Color(0xFFA3C8F9))
                drawPath(folder, ink, style = Stroke(1.7f))
                drawPath(front, Color(0xFFF2C28A))
                drawPath(front, ink, style = edge)
                drawPath(handle, ink)
                drawLine(Color(0x77946541), Offset(9f, 34f), Offset(38f, 35f), 2f, StrokeCap.Round)
            }
        }
        FitTxt(if (count == 0) "보관함" else "보관함 $count", hand(18.0, 1.15), Modifier.weight(1f, false), color = Crayon.Cream)
    }
}

private val tack = outline("M11 4 Q9 1 12 1.5 Q18 3 22 10 Q23 13 20 12 L18 11 L14 16 Q15 19 13.5 20 Q6 17 4 10 Q4 8 8 9 L13 5Z")
private val tackLine = outline("M11 4 Q13 9 20 12 M8 9 Q12 11 14 16")

/** 종이 왼쪽 모서리에 꽂힌 압정. 글과 마감 쪽지의 자리는 그대로 둔다. */
@Composable
internal fun PaperPin(modifier: Modifier) {
    Canvas(modifier.size(20.dp)) {
        scale(size.width / 24f, size.height / 24f, Offset.Zero) {
            val edge = Stroke(1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            drawLine(Crayon.Cream, Offset(2f, 22f), Offset(11f, 13f), 3.8f, StrokeCap.Round)
            drawLine(Crayon.FixedInk, Offset(2f, 22f), Offset(11f, 13f), 2f, StrokeCap.Round)
            drawPath(tack, Crayon.Yellow)
            drawPath(tack, Crayon.FixedInk, style = edge)
            drawPath(tackLine, Crayon.FixedInk, style = Stroke(1.45f))
            drawLine(Crayon.Cream, Offset(13f, 3.5f), Offset(16f, 5.5f), 1.6f, StrokeCap.Round)
        }
    }
}
