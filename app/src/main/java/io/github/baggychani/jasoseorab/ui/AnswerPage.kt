package io.github.baggychani.jasoseorab.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.baggychani.jasoseorab.Desk
import io.github.baggychani.jasoseorab.R
import io.github.baggychani.jasoseorab.core.LimitUnit
import io.github.baggychani.jasoseorab.core.Project
import io.github.baggychani.jasoseorab.core.Question
import io.github.baggychani.jasoseorab.core.format
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/** 답변 종이 한 장에서 여러 탭을 오간다. 도구는 지금 쓰고 있는 문항에만 적용한다. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ColumnScope.AnswerPage(desk: Desk) {
    val pages = LocalPages.current
    val sheet = LocalSheet.current
    val tabs = pages.answers
    if (sheet !== tabs.sheet) return
    val layout = tabs.layout
    val current = layout.active ?: return Gone()
    val p = desk.project(current.pid) ?: return
    val q = p.question(current.qid) ?: return
    val draft = tabs.editor(current) ?: return
    val focus = LocalFocusManager.current
    val context = LocalContext.current
    val requests = remember { mutableMapOf<Page.Answer, FocusRequester>() }
    fun request(tab: Page.Answer) = requests.getOrPut(tab) { FocusRequester() }
    var picker by rememberSaveable { mutableStateOf<PickAnswer?>(null) }
    fun pick(mode: PickAnswer) {
        tabs.flush()
        focus.clearFocus()
        picker = mode
    }
    val typing = WindowInsets.isImeVisible

    // 감시는 칸의 순서와 따로 둔다. 좌우 교환, 자판, 회전이 늦게 온 마지막 글자를 덮지 않는다.
    for (tab in layout.visible) key(tab) {
        val opened = tabs.editor(tab)
        if (opened != null) WatchAnswer(tabs, opened)
    }
    val incoming = desk.incoming
    LaunchedEffect(incoming) {
        if (incoming != null) {
            tabs.editor(Page.Answer(incoming.projectId, incoming.questionId))?.take(incoming.text)
            desk.incoming = null
        }
    }
    LaunchedEffect(sheet) {
        if (q.isEmpty && !pages.calm) {
            while (sheet.t.isRunning) delay(30)
            if (pages.top == sheet && tabs.layout.active == current && picker == null) runCatching { request(current).requestFocus() }
        }
    }

    if (picker != null) {
        BackHandler { picker = null }
        AnswerPicker(tabs, picker!!) { picker = null }
        return
    }

    BoxWithConstraints(Modifier.fillMaxSize().onPreviewKeyEvent { event ->
        if (!event.isCtrlPressed || event.type != KeyEventType.KeyDown || pages.top != sheet) false
        else when (event.key) {
            Key.W -> { focus.clearFocus(); tabs.close(current); true }
            Key.T -> { pick(PickAnswer.New); true }
            Key.Tab -> { focus.clearFocus(); tabs.step(if (event.isShiftPressed) -1 else 1); true }
            Key.Z -> { if (event.isShiftPressed) draft.redo(desk) else draft.undo(desk); true }
            Key.Y -> { draft.redo(desk); true }
            else -> false
        }
    }) {
        val wide = maxWidth >= 550.dp
        val short = maxHeight < 420.dp
        val tiny = maxHeight < if (layout.split && !wide) 278.dp else 215.dp
        val drag = remember { TabDrag() }
        var headed by remember { mutableStateOf(false) }
        var menu by remember { mutableStateOf(false) }
        Column(Modifier.fillMaxSize()) {
            if (!tiny) Grab(PaddingValues(start = 8.dp, end = 8.dp, top = if (short || typing) 0.dp else 6.dp)) {
                TabStrip(tabs, drag, wide, { pick(PickAnswer.New) }) { menu = true }
                if (!layout.split) SingleHeading(p, q, tabs, typing, short)
            }

            Box(Modifier.weight(1f).fillMaxWidth().place(drag.body)) {
                if (layout.split) {
                    SplitAnswers(tabs, wide, tiny, drag.divider, { headed = it }, ::request)
                } else key(current) {
                    AnswerField(tabs, draft, request(current), "답변", Modifier.fillMaxSize(), split = false)
                }
                DropHint(drag, wide)
            }
            if (!tiny) AnswerTools(tabs, draft, p, q, typing, wide, layout.split && headed, ::request)
        }
        if (menu && !tiny) Drop({ menu = false }, buildList {
            if (layout.split) add("한 칸으로 쓰기" to { focus.clearFocus(); tabs.join() }) else add("나란히 쓰기" to { pick(PickAnswer.Beside) })
            add("지난 글" to { tabs.flush(); pages.open(Page.Past(p.id, q.id)) })
            if (draft.field.text.isNotBlank()) add("답변 복사" to { context.copy(draft.field.text.toString()) })
            add("문항 고치기" to { tabs.flush(); pages.open(Page.EditQuestion(p.id, q.id)) })
        })
    }
}

@Composable
private fun SingleHeading(p: Project, q: Question, tabs: AnswerTabs, typing: Boolean, short: Boolean) {
    val at = p.questions.indexOfFirst { it.id == q.id }
    var whole by remember(p.id, q.id) { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    if (!short && !typing && p.questions.size > 1) {
        val scroll = rememberScrollState()
        val density = LocalDensity.current
        LaunchedEffect(at, scroll.maxValue) {
            scroll.scrollTo(with(density) { ((at - 3).coerceAtLeast(0) * 44).dp.roundToPx() })
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(scroll).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            p.questions.forEachIndexed { i, other ->
                val chosen = other.id == q.id
                Box(Modifier.semantics { contentDescription = "${i + 1}번 문항으로"; selected = chosen }
                    .press { focus.clearFocus(); tabs.open(Page.Answer(p.id, other.id)) }
                    .width(44.dp).height(44.dp), Alignment.CenterStart) {
                    Number(i + 1, art = if (chosen) Crayon.Blue else if (other.isEmpty) Crayon.Cream else Crayon.Yellow, size = if (chosen) 30.dp else 26.dp)
                }
            }
        }
    }
    val compact = typing || short
    Column(Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = if (compact) 0.dp else 6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (p.isArchived) Tag("보관 중", Modifier.padding(end = 6.dp), art = R.drawable.tag_blue)
            Txt(titleOf(q, at), hand(if (compact) 18.0 else 20.0, 1.35), Modifier.weight(1f).semantics { heading() }, lines = if (compact) 1 else 3)
        }
        if (q.prompt.isNotBlank() && !compact) {
            Txt(q.prompt, plain(14.5, 1.5), Modifier.padding(top = 2.dp).press(label = if (whole) "질문 접기" else "질문 펼치기") { whole = !whole }, color = Crayon.Soft, lines = if (whole) 6 else 2)
        }
    }
}

@Composable
private fun AnswerField(tabs: AnswerTabs, draft: AnswerDraft, request: FocusRequester, label: String, modifier: Modifier, split: Boolean, gap: Dp = AskGap) {
    val pad = if (split) 16.dp else 26.dp
    Paper(
        draft.field, "여기에 써 보세요", if (split) plain(16.0, 1.6) else plain(17.0, 1.75),
        modifier.focusRequester(request).onFocusChanged { focus ->
            draft.focused = focus.isFocused
            if (focus.isFocused && draft.tab != tabs.layout.active) tabs.open(draft.tab)
        },
        label = label, padding = PaddingValues(start = pad, end = pad, top = gap, bottom = if (split) 4.dp else 12.dp),
        scroll = draft.scroll,
    )
}

@Composable
private fun SplitAnswers(tabs: AnswerTabs, wide: Boolean, tiny: Boolean, divider: Place, headed: (Boolean) -> Unit, request: (Page.Answer) -> FocusRequester) {
    val layout = tabs.layout
    val opened = layout.items.mapNotNull { tabs.desk.project(it.pid) }.distinctBy { it.id }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val length = if (wide) constraints.maxWidth else constraints.maxHeight
        val span = (length - with(LocalDensity.current) { 36.dp.toPx() }).coerceAtLeast(1f)
        // 자판이 커도 두 칸 모두 최소 한 줄을 쓸 수 있어야 한다. 원래 비율은 그대로 둔다.
        val compact = tiny || (!wide && maxHeight < 298.dp)
        val showHeading = wide || maxHeight >= 165.dp
        SideEffect { headed(showHeading) }
        val minimum = if (wide) .3f else (with(LocalDensity.current) { (if (compact) 65.dp else 104.dp).toPx() } / span).coerceAtMost(.5f)
        val share = layout.share.coerceIn(minimum, 1f - minimum)
        val pane: @Composable (Page.Answer, Modifier, String) -> Unit = { tab, modifier, side ->
            val p = tabs.desk.project(tab.pid)
            val q = p?.question(tab.qid)
            val draft = tabs.editor(tab)
            if (p != null && q != null && draft != null) Column(modifier) {
                val active = layout.active == tab
                val num = p.questions.indexOfFirst { it.id == q.id } + 1
                val label = listOfNotNull("보관 중".takeIf { p.isArchived }, p.nameTag(opened).takeIf { opened.size > 1 }, "${num}번", q.title.takeIf { it.isNotBlank() }).joinToString(" · ")
                if (showHeading) Row(Modifier.fillMaxWidth().semantics { selected = active }
                    .press(label = "${side}에서 쓰기") { tabs.open(tab); request(tab).requestFocus() }
                    .padding(start = 16.dp, end = 16.dp, top = if (compact) 1.dp else 10.dp, bottom = if (compact) 1.dp else 0.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (active) Txt("✎ ", plain(15.0, 1.15), color = Crayon.Blue)
                    Txt(label, hand(if (compact) 15.0 else 18.0), Modifier.weight(1f).semantics { heading() }, color = if (active) Crayon.Blue else Crayon.Soft, lines = 1)
                    val limit = p.limitOf(q)
                    val text = draft.field.text.toString()
                    if (tiny && active && !draft.field.selection.collapsed) {
                        CopySelection(tabs, draft, wide, request, compact = true)
                    } else {
                        val over = limit.isOver(text)
                        val progress = (if (over) "초과 " else "") + limit.progress(text)
                        Txt(progress, plain(13.0, 1.3), Modifier.padding(start = 6.dp), color = if (over) Crayon.Over else Crayon.Soft, lines = 1)
                    }
                }
                AnswerField(tabs, draft, request(tab), "$side 답변", Modifier.weight(1f).fillMaxWidth(), split = true, gap = if (compact) 4.dp else 34.dp)
            } else Box(modifier)
        }
        if (wide) Row(Modifier.fillMaxSize()) {
            layout.pair.forEachIndexed { i, tab ->
                if (i == 1) Divider(tabs, true, span, divider)
                key(tab) { pane(tab, Modifier.fillMaxHeight().weight(if (i == 0) share else 1f - share), if (i == 0) "왼쪽" else "오른쪽") }
            }
        } else Column(Modifier.fillMaxSize()) {
            layout.pair.forEachIndexed { i, tab ->
                if (i == 1) Divider(tabs, false, span, divider)
                key(tab) { pane(tab, Modifier.fillMaxWidth().weight(if (i == 0) share else 1f - share), if (i == 0) "윗칸" else "아랫칸") }
            }
        }
    }
}

/** 한 번 누르면 두 칸을 맞바꾸고 끌면 첫 칸의 너비나 높이가 달라진다. */
@Composable
private fun Divider(tabs: AnswerTabs, wide: Boolean, span: Float, divider: Place) {
    val focus = LocalFocusManager.current
    val share = tabs.layout.share
    val orientation = if (wide) Orientation.Horizontal else Orientation.Vertical
    val drag = rememberDraggableState { delta -> tabs.resize(tabs.layout.share + delta / span) }
    val first = if (wide) "왼쪽" else "윗칸"
    Box((if (wide) Modifier.width(36.dp).fillMaxHeight() else Modifier.fillMaxWidth().height(36.dp))
        .place(divider).semantics {
            contentDescription = "두 문항 자리 바꾸기"
            stateDescription = "$first ${(share * 100).roundToInt()}%"
            customActions = listOf(
                CustomAccessibilityAction("$first 넓히기") { tabs.resize(share + .05f); true },
                CustomAccessibilityAction("$first 좁히기") { tabs.resize(share - .05f); true },
                CustomAccessibilityAction("같은 크기로") { tabs.resize(.5f); true },
            )
        }
        .draggable(drag, orientation, onDragStopped = { tabs.save() })
        .press { focus.clearFocus(); tabs.swap() }
        .drawBehind {
            val middle = if (wide) Offset(0f, center.y) else Offset(center.x, 0f)
            drawLine(Crayon.Line, center - middle, center + middle, 1.5.dp.toPx(), StrokeCap.Round)
        }, Alignment.Center) {
        Box((if (wide) Modifier.width(32.dp).height(52.dp) else Modifier.width(60.dp).height(32.dp)).background(Crayon.Paper), Alignment.Center) {
            Txt(if (wide) "⇄" else "⇅", plain(20.0, 1.1), color = Crayon.Blue)
        }
    }
}

