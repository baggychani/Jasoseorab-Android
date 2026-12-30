package io.github.baggychani.jasoseorab.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import io.github.baggychani.jasoseorab.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.min
import kotlin.math.roundToInt

sealed interface Page {
    data class App(val id: String) : Page
    data object Archive : Page
    data class AppMenu(val id: String) : Page
    data class Answer(val pid: String, val qid: String) : Page
    data class Past(val pid: String, val qid: String) : Page
    data class EditQuestion(val pid: String, val qid: String) : Page
    data class AddQuestions(val pid: String) : Page
    data class EditApp(val id: String) : Page
    data object NewApp : Page
    data class Note(val id: String, val fresh: Boolean = false) : Page
    data object PickKind : Page
    data class SpecCard(val id: String) : Page
    data object Trash : Page
    data object Find : Page
    data object Tools : Page
    data object Drive : Page
    data object Update : Page
    data object News : Page
    data object Appearance : Page
    /** PC와 핸드폰에서 다르게 고친 글 고르기 */
    data class Choose(val key: String) : Page
    /** 소재나 스펙에 넣어 둔 사진이나 파일 보기 */
    data class Look(val owner: String, val name: String) : Page

    /** 글을 쓰고 고치는 종이. 화면을 가득 채우고, 펼쳐 둔 동안에는 그 밑의 글이 바뀌지 않는다. */
    val edits get() = when (this) { is App, is AppMenu, Archive, Trash, Find, Tools, Drive, PickKind, Update, News, Appearance, is Choose, is Look -> false; else -> true }

    /** 선과 글꼴을 반듯하게 쓰는 종이. 지원서를 읽고 쓰는 동안에는 글만 보이게 한다. */
    val neat get() = when (this) { is App, is Answer, is Past, is EditQuestion, is AddQuestions, is EditApp, NewApp -> true; else -> false }

    /** 앱이 뒤에서 꺼졌다 다시 열려도 쓰던 자리로 돌아오게 적어 두는 글. 잠깐 여는 종이는 적지 않는다. */
    fun note(): String? = when (this) {
        NewApp -> "new-app"
        is AddQuestions -> "add-questions/$pid"
        is App -> "app/$id"
        is Answer -> "answer/$pid/$qid"
        is Past -> "past/$pid/$qid"
        is Note -> "note/$id"
        is SpecCard -> "spec/$id"
        else -> null
    }

    companion object {
        fun read(note: String): Page? = note.split('/').let {
            if (note == "new-app") return NewApp
            if (it.size < 2 || it.any(String::isBlank)) return null
            when (it[0]) {
                "add-questions" -> AddQuestions(it[1])
                "app" -> App(it[1])
                "answer" -> it.getOrNull(2)?.let { q -> Answer(it[1], q) }
                "past" -> it.getOrNull(2)?.let { q -> Past(it[1], q) }
                "note" -> Note(it[1])
                "spec" -> SpecCard(it[1])
                else -> null
            }
        }
    }
}

/** 화면 위로 뽑아 놓은 종이 한 장. t가 0이면 뽑힌 자리에 있고 1이면 다 펼쳐진 것이다. */
@Stable
class Sheet(val page: Page, val origin: Rect?, shown: Boolean, val neat: Boolean = page.neat) {
    // 작성 중인 양식과 내보내기 창은 화면 재생성 뒤에도 같은 Compose 상태를 찾는다.
    // 자동 저장되는 편집기는 기존대로 저장소에서 다시 읽는다.
    val stateKey: Any = when (page) {
        Page.NewApp, is Page.AddQuestions, is Page.App -> page
        else -> this
    }
    val t = Animatable(if (shown) 1f else 0f)
    var pull by mutableFloatStateOf(0f)
    var leaving by mutableStateOf(false)
    var tossed by mutableStateOf(false)
    var place = Rect.Zero

    /** 가득 채우는 종이는 끌어 내리는 만큼 도로 멀어진다. */
    fun near(h: Float) = (t.value * (1 - pull / h)).coerceIn(0f, 1f)
    /** 종이가 떠나온 자리. 모르면 화면 가운데에서 조금 떨어져 있던 것으로 본다. */
    fun home(w: Float, h: Float) = origin ?: Rect(w * .07f, h * .07f, w * .93f, h * .93f)
}

@Stable
class Pages(private val scope: CoroutineScope) {
    internal lateinit var answers: AnswerTabs
    val stack = mutableStateListOf<Sheet>()
    val top get() = stack.lastOrNull { !it.leaving }
    var calm = false
    /** 잠깐 종이를 뽑을 수 없는 때 */
    var locked: () -> Boolean = { false }
    /** 구긴 종이를 휴지통으로 던지는 중 */
    val ball = Animatable(0f)
    lateinit var focus: FocusManager

