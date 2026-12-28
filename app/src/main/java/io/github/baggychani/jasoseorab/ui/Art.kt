package io.github.baggychani.jasoseorab.ui

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toIntSize
import io.github.baggychani.jasoseorab.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withContext

/** 색연필 조각들. 처음에 한꺼번에 읽어 두어, 서랍을 여는 도중에 그림이 늦게 뜨지 않게 한다. */
class Art(private val resources: Resources) {
    val handFont by lazy { handFontFamily(resources) }
    private val pieces = HashMap<Int, ImageBitmap>()
    var ready by mutableStateOf(false); private set

    suspend fun load() {
        val loaded = withContext(Dispatchers.Default) { ALL.map { id -> async { id to decode(id) } }.awaitAll() }
        pieces.putAll(loaded)
        ready = true
    }

    private fun decode(id: Int): ImageBitmap {
        val options = BitmapFactory.Options().apply { inScaled = false; inPreferredConfig = Bitmap.Config.HARDWARE }
        return BitmapFactory.decodeResource(resources, id, options).asImageBitmap()
    }

    operator fun get(@DrawableRes id: Int): ImageBitmap = pieces.getOrPut(id) { decode(id) }

    companion object {
        private val ALL = listOf(
            R.drawable.wall, R.drawable.wall_night, R.drawable.floor, R.drawable.floor_night, R.drawable.inside, R.drawable.head,
            R.drawable.label, R.drawable.strip, R.drawable.strip_yellow, R.drawable.memo, R.drawable.bin, R.drawable.bin_empty,
            R.drawable.sheet_cream, R.drawable.sheet_blue, R.drawable.page, R.drawable.card, R.drawable.ball, R.drawable.search,
            R.drawable.note_cream, R.drawable.note_yellow, R.drawable.tag_yellow, R.drawable.tag_orange, R.drawable.tag_blue,
            R.drawable.btn_blue, R.drawable.btn_cream, R.drawable.btn_yellow, R.drawable.kind_cert, R.drawable.kind_lang, R.drawable.kind_award,
            R.drawable.kind_edu, R.drawable.kind_activity, R.drawable.kind_school,
            R.drawable.strip_search, R.drawable.card_blue, R.drawable.backup, R.drawable.pc_on, R.drawable.pc_off, R.drawable.pc_busy, R.drawable.pc_warn, R.drawable.pc_turn,
        )
    }
}

val LocalArt = staticCompositionLocalOf<Art> { error("그림이 없음") }

/** 종이의 안쪽 질감만 옅게 쓴다. 글씨가 올라가는 면의 외곽선은 늘려 그려도 같은 두께다. */
@Composable
fun Modifier.art(@DrawableRes id: Int): Modifier {
    val art = LocalArt.current
    if (id == R.drawable.cab) return cabinetBody(art[R.drawable.card_blue])
    val front = id == R.drawable.front_a || id == R.drawable.front_b || id == R.drawable.front_c
    val label = id == R.drawable.label
    val tag = id == R.drawable.tag_yellow || id == R.drawable.tag_orange || id == R.drawable.tag_blue
    val texture = art[if (front) R.drawable.memo else id]
    val color = when (id) {
        R.drawable.card_blue, R.drawable.tag_blue, R.drawable.sheet_blue, R.drawable.head, R.drawable.btn_blue -> Crayon.Blue
        R.drawable.tag_yellow, R.drawable.strip_yellow, R.drawable.btn_yellow, R.drawable.note_yellow -> Color(0xFFFFD56E)
        R.drawable.tag_orange -> Color(0xFFFFA95B)
        else -> if (front) Color(0xFFFFDF92) else Crayon.Cream
    }
    return drawWithCache {
        val line = when { front -> 2.2f; tag || label -> 1.2f; else -> 1.5f }.dp.toPx()
        val inset = line / 2 + when { label -> 4.dp.toPx(); front -> 3.dp.toPx(); else -> 1.dp.toPx() }
        val radius = when {
            id == R.drawable.strip_search -> 26f
            tag || label -> 7f
            front || id == R.drawable.card || id == R.drawable.card_blue -> 13f
            else -> 10f
        }.dp.toPx()
        val bounds = if (id == R.drawable.head) Rect(-radius, -radius, size.width + radius, size.height - inset)
            else Rect(inset, inset, size.width - inset, size.height - inset)
        val shape = Path().apply { addRoundRect(RoundRect(bounds, CornerRadius(radius))) }
        val edge = Stroke(line)
        val large = id == R.drawable.front_a
        val grip = if (front) quoteGrip() else null
        onDrawBehind {
            drawPath(shape, color)
            clipPath(shape) { paperGrain(texture, if (front) .17f else .42f) }
            drawPath(shape, if (front) Crayon.Ink else Color(0xFF303953), style = edge)
            if (grip != null) {
                val zoom = (if (large) 1f else .64f) * size.width / 344f
                translate(center.x, size.height * if (large) .465f else .52f) {
                    scale(zoom, Offset.Zero) {
                        for (xPos in listOf(-25f, 25f)) translate(xPos, 0f) {
                            drawPath(grip, Color(0xFF4562B9))
                            drawPath(grip, Crayon.Ink, style = Stroke(2.6f, join = StrokeJoin.Round))
                        }
                    }
                }
            }
        }
    }
}

