package io.github.baggychani.jasoseorab.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

private fun line(data: String) = PathParser().parsePathString(data).toPath()

private val trail = line("M4 44 C20 59 49 63 53 39 C56 17 29 21 37 42 C45 63 74 51 88 40")
private val wing = line("M76 25 Q108 17 143 11 Q136 31 124 55 L109 44 L97 54 L95 35 Z")
private val fold = line("M95 35 Q119 22 143 11 Q122 28 105 41 L97 54 Z")
private val underside = line("M97 54 L105 41 L110 44 Z")
private val nearWing = line("M105 41 Q122 28 143 11 Q136 31 124 55 Z")
private val glints = line("M115 41 L127 33 M119 44 L130 36 M122 46 L128 42 M89 26 L104 22")
private val sparkle = line("M65 11 Q65 18 72 19 Q65 20 64 27 Q63 20 57 19 Q64 18 65 11Z")
private val twinkle = line("M145 44 Q145 49 151 50 Q145 50 144 56 Q144 50 139 50 Q144 49 145 44Z")

/** 마감이 없는 날의 장식. 오른쪽에는 터치 영역이나 낭독할 문구를 두지 않는다. */
@Composable
internal fun PaperFlight(modifier: Modifier) {
    val trailInk = Crayon.Blue.copy(alpha = .72f)
    val outline = if (LocalNight.current) Crayon.Cream else Crayon.FixedInk
    Canvas(modifier.height(72.dp)) {
        scale(size.width / 160f, size.height / 72f, Offset.Zero) {
            val edge = Stroke(2.1f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            val dash = PathEffect.dashPathEffect(floatArrayOf(4f, 5.2f))
            drawPath(trail, trailInk, style = Stroke(1.65f, cap = StrokeCap.Round, pathEffect = dash))
            drawPath(wing, Crayon.Cream)
            drawPath(fold, Crayon.Yellow)
            drawPath(underside, Crayon.FixedInk)
            drawPath(nearWing, Color(0xFF4661B4))
            drawPath(wing, outline, style = edge)
            drawPath(fold, Crayon.FixedInk, style = edge)
            drawPath(nearWing, outline, style = edge)
            drawPath(glints, Color(0x667CA7EF), style = Stroke(1.6f, cap = StrokeCap.Round))
            for (star in listOf(sparkle, twinkle)) {
                drawPath(star, Crayon.Yellow)
                drawPath(star, outline, style = Stroke(1.45f, join = StrokeJoin.Round))
            }
        }
    }
}
