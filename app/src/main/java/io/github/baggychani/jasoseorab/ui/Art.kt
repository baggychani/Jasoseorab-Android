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
import androidx.compose.ui.draw.paint
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.layout.ContentScale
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
            R.drawable.wall, R.drawable.wall_night, R.drawable.floor, R.drawable.floor_night, R.drawable.cab, R.drawable.inside, R.drawable.head,
            R.drawable.front_a, R.drawable.front_b, R.drawable.front_c, R.drawable.label, R.drawable.strip, R.drawable.strip_yellow, R.drawable.memo, R.drawable.bin, R.drawable.bin_empty,
            R.drawable.sheet_cream, R.drawable.sheet_blue, R.drawable.page, R.drawable.card, R.drawable.ball, R.drawable.search,
            R.drawable.note_cream, R.drawable.note_yellow, R.drawable.tag_yellow, R.drawable.tag_orange, R.drawable.tag_blue,
            R.drawable.btn_blue, R.drawable.btn_cream, R.drawable.btn_yellow, R.drawable.kind_cert, R.drawable.kind_lang, R.drawable.kind_award,
            R.drawable.kind_edu, R.drawable.kind_activity, R.drawable.kind_school,
            R.drawable.strip_search, R.drawable.card_blue, R.drawable.backup, R.drawable.pc_on, R.drawable.pc_off, R.drawable.pc_busy, R.drawable.pc_warn, R.drawable.pc_turn,
        )
    }
}

val LocalArt = staticCompositionLocalOf<Art> { error("그림이 없음") }

/** 색연필로 그린 종이를 바탕에 깐다. 시안의 background-size: 100% 100%와 같다. */
@Composable
fun Modifier.art(@DrawableRes id: Int): Modifier = paint(BitmapPainter(LocalArt.current[id]), sizeToIntrinsics = false, contentScale = ContentScale.FillBounds)

@Composable
fun Pic(@DrawableRes id: Int, modifier: Modifier = Modifier, description: String? = null) =
    Image(BitmapPainter(LocalArt.current[id]), description, modifier)