private fun DrawScope.paperGrain(image: ImageBitmap, alpha: Float) {
    drawImage(image, srcOffset = IntOffset(image.width / 6, image.height / 4),
        srcSize = IntSize(image.width * 2 / 3, image.height / 2), dstSize = size.toIntSize(), alpha = alpha)
}

/** 시안의 큰따옴표 손잡이. 두 개의 높이와 각도를 맞춘다. */
private fun quoteGrip() = Path().apply {
    moveTo(-8f, 1f)
    lineTo(9f, 1f)
    cubicTo(15f, 1f, 16f, 5f, 15f, 11f)
    lineTo(12f, 28f)
    lineTo(-12f, 48f)
    lineTo(-8f, 29f)
    cubicTo(-15f, 29f, -17f, 26f, -16f, 20f)
    lineTo(-14f, 9f)
    quadraticTo(-13f, 1f, -8f, 1f)
    close()
    moveTo(-8f, 29f)
    lineTo(12f, 28f)
}

/** 닫힌 서랍장. 원래 시안의 390 × 520 안에서 판과 다리를 그리고, 각 칸은 움직이는 앞판 좌표에 맞춘다. */
private fun Modifier.cabinetBody(texture: ImageBitmap) = drawWithCache {
    val body = Path().apply { addRoundRect(RoundRect(Rect(19f, 22f, 371f, 437f), CornerRadius(11f))) }
    val top = Path().apply { addRoundRect(RoundRect(Rect(7f, 5f, 383f, 31f), CornerRadius(9f))) }
    val shadow = Brush.verticalGradient(listOf(Color(0xFF253B83), Color(0xFF4562B9)), 30f, 68f)
    val line = Stroke(2.8f)
    onDrawBehind {
        scale(size.width / 390f, size.height / 520f, Offset.Zero) {
            for (x in listOf(47f, 299f)) {
                val pos = Offset(x, 424f)
                val foot = Size(44f, 89f)
                drawRoundRect(Crayon.Blue, pos, foot, CornerRadius(7f))
                drawRoundRect(Crayon.Ink, pos, foot, CornerRadius(7f), line)
            }
            drawPath(body, shadow)
            clipPath(body) { paperGrain(texture, .28f) }
            drawPath(body, Crayon.Ink, style = line)
            for (d in Drawer.entries) {
                val pos = Offset(32f, d.slot * 10 - 178f)
                val slot = Size(326f, (d.y + d.h - d.slot) * 10 + 3f)
                drawRoundRect(Color(0xFF1D2E64), pos, slot, CornerRadius(9f))
                drawRoundRect(Crayon.Ink, pos, slot, CornerRadius(9f), Stroke(2f))
            }
            drawPath(top, Color(0xFF4C68BC))
            clipPath(top) { paperGrain(texture, .35f) }
            drawPath(top, Crayon.Ink, style = line)
            drawLine(Crayon.Cream, Offset(30f, 15f), Offset(92f, 15f), 2.5f, StrokeCap.Round)
        }
    }
}

@Composable
fun Pic(@DrawableRes id: Int, modifier: Modifier = Modifier, description: String? = null) =
    Image(BitmapPainter(LocalArt.current[id]), description, modifier)
