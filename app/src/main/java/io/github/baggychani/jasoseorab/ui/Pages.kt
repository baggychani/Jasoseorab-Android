package io.github.baggychani.jasoseorab.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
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
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.baggychani.jasoseorab.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.min

sealed interface Page {
    data class App(val id: String) : Page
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

    /** 글을 고치는 종이. 펼쳐 둔 동안에는 그 밑의 글이 바뀌면 안 된다. */
    val edits get() = when (this) { is App, Trash, Find, Tools, Drive, PickKind -> false; else -> true }

    /** 앱이 뒤에서 꺼졌다 다시 열려도 쓰던 자리로 돌아오게 적어 두는 글. 잠깐 여는 종이는 적지 않는다. */
    fun note(): String? = when (this) {
        is App -> "app/$id"
        is Answer -> "answer/$pid/$qid"
        is Note -> "note/$id"
        is SpecCard -> "spec/$id"
        else -> null
    }

    companion object {
        fun read(note: String): Page? = note.split('/').let {
            when (it[0]) { "app" -> App(it[1]); "answer" -> Answer(it[1], it[2]); "note" -> Note(it[1]); "spec" -> SpecCard(it[1]); else -> null }
        }
    }
}

/** 화면 위로 뽑아 놓은 종이 한 장. t가 0이면 뽑힌 자리에 있고 1이면 다 펼쳐진 것이다. */
@Stable
class Sheet(val page: Page, val origin: Rect?, shown: Boolean) {
    val t = Animatable(if (shown) 1f else 0f)
    var pull by mutableFloatStateOf(0f)
    var leaving by mutableStateOf(false)
    var tossed by mutableStateOf(false)
    var place = Rect.Zero
}

@Stable
class Pages(private val scope: CoroutineScope) {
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
        val sheet = Sheet(page, origin?.takeIf { it.width > 1 && it.height > 1 }, shown = calm)
        stack += sheet
        if (!calm) scope.launch { sheet.t.animateTo(1f, tween(340, easing = CubicBezierEasing(.2f, 1.15f, .4f, 1f))) }
    }

    fun close(sheet: Sheet? = top) {
        if (sheet == null || sheet.leaving) return
        focus.clearFocus()
        sheet.leaving = true
        scope.launch {
            if (!calm) sheet.t.animateTo(0f, tween(260, easing = CubicBezierEasing(.42f, 0f, 1f, 1f)))
            stack -= sheet
        }
    }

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

private fun GraphicsLayerScope.pose(s: Sheet, h: Float) {
    val t = s.t.value
    if (s.tossed) {
        // 1 → .45: 구겨지기 시작, → 0: 작게 뭉쳐 사라진다.
        val u = 1 - t
        val a = min(1f, u / .55f); val b = ((u - .55f) / .45f).coerceIn(0f, 1f)
        scaleX = lerp(lerp(1f, .62f, a), .22f, b); scaleY = lerp(lerp(1f, .7f, a), .18f, b); rotationZ = lerp(lerp(0f, -7f, a), -24f, b); alpha = 1 - b
        return
    }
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
fun BoxScope.PageStack(pages: Pages, height: Float, content: @Composable ColumnScope.(Sheet) -> Unit) {
    pages.focus = LocalFocusManager.current
    for ((i, sheet) in pages.stack.withIndex()) key(sheet) {
        val covered = pages.stack.drop(i + 1).any { !it.leaving }
        Box(
            Modifier.matchParentSize()
                .windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.navigationBars).union(WindowInsets.ime))
                .then(if (covered) Modifier.clearAndSetSemantics { } else Modifier),
        ) {
            val small = sheet.page.small
            Column(
                (if (small) Modifier.align(BiasAlignment(0f, -.2f)).padding(vertical = 10.dp).width(352.dp).heightIn(max = 460.dp)
                else Modifier.align(Alignment.TopCenter).padding(vertical = 6.dp).width(390.dp))
                    .fillMaxHeight()
                    .onPlaced { sheet.place = it.boundsInRoot() }
                    .graphicsLayer { pose(sheet, height) }
                    .semantics { paneTitle = sheet.page.title }
                    .art(sheet.page.paper)
                    // 종이의 빈 곳을 눌러도 밑의 종이가 눌리지 않게 한다.
                    .pointerInput(Unit) { },
            ) {
                CompositionLocalProvider(LocalSheet provides sheet) { content(sheet) }
            }
        }
    }
}

private val Page.small get() = this is Page.Note || this is Page.SpecCard || this is Page.PickKind
private val Page.paper get() = when (this) {
    is Page.Note -> if (fresh) R.drawable.sheet_yellow else noteColor(id).sheet
    is Page.SpecCard, Page.PickKind -> R.drawable.sheet_cream
    else -> R.drawable.page
}
private val Page.title get() = when (this) {
    is Page.App -> "지원서"; is Page.Answer -> "답변 쓰기"; is Page.Past -> "지난 글"; is Page.EditQuestion -> "문항 고치기"; is Page.AddQuestions -> "문항 더하기"
    is Page.EditApp -> "지원 정보"; Page.NewApp -> "새 지원서"; is Page.Note -> "소재"; Page.PickKind -> "새 스펙"; is Page.SpecCard -> "스펙"; Page.Trash -> "휴지통"
    Page.Find -> "찾기"; Page.Tools -> "백업"; Page.Drive -> "PC와 잇기"
}

/** 종이의 윗부분. 여기를 잡고 내리면 도로 들어간다. */
@Composable
fun Grab(content: @Composable ColumnScope.() -> Unit) {
    val sheet = LocalSheet.current
    val pages = LocalPages.current
    Column(Modifier.fillMaxWidth().pointerInput(sheet) {
        detectVerticalDragGestures(
            onDragEnd = { if (sheet.pull > 90.dp.toPx()) pages.close(sheet) else sheet.pull = 0f },
            onDragCancel = { sheet.pull = 0f },
        ) { change, dy -> change.consume(); sheet.pull = (sheet.pull + dy).coerceAtLeast(0f) }
    }.padding(start = 26.dp, end = 26.dp, top = 24.dp, bottom = 12.dp), content = content)
}

@Composable
fun ColumnScope.Body(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) = Column(modifier.weight(1f).fillMaxWidth().padding(horizontal = 26.dp), content = content)

/** 종이 맨 아래의 버튼들 */
@Composable
fun Acts(content: @Composable RowScope.() -> Unit) =
    Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 22.dp), Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), content = content)
