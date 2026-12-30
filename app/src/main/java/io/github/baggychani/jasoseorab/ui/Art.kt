package io.github.baggychani.jasoseorab.ui

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.paint
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.layout.ContentScale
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
            R.drawable.wall, R.drawable.wall_night, R.drawable.floor, R.drawable.floor_night, R.drawable.cab, R.drawable.inside, R.drawable.head,
            R.drawable.front_a, R.drawable.front_b, R.drawable.front_c, R.drawable.label, R.drawable.strip, R.drawable.strip_yellow, R.drawable.memo, R.drawable.bin, R.drawable.bin_empty,
            R.drawable.sheet_cream, R.drawable.sheet_blue, R.drawable.page, R.drawable.card, R.drawable.ball, R.drawable.search,
            R.drawable.note_cream, R.drawable.note_yellow, R.drawable.tag_yellow, R.drawable.tag_orange, R.drawable.tag_blue, R.drawable.tag_red,
            R.drawable.btn_blue, R.drawable.btn_cream, R.drawable.btn_yellow, R.drawable.kind_cert, R.drawable.kind_lang, R.drawable.kind_award,
            R.drawable.kind_edu, R.drawable.kind_activity, R.drawable.kind_school,
            R.drawable.strip_search, R.drawable.card_blue, R.drawable.backup, R.drawable.pc_on, R.drawable.pc_off, R.drawable.pc_busy, R.drawable.pc_warn, R.drawable.pc_turn, R.drawable.mate_pc, R.drawable.mate_phone, R.drawable.mate_cloud, R.drawable.keep_in, R.drawable.keep_out,
        )
    }
}

val LocalArt = staticCompositionLocalOf<Art> { error("그림이 없음") }

/** 글을 쓰고 고치는 종이에서는 선을 반듯하게, 서랍장과 서랍, 보관함에서는 손으로 그린 그대로 둔다. */
val LocalNeat = compositionLocalOf { false }

/** 색연필로 그린 종이를 바탕에 깐다. 시안의 background-size: 100% 100%와 같다. */
@Composable
fun Modifier.art(@DrawableRes id: Int, extendBottom: Boolean = false): Modifier {
    val image = LocalArt.current[id]
    return if (LocalNeat.current) neat(id, image, extendBottom)
        else paint(BitmapPainter(image), sizeToIntrinsics = false, contentScale = ContentScale.FillBounds, colorFilter = paperFilter(id))
}

/** 내용만큼만 펼치는 종이. [art]는 주어진 높이를 모두 채우므로 크기를 건드리지 않고 뒤에만 그린다. */
@Composable
internal fun Modifier.wrapArt(@DrawableRes id: Int): Modifier {
    val image = LocalArt.current[id]
    val tint = paperFilter(id)
    return drawBehind { drawImage(image, dstSize = size.toIntSize(), colorFilter = tint) }
}

/** 밤에는 종이를 어둡게 하고 서랍 앞판과 이름표는 색연필 무늬를 남겨 밝기만 낮춘다. */
@Composable
internal fun paperFilter(id: Int): ColorFilter? {
    if (LocalNight.current) when (id) {
        R.drawable.page, R.drawable.sheet_cream -> return NightPage
        R.drawable.card, R.drawable.strip, R.drawable.strip_search, R.drawable.btn_cream, R.drawable.note_cream -> return NightCard
        R.drawable.note_yellow -> return NightNote
        R.drawable.front_a, R.drawable.front_b, R.drawable.front_c, R.drawable.label -> return NightFront
    }
    return airy(id)
}

/** 노란 종이와 크림색 종이를 조금 밝게 깐다. 파란 종이와 어두운 테두리는 그대로다. */
internal fun airy(id: Int) = when (id) {
    R.drawable.cab, R.drawable.head, R.drawable.card_blue, R.drawable.sheet_blue, R.drawable.btn_blue, R.drawable.tag_blue, R.drawable.tag_red -> null
    R.drawable.front_a, R.drawable.front_b, R.drawable.front_c, R.drawable.strip_yellow, R.drawable.note_yellow, R.drawable.tag_yellow, R.drawable.tag_orange -> Sunny
    else -> Milky
}
private val Sunny = brighter(1.03f, 1.04f, 1.09f)
private val Milky = brighter(1f, 1.012f, 1.05f)
private val NightPage = brighter(.146f, .178f, .276f)
private val NightCard = brighter(.20f, .242f, .357f)
private val NightNote = brighter(.27f, .286f, .46f)
private val NightFront = brighter(.78f, .78f, .87f)
private fun brighter(r: Float, g: Float, b: Float) = ColorFilter.colorMatrix(ColorMatrix().apply { setToScale(r, g, b, 1f) })

/** 종이의 안쪽 질감만 옅게 쓴다. 글씨가 올라가는 면의 외곽선은 늘려 그려도 같은 두께다. */
@Composable
private fun Modifier.neat(id: Int, texture: ImageBitmap, extendBottom: Boolean): Modifier {
    val tag = id == R.drawable.tag_yellow || id == R.drawable.tag_orange || id == R.drawable.tag_blue || id == R.drawable.tag_red
    val night = LocalNight.current
    val filter = if (night) paperFilter(id) else null
    val color = when (id) {
        R.drawable.tag_blue, R.drawable.btn_blue -> Crayon.FixedBlue
        R.drawable.tag_yellow, R.drawable.strip_yellow, R.drawable.btn_yellow -> Color(0xFFFFD56E)
        R.drawable.tag_orange -> Color(0xFFFFA95B)
        R.drawable.tag_red -> Color(0xFFCB3D31)
        else -> if (night) Crayon.NightPaper else Crayon.Cream
    }
    return drawWithCache {
        val line = if (tag) 1.2.dp.toPx() else 1.5.dp.toPx()
        val inset = line / 2 + 1.dp.toPx()
        val radius = if (tag) 7.dp.toPx() else 10.dp.toPx()
        val bottom = if (extendBottom) size.height + radius + line else size.height - inset
        val shape = Path().apply { addRoundRect(RoundRect(Rect(inset, inset, size.width - inset, bottom), CornerRadius(radius))) }
        val edge = Stroke(line)
        onDrawBehind {
            drawPath(shape, color)
            clipPath(shape) {
                drawImage(texture, srcOffset = IntOffset(texture.width / 6, texture.height / 4),
                    srcSize = IntSize(texture.width * 2 / 3, texture.height / 2), dstSize = size.toIntSize(), alpha = .42f, colorFilter = filter)
            }
            drawPath(shape, if (night) Color(0xFF8592B0) else Color(0xFF303953), style = edge)
        }
    }
}

@Composable
fun Pic(@DrawableRes id: Int, modifier: Modifier = Modifier, description: String? = null) =
    Image(BitmapPainter(LocalArt.current[id]), description, modifier)