/** 클립보드에 자소서를 남기지 않고, 고른 범위만 다른 칸의 커서 뒤에 넣는다. */
@Composable
private fun CopySelection(tabs: AnswerTabs, draft: AnswerDraft, wide: Boolean, request: (Page.Answer) -> FocusRequester, compact: Boolean = false) {
    val pair = tabs.layout.pair
    val other = pair.firstOrNull { it != draft.tab } ?: return
    val side = if (wide) (if (other == pair.first()) "왼쪽" else "오른쪽")
        else if (other == pair.first()) "윗칸" else "아랫칸"
    val focus = LocalFocusManager.current
    val range = draft.field.selection
    val text = draft.field.text
    val label = "${side}에 복사"
    fun copy() {
        val target = tabs.editor(other) ?: return
        if (range.collapsed || draft.field.text != text) return
        val words = text.subSequence(range.min, range.max).toString()
        focus.clearFocus()
        target.insertCopy(words)
        tabs.open(other)
        request(other).requestFocus()
    }
    if (compact) {
        Box(Modifier.height(28.dp).press { copy() }.padding(horizontal = 6.dp), Alignment.Center) {
            Txt(label, plain(14.0, 1.2, 600), color = Crayon.Blue, lines = 1)
        }
    } else Link(label) { copy() }
}