    fun open(page: Page, origin: Rect? = null) {
        if (top?.page == page || locked()) return
        focus.clearFocus()
        // 반듯한 종이 위에 겹쳐 펼치는 것도 같은 모양으로 둔다.
        val sheet = Sheet(page, origin?.takeIf { it.width > 1 && it.height > 1 }, shown = calm, neat = page.neat || top?.neat == true)
        stack += sheet
        if (!calm) scope.launch { sheet.t.animateTo(1f, if (page.edits) tween(420, easing = CubicBezierEasing(.3f, 0f, .1f, 1f)) else tween(340, easing = CubicBezierEasing(.2f, 1.15f, .4f, 1f))) }
    }

    fun close(sheet: Sheet? = top) {
        if (sheet == null || sheet.leaving) return
        focus.clearFocus()
        sheet.leaving = true
        scope.launch {
            if (!calm) sheet.t.animateTo(0f, if (sheet.page.edits) tween(340, easing = CubicBezierEasing(.3f, 0f, .2f, 1f)) else tween(260, easing = CubicBezierEasing(.42f, 0f, 1f, 1f)))
            stack -= sheet
        }
    }

    /** 내리다 만 종이는 제자리로 돌아온다. */
    fun settle(sheet: Sheet) { if (calm) sheet.pull = 0f else scope.launch { animate(sheet.pull, 0f, animationSpec = tween(180)) { v, _ -> if (!sheet.leaving) sheet.pull = v } } }

    /** 종이를 구겨 아래 휴지통 쪽으로 던지고, 다 던진 다음 할 일을 한다. 그 위에 펼친 종이도 함께 치운다. */
    fun toss(onThrown: () -> Unit) {
        val sheet = top ?: return
        focus.clearFocus()
        sheet.tossed = true; sheet.leaving = true
        scope.launch {
            if (!calm) sheet.t.animateTo(0f, tween(260, easing = CubicBezierEasing(.42f, 0f, 1f, 1f)))
            stack -= sheet
            onThrown()
            if (!calm) { ball.snapTo(0f); ball.animateTo(1f, tween(620, easing = CubicBezierEasing(0f, 0f, .58f, 1f))); ball.snapTo(0f) }
        }
    }

    fun closeAll() { stack.toList().forEach { if (it != top) stack -= it }; close() }
    fun shut(page: Page) { stack.find { it.page == page }?.let(::close) }
}

val LocalPages = compositionLocalOf<Pages> { error("종이가 없음") }
val LocalSheet = compositionLocalOf<Sheet> { error("종이가 없음") }

/** 1 → .45: 구겨지기 시작, → 0: 작게 뭉쳐 사라진다. */
private fun GraphicsLayerScope.crumple(t: Float) {
    val u = 1 - t
    val a = min(1f, u / .55f); val b = ((u - .55f) / .45f).coerceIn(0f, 1f)
    scaleX = lerp(lerp(1f, .62f, a), .22f, b); scaleY = lerp(lerp(1f, .7f, a), .18f, b); rotationZ = lerp(lerp(0f, -7f, a), -24f, b); alpha = 1 - b
}

/** 쓰는 종이로 다가간다. 누른 자리에서 시작해, 글씨가 찌그러지지 않게 같은 비율로 커지며 화면을 가득 채운다. */
private fun GraphicsLayerScope.approach(s: Sheet, w: Float, h: Float) {
    if (s.tossed) return crumple(s.t.value)
    val t = s.near(h)
    val from = s.home(w, h)
    val k = lerp(from.width / w, 1f, t)
    transformOrigin = TransformOrigin(0f, 0f)
    scaleX = k; scaleY = k
    translationX = lerp(from.left, 0f, t); translationY = lerp(from.top, 0f, t)
    alpha = min(1f, t / if (s.origin == null) .3f else .12f)
    clip = true; shape = TopSlice(tall(s, w, h, t))
}

/** 지금 보이는 종이의 높이. 커지기 전의 길이로 잰다. */
private fun tall(s: Sheet, w: Float, h: Float, t: Float) = s.home(w, h).let { lerp(min(h, it.height * w / it.width), h, t) }

/** 쓰는 종이로 다가가는 동안 뒤의 것들도 같은 쪽으로 커진다. 다 다가가면 뒤에는 아무것도 그리지 않는다. */
fun GraphicsLayerScope.behind(above: List<Sheet>, w: Float, h: Float) {
    val near = above.filter { it.page.edits && !it.tossed }
    if (near.any { it.near(h) >= 1f }) { alpha = 0f; return }
    val s = near.firstOrNull() ?: return
    val t = s.near(h)
    val from = s.home(w, h)
    val k = lerp(1f, min(w / from.width, 1.7f), t)
    transformOrigin = TransformOrigin(0f, 0f)
    scaleX = k; scaleY = k
    // 커진 만큼만 움직여, 방의 바깥이 드러나지 않게 한다.
    translationX = (lerp(from.center.x, w / 2, t) - from.center.x * k).coerceIn(w * (1 - k), 0f)
    translationY = (lerp(from.center.y, h / 2, t) - from.center.y * k).coerceIn(h * (1 - k), 0f)
}

