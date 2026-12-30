package io.github.baggychani.jasoseorab.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.core.graphics.createBitmap
import android.graphics.ImageDecoder
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.webkit.MimeTypeMap
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import io.github.baggychani.jasoseorab.PcLink
import io.github.baggychani.jasoseorab.R
import io.github.baggychani.jasoseorab.core.DriveTrouble
import io.github.baggychani.jasoseorab.core.Part
import io.github.baggychani.jasoseorab.core.PcFile
import io.github.baggychani.jasoseorab.core.partsOf
import io.github.baggychani.jasoseorab.core.textOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max

// PC에서 소재와 스펙에 넣어 둔 사진과 파일을 본다. 핸드폰에서는 보기만 하고, 넣고 빼는 것은 PC에서 한다.

// ---------- 사진이 든 글 ----------
/** 사진과 파일 사이의 글을 칸칸이 나눠 쓴다. 다시 이으면 PC에 적힌 글 그대로다. */
@Stable
class Parts(text: String) {
    private val parts = partsOf(text)
    val rows: List<Pair<Part, TextFieldState?>> = parts.map { it to (it as? Part.Words)?.let { w -> TextFieldState(w.text) } }
    val states = rows.mapNotNull { it.second }
    val plain get() = rows.size == 1
    val text get() = textOf(rows.map { (part, state) -> if (part is Part.Words) part.copy(text = state!!.text.toString()) else part })
}

@Composable
fun rememberParts(text: String) = remember { Parts(text) }

@Composable
fun PartsPaper(parts: Parts, link: PcLink, owner: String, placeholder: String, style: TextStyle, label: String, modifier: Modifier = Modifier) = Column(Modifier.fillMaxWidth()) {
    for ((part, state) in parts.rows) when (part) {
        is Part.Words -> Paper(state!!, if (parts.plain) placeholder else if (part.spare) "이어서 쓰기" else "", style, modifier.fillMaxWidth(), label = label, prose = true)
        is Part.Embed -> Embedded(link, owner, part)
    }
}

@Composable
private fun Embedded(link: PcLink, owner: String, part: Part.Embed) {
    val pages = LocalPages.current
    val file = link.files[owner]?.find { it.name == part.name }
    val open = { at: Rect -> pages.open(Page.Look(owner, part.name), at) }
    val missing = if (link.linked) "아직 PC에서 올라오지 않았어요" else "PC와 연동하면 보여요"
    if (!part.isPhoto) return FileRow(part.name, file?.let { sizeOf(it.size) } ?: missing, open)
    var trouble by remember { mutableStateOf<String?>(null) }
    // 아주 큰 사진은 눌렀을 때만 받는다.
    val photo by produceState<Bitmap?>(null, file?.md5) {
        if (file == null || file.size > 20L * 1024 * 1024) return@produceState
        try { trouble = null; value = link.fetch(file).let { withContext(Dispatchers.IO) { photoOf(it, 1200) } } } catch (e: CancellationException) { throw e } catch (e: Exception) { trouble = why(e) }
    }
    val image = photo
    if (image == null) FileRow(part.name, when { file == null -> missing; trouble != null -> trouble!!; file.size > 20L * 1024 * 1024 -> "${sizeOf(file.size)} · 누르면 받아서 보여요"; else -> "사진을 받고 있어요" }, open)
    else Image(image.asImageBitmap(), part.name, Modifier.padding(vertical = 8.dp).fillMaxWidth(part.percent / 100f).widthIn(max = image.width.dp).aspectRatio(image.width.toFloat() / image.height).press(label = "크게 보기", onClick = open))
}

@Composable
fun FileRow(name: String, hint: String, onClick: (Rect) -> Unit) = Row(Modifier.fillMaxWidth().padding(vertical = 4.dp).heightIn(min = 60.dp).press(label = "열어 보기", onClick = onClick).art(R.drawable.strip).padding(horizontal = 18.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) {
        Txt(name, plain(15.0, 1.35, 700), color = Crayon.Ink, lines = 2)
        Txt(hint, plain(13.5, 1.35), color = Crayon.Soft, lines = 1)
    }
}

fun sizeOf(bytes: Long) = when { bytes >= 1024 * 1024 -> "%.1fMB".format(bytes / 1048576.0); else -> "${max(1, bytes / 1024)}KB" }

private fun why(e: Throwable) = when ((e as? DriveTrouble)?.why) {
    DriveTrouble.Why.Offline -> "인터넷이 되면 보여요"
    DriveTrouble.Why.Login, DriveTrouble.Why.Permission -> "‘PC 연동’에서 다시 허용해 주세요"
    DriveTrouble.Why.Unsettled -> "PC에서 바뀌었어요. ‘PC 연동’에서 동기화해 주세요"
    DriveTrouble.Why.Busy -> "드라이브가 잠시 바빠요"
    else -> "열 수 없는 파일이에요"
}