/** 답변 아래의 얇은 한 줄. 나머지 도구는 위의 점 세 개에 모아 글 쓸 자리를 넓힌다. */
@Composable
private fun AnswerTools(tabs: AnswerTabs, draft: AnswerDraft, p: Project, q: Question, typing: Boolean, wide: Boolean, counted: Boolean, request: (Page.Answer) -> FocusRequester) {
    val focus = LocalFocusManager.current
    val limit = p.limitOf(q)
    val field = draft.field
    val text = field.text.toString()
    val over = limit.isOver(text)
    Row(Modifier.fillMaxWidth().height(40.dp).padding(start = 26.dp, end = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        if (tabs.layout.split && !field.selection.collapsed) {
            Row(Modifier.weight(1f)) { CopySelection(tabs, draft, wide, request) }
        } else {
            // 나란히 쓸 때는 칸마다 제목 옆에 글자 수가 있다.
            val words = listOfNotNull(
                limit.progress(text).takeIf { !counted },
                if (over) "${format(limit.measure(text) - limit.max)}${limit.suffix} 넘쳤어요"
                else "공백 제외".takeIf { !counted && limit.unit == LimitUnit.CharsNoSpace },
            )
            Txt(words.joinToString(" · "), plain(14.5, 1.3, 700), Modifier.weight(1f), color = if (over) Crayon.Over else Crayon.Soft, lines = 1)
        }
        Glyph(R.drawable.ic_undo, "되돌리기", enabled = draft.canUndo) { draft.undo(tabs.desk) }
        Glyph(R.drawable.ic_redo, "다시", enabled = draft.canRedo) { draft.redo(tabs.desk) }
        if (typing) Link("완료") { focus.clearFocus() }
    }
}