private fun GraphicsLayerScope.pose(s: Sheet, h: Float) {
    val t = s.t.value
    if (s.tossed) return crumple(t)
    val b = s.place
    val from = s.origin
    if (from == null || b.width < 1 || b.height < 1) {
        translationY = lerp(h, 0f, t); rotationZ = lerp(3f, 0f, t)
    } else {
        val high = min(from.height, from.width * b.height / b.width)
        translationX = lerp(from.center.x - b.center.x, 0f, t)
        translationY = lerp(from.top + high / 2 - b.center.y, 0f, t)
        scaleX = lerp(from.width / b.width, 1f, t); scaleY = lerp(high / b.height, 1f, t)
    }
    translationY += s.pull * t.coerceIn(0f, 1f)
    rotationZ += s.pull / density / 90
    alpha = if (s.leaving) min(1f, t / .15f).coerceAtLeast(0f) else if (from == null) 1f else min(1f, .5f + t)
}

/** 펼친 종이들을 겹쳐 놓는다. 밑에 깔린 종이도 그대로 두어, 돌아오면 쓰던 자리와 되돌리기가 남아 있다. */
@Composable
fun BoxScope.PageStack(pages: Pages, w: Float, h: Float, content: @Composable ColumnScope.(Sheet) -> Unit) {
    pages.focus = LocalFocusManager.current
    for ((i, sheet) in pages.stack.withIndex()) key(sheet.stateKey) { CompositionLocalProvider(LocalNeat provides sheet.neat) {
        val above = pages.stack.drop(i + 1)
        val covered = above.any { !it.leaving }
        val bars = WindowInsets.statusBars.union(WindowInsets.navigationBars).union(WindowInsets.ime)
        val overview = sheet.page is Page.App
        val margins = Modifier.windowInsetsPadding(if (overview) bars.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal) else bars)
        val inside: @Composable ColumnScope.() -> Unit = { CompositionLocalProvider(LocalSheet provides sheet) { content(sheet) } }
        Box(Modifier.matchParentSize().graphicsLayer { behind(above, w, h) }.then(if (covered) Modifier.clearAndSetSemantics { } else Modifier)) {
            if (sheet.page.edits) {
                val paper = LocalArt.current[R.drawable.page]
                val tint = paperFilter(R.drawable.page)
                val cover = sheet.page.cover?.let { LocalArt.current[it] }
                Box(Modifier.fillMaxSize().graphicsLayer { approach(sheet, w, h) }.semantics { paneTitle = sheet.page.title }.pointerInput(Unit) { }.drawBehind {
                    // 다가갈수록 종이의 테두리는 화면 밖으로 밀려난다.
                    val t = if (sheet.tossed) sheet.t.value else sheet.near(h)
                    val out = lerp(0f, maxOf(14.dp.toPx(), w * .036f), t)
                    val high = if (sheet.tossed) h else tall(sheet, w, h, t)
                    fun lay(art: ImageBitmap, seen: Float) = drawImage(art, dstOffset = IntOffset(-out.roundToInt(), -out.roundToInt()), dstSize = IntSize((w + 2 * out).roundToInt(), (high + 2 * out).roundToInt()), alpha = seen, colorFilter = tint)
                    lay(paper, 1f)
                    if (cover != null && t < .5f && !sheet.tossed) lay(cover, 1 - t * 2)
                }) {
                    Column(margins.align(Alignment.TopCenter).width(if (sheet.page is Page.Answer) 900.dp else 390.dp).fillMaxHeight().graphicsLayer { alpha = if (sheet.tossed) 1f else ((sheet.near(h) - .06f) / .4f).coerceIn(0f, 1f) }, content = inside)
                }
            } else Box(margins.fillMaxSize()) {
                val small = sheet.page.small
                Column(
                    (if (sheet.page == Page.Appearance) Modifier.align(Alignment.Center).padding(vertical = 10.dp).width(346.dp).heightIn(max = 360.dp)
                    else if (sheet.page.wraps) Modifier.align(BiasAlignment(0f, -.2f)).padding(vertical = 10.dp).width(352.dp)
                    else if (small) Modifier.align(BiasAlignment(0f, -.2f)).padding(vertical = 10.dp).width(352.dp).heightIn(max = 460.dp)
                    else if (overview) Modifier.align(Alignment.TopCenter).padding(top = 6.dp).width(390.dp)
                    else Modifier.align(Alignment.TopCenter).padding(vertical = 6.dp).width(390.dp))
                        // 연동과 백업 화면은 내용만큼만 펼친다. 적을 것이 없는 아래쪽을 비워 두지 않는다.
                        .then(if (sheet.page.wraps) Modifier else Modifier.fillMaxHeight())
                        .onPlaced { sheet.place = it.boundsInRoot() }
                        .graphicsLayer { pose(sheet, h) }
                        .semantics { paneTitle = sheet.page.title }
                        .then(if (sheet.page.wraps) Modifier.wrapArt(R.drawable.sheet_cream) else Modifier.art(if (small) R.drawable.sheet_cream else R.drawable.page, extendBottom = overview))
                        // 종이의 빈 곳을 눌러도 밑의 종이가 눌리지 않게 한다.
                        .pointerInput(Unit) { }
                        // 지원서 종이는 화면 끝까지, 글은 하단 탐색 영역 위까지만.
                        .then(if (overview) Modifier.windowInsetsPadding(bars.only(WindowInsetsSides.Bottom)).padding(bottom = 6.dp) else Modifier),
                    content = inside,
                )
            }
        }
    } }
}