// ---------- 크게 보기 ----------
@Composable
fun ColumnScope.LookPage(link: PcLink, page: Page.Look) {
    val pages = LocalPages.current
    val context = LocalContext.current
    val file = link.files[page.owner]?.find { it.name == page.name }
    var got by remember { mutableStateOf<Result<File>?>(null) }
    var turn by remember { mutableIntStateOf(0) }
    LaunchedEffect(file?.md5, turn) {
        got = null
        if (file != null) got = try { Result.success(link.fetch(file)) } catch (e: CancellationException) { throw e } catch (e: Exception) { Result.failure(e) }
    }
    Grab { Txt(page.name, plain(17.0, 1.4, 700), Modifier.semantics { heading() }, lines = 2) }
    Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 14.dp), Alignment.Center) {
        val here = got?.getOrNull()
        when {
            file == null -> Say(if (link.linked) "아직 PC에서 올라오지 않았어요.\nPC 자소서랍과 드라이브가 켜져 있는지 봐 주세요." else "PC와 연동하면 볼 수 있어요.")
            got == null -> Say("받고 있어요  ${sizeOf(file.size)}")
            here == null -> Column(horizontalAlignment = Alignment.CenterHorizontally) { Say(why(got!!.exceptionOrNull()!!)); Link("다시 받기") { turn++ } }
            else -> Leaves(here, file)
        }
    }
    Acts {
        got?.getOrNull()?.let { here -> Btn("다른 앱으로 열기") { context.openWith(here, page.name) } }
        Btn("닫기", R.drawable.btn_blue) { pages.close() }
    }
}

@Composable
private fun Say(text: String) = Txt(text, plain(16.0), Modifier.padding(20.dp), align = TextAlign.Center)

private fun photoOf(file: File, most: Int): Bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
    val k = max(info.size.width, info.size.height).toFloat() / most
    if (k > 1) decoder.setTargetSize((info.size.width / k).toInt().coerceAtLeast(1), (info.size.height / k).toInt().coerceAtLeast(1))
    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
}

/** 화면에 펼칠 것. 사진은 한 장, PDF는 쪽마다 한 장이다. */
private class Book(val shapes: List<Float>, val close: () -> Unit = {}, val draw: (page: Int, width: Int) -> Bitmap)

private fun bookOf(file: File, info: PcFile): Book? = when {
    info.isPhoto -> photoOf(file, 2600).let { b -> Book(listOf(b.width.toFloat() / b.height)) { _, _ -> b } }
    info.name.endsWith(".pdf", true) -> {
        val pdf = PdfRenderer(ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY))
        var open = true
        Book((0 until pdf.pageCount).map { i -> pdf.openPage(i).use { it.width.toFloat() / it.height } }, { synchronized(pdf) { open = false; pdf.close() } }) { i, width ->
            synchronized(pdf) {
                if (!open) createBitmap(width, 1) else pdf.openPage(i).use { p ->
                    createBitmap(width, (width.toLong() * p.height / p.width).coerceIn(1, 6000).toInt()).also {
                        it.eraseColor(android.graphics.Color.WHITE)
                        p.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    }
                }
            }
        }
    }
    else -> null
}

/** 두 손가락으로 벌리거나 두 번 눌러 키우고, 끌어서 움직인다. */
@Composable
private fun Leaves(file: File, info: PcFile) {
    val book by produceState<Result<Book?>?>(null, file) {
        value = withContext(Dispatchers.IO) { runCatching { bookOf(file, info) } }
    }
    val read = book ?: return
    val leaves = read.getOrNull() ?: return Say(if (read.isFailure) "파일을 읽지 못했어요.\n‘다른 앱으로 열기’를 눌러 주세요." else "이 파일은 다른 앱에서 볼 수 있어요.\n‘다른 앱으로 열기’를 눌러 주세요.")
    DisposableEffect(leaves) { onDispose { leaves.close() } }
    var zoom by remember { mutableFloatStateOf(1f) }
    val side = rememberScrollState(); val down = rememberLazyListState(); val scope = rememberCoroutineScope()
    fun grow(k: Float, at: Offset) {
        val next = (zoom * k).coerceIn(1f, 5f); val by = next / zoom - 1
        if (by == 0f) return
        zoom = next
        scope.launch { withFrameNanos { }; side.scrollBy((side.value + at.x) * by); down.scrollBy((down.firstVisibleItemScrollOffset + at.y) * by) }
    }
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds().pointerInput(leaves) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.changes.count { it.pressed } > 1) { grow(event.calculateZoom(), event.calculateCentroid()); event.changes.forEach { it.consume() } }
            } while (event.changes.any { it.pressed })
        }
    }.pointerInput(leaves) { detectTapGestures(onDoubleTap = { grow(if (zoom > 1.2f) 1 / zoom else 2.5f, it) }) }) {
        val base = constraints.maxWidth; val wide = maxWidth
        val sharp = if (zoom > 1.3f) (base * 2.2f).toInt().coerceAtMost(2600) else base
        LazyColumn(Modifier.horizontalScroll(side).width(wide * zoom).fillMaxHeight(), down, verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically)) {
            itemsIndexed(leaves.shapes) { i, shape ->
                val leaf by produceState<Bitmap?>(null, i, sharp) { value = withContext(Dispatchers.IO) { runCatching { leaves.draw(i, sharp) }.getOrNull() } ?: value }
                Box(Modifier.fillMaxWidth().aspectRatio(shape)) { leaf?.let { Image(it.asImageBitmap(), if (leaves.shapes.size > 1) "${info.name} ${i + 1}쪽" else info.name, Modifier.fillMaxSize()) } }
            }
        }
    }
}

private fun Context.openWith(file: File, name: String) {
    val uri = FileProvider.getUriForFile(this, "$packageName.files", file, name)
    val type = MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension) ?: "application/octet-stream"
    val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    view.clipData = ClipData.newRawUri(name, uri)
    try { startActivity(Intent.createChooser(view, name)) } catch (_: ActivityNotFoundException) { }
}