private val Page.small get() = this is Page.PickKind || this is Page.Update || this is Page.News || this is Page.AppMenu || this is Page.Appearance
/** 내용만큼만 펼치는 종이 */
private val Page.wraps get() = this == Page.Drive || this == Page.Tools
/** 다가가기 전에 보이던 종이 */
private val Page.cover get() = when (this) {
    is Page.Note -> if (fresh) R.drawable.strip_yellow else noteCard(id)
    Page.NewApp -> R.drawable.strip_yellow
    is Page.AddQuestions -> R.drawable.strip
    is Page.SpecCard -> R.drawable.card
    else -> null
}
private val Page.title get() = when (this) {
    Page.Appearance -> "화면 모드와 버전"
    Page.Archive -> "보관함"
    is Page.AppMenu -> "지원서 메뉴"
    is Page.App -> "지원서"; is Page.Answer -> "답변 쓰기"; is Page.Past -> "지난 글"; is Page.EditQuestion -> "문항 고치기"; is Page.AddQuestions -> "문항 추가"
    is Page.EditApp -> "지원 정보"; Page.NewApp -> "새 지원서"; is Page.Note -> "소재"; Page.PickKind -> "새 스펙"; is Page.SpecCard -> "스펙"; Page.Trash -> "휴지통"
    Page.Find -> "찾기"; Page.Tools -> "백업"; Page.Drive -> "PC 연동"; Page.Update -> "새 버전"; Page.News -> "새로워진 점"; is Page.Choose -> "글 고르기"; is Page.Look -> "사진과 파일 보기"
}

/** 종이의 윗부분. 여기를 잡고 내리면 도로 들어간다. */
@Composable
fun Grab(padding: PaddingValues = PaddingValues(start = 26.dp, end = 26.dp, top = 24.dp, bottom = 12.dp), content: @Composable ColumnScope.() -> Unit) {
    val sheet = LocalSheet.current
    val pages = LocalPages.current
    Column(Modifier.fillMaxWidth().pointerInput(sheet) {
        detectVerticalDragGestures(
            onDragEnd = { if (sheet.pull > 90.dp.toPx()) pages.close(sheet) else pages.settle(sheet) },
            onDragCancel = { pages.settle(sheet) },
        ) { change, dy -> change.consume(); sheet.pull = (sheet.pull + dy).coerceAtLeast(0f) }
    }.padding(padding), content = content)
}

/** 지원서 안의 종이 맨 윗줄. 왼쪽 화살표로 닫고, 나머지는 모두 글에 내준다. */
@Composable
fun Top(title: String, trailing: @Composable () -> Unit = {}) = Grab(PaddingValues(start = 14.dp, end = 26.dp, top = 8.dp, bottom = 4.dp)) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Back()
        Txt(title, hand(25.0), Modifier.weight(1f).semantics { heading() }, lines = 1)
        trailing()
    }
}

@Composable
fun Back() {
    val pages = LocalPages.current
    val sheet = LocalSheet.current
    Glyph(R.drawable.ic_back, "닫기") { pages.close(sheet) }
}

@Composable
fun ColumnScope.Body(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) = Column(modifier.weight(1f).fillMaxWidth().padding(horizontal = 26.dp), content = content)

/** 종이 맨 아래의 버튼들 */
@Composable
fun Acts(content: @Composable RowScope.() -> Unit) =
    Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 8.dp, bottom = if (LocalNeat.current) 12.dp else 22.dp), Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), content = content)
