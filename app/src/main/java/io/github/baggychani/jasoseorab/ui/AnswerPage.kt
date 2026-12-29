package io.github.baggychani.jasoseorab.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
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
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import io.github.baggychani.jasoseorab.Desk
import io.github.baggychani.jasoseorab.R
import io.github.baggychani.jasoseorab.core.LimitUnit
import io.github.baggychani.jasoseorab.core.Project
import io.github.baggychani.jasoseorab.core.Question
import io.github.baggychani.jasoseorab.core.format
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

private enum class AnswerSide(val label: String) {
    Top("윗칸"), Bottom("아랫칸"), Left("왼쪽"), Right("오른쪽");

    val opposite get() = when (this) {
        Top -> Bottom
        Bottom -> Top
        Left -> Right
        Right -> Left
    }
}

private sealed interface AnswerOverlay {
    data object Tabs : AnswerOverlay
    data object Menu : AnswerOverlay
    data class Question(val tab: Page.Answer) : AnswerOverlay
}

/** 답변 종이 한 장에서 여러 탭을 오간다. 도구는 지금 쓰고 있는 문항에만 적용한다. */
@Composable
fun ColumnScope.AnswerPage(desk: Desk) {
    // 서랍장의 폭에 맞춘 배율이 가로 화면에서까지 글과 도구를 키우지 않게 한다.
    val density = Density(LocalResources.current.displayMetrics.density, LocalDensity.current.fontScale)
    CompositionLocalProvider(LocalDensity provides density) { AnswerEditor(desk) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColumnScope.AnswerEditor(desk: Desk) {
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
    var overlay by remember { mutableStateOf<AnswerOverlay?>(null) }
    fun show(layer: AnswerOverlay) {
        tabs.flush()
        focus.clearFocus()
        overlay = layer
    }
    fun pick(mode: PickAnswer) {
        tabs.flush()
        focus.clearFocus()
        overlay = null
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
            if (pages.top == sheet && tabs.layout.active == current && picker == null && overlay == null) runCatching { request(current).requestFocus() }
        }
    }

    val covered = picker != null || overlay != null
    BoxWithConstraints(Modifier.fillMaxSize().onPreviewKeyEvent { event ->
        if (covered || !event.isCtrlPressed || event.type != KeyEventType.KeyDown || pages.top != sheet) false
        else when (event.key) {
            Key.W -> { focus.clearFocus(); tabs.close(current); true }
            Key.T -> { pick(PickAnswer.New); true }
            Key.Tab -> { focus.clearFocus(); tabs.step(if (event.isShiftPressed) -1 else 1); true }
            Key.Z -> { if (event.isShiftPressed) draft.redo(desk) else draft.undo(desk); true }
            Key.Y -> { draft.redo(desk); true }
            else -> false
        }
    }) {
        val width = maxWidth
        val wide = width >= 550.dp
        val compact = typing || maxHeight < 300.dp
        val drag = remember { TabDrag() }
        // 목록을 열면 자판이 내려가므로 열기 직전에 위쪽 도구가 보였는지 기억한다.
        var listTools by rememberSaveable { mutableStateOf(false) }
        val openList: () -> Unit = {
            listTools = compact
            if (tabs.layout.split) pick(PickAnswer.Select) else show(AnswerOverlay.Tabs)
        }
        // 공통 지원서명은 위에 한 번만 쓴다. 도구 줄을 접으면 문항 번호 옆으로 옮긴다.
        val shared = !compact && (!layout.split || layout.pair.all { it.pid == p.id })
        val opened = layout.items.mapNotNull { desk.project(it.pid) }.distinctBy { it.id }
        val company = p.nameTag(opened)
        // 맞은편 질문을 읽어도 쓰던 칸과 선택 위치는 그대로 둔다.
        fun readQuestion(tab: Page.Answer) = show(AnswerOverlay.Question(tab))
        fun toggleSplit() {
            overlay = null
            if (tabs.layout.split) { focus.clearFocus(); tabs.join() } else pick(PickAnswer.Beside)
        }

        Column(Modifier.fillMaxSize().then(if (covered) Modifier.clearAndSetSemantics { } else Modifier)) {
            if (!compact) AnswerBar(
                tabs, draft, if (shared) p.name else "문항 바꾸기", if (shared) company.removePrefix(p.name).trim() else "",
                openList, { show(AnswerOverlay.Menu) },
            )
            Box(Modifier.weight(1f).fillMaxWidth().place(drag.body)) {
                if (layout.split) {
                    SplitAnswers(tabs, wide, compact, shared, opened, drag.divider, openList, ::readQuestion, ::request)
                } else key(current) {
                    AnswerPane(tabs, draft, p, q, if (shared) null else company, null, Modifier.fillMaxSize(),
                        if (compact) 35.dp else 40.dp, typing, openList, ::readQuestion, ::request)
                }
                DropHint(drag, wide)
            }
        }

        when (val layer = overlay) {
            AnswerOverlay.Tabs -> OpenAnswerList(tabs, drag, wide, draft.takeIf { listTools }, { overlay = null },
                { pick(PickAnswer.Select) }, ::toggleSplit, { overlay = AnswerOverlay.Menu })
            AnswerOverlay.Menu -> AnswerMenu({ overlay = null }, buildList {
                add((if (layout.split) "한 칸으로 쓰기" else "나란히 쓰기") to ::toggleSplit)
                add("모든 문항 보기" to { listTools = compact; pick(PickAnswer.Select) })
                add("새 탭" to { pick(PickAnswer.New) })
                add("지난 글" to { tabs.flush(); pages.open(Page.Past(p.id, q.id)) })
                if (draft.field.text.isNotBlank()) add("답변 복사" to { context.copy(draft.field.text.toString()) })
                add("문항 고치기" to { tabs.flush(); pages.open(Page.EditQuestion(p.id, q.id)) })
                add("질문 펼치기" to { readQuestion(current) })
                if (layout.split) {
                    add("두 문항 자리 바꾸기" to { tabs.swap() })
                    add("같은 크기로 보기" to { tabs.resize(.5f); tabs.save() })
                }
                if (layout.items.size > 1) add("이 탭 닫기" to { tabs.close(current) })
            })
            is AnswerOverlay.Question -> {
                val tab = layer.tab
                val project = desk.project(tab.pid)
                val question = project?.question(tab.qid)
                val answer = tabs.editor(tab)
                if (project != null && question != null && answer != null) {
                    QuestionDetails(project, question, answer) { overlay = null }
                } else LaunchedEffect(tab) { overlay = null }
            }
            null -> picker?.let { mode ->
                if (mode == PickAnswer.Select && layout.split) {
                    // 고르는 동안 실제 쓰는 칸은 바꾸지 않는다. 화면을 돌려도 같은 문항을 교체한다.
                    var target by rememberSaveable { mutableStateOf<String?>(null) }
                    val replace = layout.pair.firstOrNull { it.note() == target }
                    if (replace == null) {
                        ChooseAnswerPane(tabs, wide, draft.takeIf { listTools },
                            choose = { target = it.note() },
                            menu = { picker = null; overlay = AnswerOverlay.Menu },
                            dismiss = { picker = null })
                    } else {
                        AnswerPicker(tabs, mode, wide, replace, reselect = { target = null }) { picker = null }
                    }
                } else AnswerPicker(tabs, mode, wide) { picker = null }
            }
        }
    }
}

@Composable
private fun AnswerBar(tabs: AnswerTabs, draft: AnswerDraft, title: String, suffix: String, list: () -> Unit, menu: () -> Unit) {
    val line = WritingColors.Ink.copy(alpha = .12f)
    val arrow = WritingColors.Muted
    Grab(PaddingValues(horizontal = 4.dp)) {
        Row(Modifier.fillMaxWidth().height(44.dp).drawBehind {
            drawLine(line, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
        }, verticalAlignment = Alignment.CenterVertically) {
            Back()
            Row(Modifier.weight(1f).fillMaxHeight().semantics {
                contentDescription = "문항 바꾸기"
                if (title != "문항 바꾸기") stateDescription = "$title $suffix".trimEnd()
            }.press { list() },
                verticalAlignment = Alignment.CenterVertically) {
                val style = plain(14.0, 1.3, 600)
                Txt(title, style, Modifier.weight(1f, false), color = WritingColors.Ink, lines = 1)
                if (suffix.isNotEmpty()) Txt(suffix, style, Modifier.padding(start = 4.dp), color = WritingColors.Ink, lines = 1)
                Box(Modifier.padding(start = 6.dp).size(15.dp).drawBehind {
                    val middle = Offset(center.x, size.height * .62f)
                    for (x in listOf(.24f, .76f)) drawLine(arrow,
                        Offset(size.width * x, size.height * .37f), middle, 1.5.dp.toPx(), StrokeCap.Round)
                })
            }
            Glyph(R.drawable.ic_undo, "되돌리기", enabled = draft.canUndo) { draft.undo(tabs.desk) }
            Glyph(R.drawable.ic_redo, "다시", enabled = draft.canRedo) { draft.redo(tabs.desk) }
            Glyph(R.drawable.ic_more, "답변 메뉴", onClick = menu)
        }
    }
}

/** 제목이 긴 문항도 질문 원문과 분량 기준을 잘리지 않게 읽을 수 있다. */
@Composable
private fun BoxScope.QuestionDetails(p: Project, q: Question, draft: AnswerDraft, dismiss: () -> Unit) {
    val limit = p.limitOf(q)
    val text = draft.field.text.toString()
    val at = p.questions.indexOfFirst { it.id == q.id }
    AnswerSheet("${p.name} ${at + 1}번", "질문 접기", dismiss) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(start = 17.dp, end = 17.dp, bottom = 20.dp, top = 6.dp)) {
            val title = q.title.ifBlank { q.prompt }
            if (title.isNotBlank()) Prose(title, plain(16.0, 1.4, 600), Modifier.semantics { heading() })
            if (q.hasSeparatePrompt) Prose(q.prompt, plain(15.0), Modifier.padding(top = 8.dp))
            Txt(limit.describe(), plain(13.5), Modifier.padding(top = 12.dp), color = WritingColors.Muted)
            if (limit.isOver(text)) Txt("${format(limit.measure(text) - limit.max)}${limit.suffix} 넘쳤어요", plain(14.0), color = Crayon.Over)
        }
    }
}

private val Question.hasSeparatePrompt: Boolean
    get() = title.isNotBlank() && prompt.isNotBlank() && title.trim() != prompt.trim()

/** 지원서명과 문항 번호를 먼저 확보하고, 자판 위에서도 답변을 쓸 자리를 남긴다. */
@Composable
private fun AnswerPane(
    tabs: AnswerTabs, draft: AnswerDraft, p: Project, q: Question, company: String?, side: AnswerSide?,
    modifier: Modifier, headHeight: Dp, typing: Boolean, openList: () -> Unit,
    readQuestion: (Page.Answer) -> Unit, request: (Page.Answer) -> FocusRequester,
) {
    val split = side != null
    val active = draft.tab == tabs.layout.active
    val color = if (split && active) WritingColors.Accent else WritingColors.Ink
    val background = if (!split) Color.Transparent else paneColor(active)
    val focus = LocalFocusManager.current
    val suffix = company?.removePrefix(p.name)?.trim().orEmpty()
    val number = listOf(suffix, "${p.questions.indexOfFirst { it.id == q.id } + 1}번").filter { it.isNotEmpty() }.joinToString(" ")
    val limit = p.limitOf(q)
    val text = draft.field.text.toString()
    val over = limit.isOver(text)
    BoxWithConstraints(modifier.background(background)) {
        val width = maxWidth
        val narrow = width <= 355.dp
        val pad = if (narrow) 13.dp else 17.dp
        val style = plain(if (narrow) 13.0 else 14.0, 1.3, 600)
        val promptStyle = plain(if (narrow) 13.0 else 13.5, 1.45, 500)
        val answerStyle = if (split) plain(16.0, 1.6, 435) else plain(17.0, 1.65, 435)
        val lines = with(LocalDensity.current) {
            val room = maxHeight - headHeight
            val row = promptStyle.lineHeight.toDp() + answerStyle.lineHeight.toDp()
            when {
                room >= row * 2 + 24.dp -> 2
                room >= row + 16.dp -> 1
                else -> 0
            }
        }
        // 글자 수가 한 자리 늘거나 옆 칸으로 옮겨도 질문이 위아래로 뛰지 않게 한다.
        val countWidth = if (limit.min > 0) minOf(198.dp, width * .56f) else minOf(142.dp, width * .42f)
        val measure = rememberTextMeasurer()
        val identity = if (company == null) number else "${p.name} $number"
        val identityWidth = measure.measure(keepWords(identity), style = style, maxLines = 1).size.width
        val titleWidth = with(LocalDensity.current) {
            ((width - pad * 2 - countWidth - 24.dp).roundToPx() - identityWidth).coerceAtLeast(0)
        }
        // 제목만 있는 짧은 문항은 번호 옆에, 긴 질문은 글자 수 아래 종이 너비 전체에 쓴다.
        val separate = q.hasSeparatePrompt
        val question = q.prompt.ifBlank { q.title }
        val preview = lines > 0 && question.isNotBlank() && (separate || titleWidth == 0 ||
            measure.measure(question, style = promptStyle.forProse(Color.Unspecified), maxLines = 1,
                constraints = Constraints(maxWidth = titleWidth)).hasVisualOverflow)
        val title = if (separate) q.title else if (preview) "" else question
        val gap = when {
            lines == 0 -> 0.dp
            !preview -> 6.dp
            lines == 1 -> 8.dp
            else -> 14.dp
        }
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().height(headHeight).drawBehind {
                if (split && active) {
                    val h = 15.dp.toPx()
                    drawRoundRect(color, Offset(0f, center.y - h / 2), Size(3.dp.toPx(), h), CornerRadius(1.dp.toPx()))
                }
            }.padding(horizontal = pad), verticalAlignment = Alignment.CenterVertically) {
                BoxWithConstraints(Modifier.weight(1f)) {
                    val showTitle = title.isNotBlank() && (company == null || (!separate && lines > 0) ||
                        constraints.maxWidth - identityWidth >= with(LocalDensity.current) { 74.dp.roundToPx() })
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val space = if (showTitle) Modifier else Modifier.weight(1f)
                        Row(space.fillMaxHeight().semantics {
                            contentDescription = if (side == null) "문항 선택" else "${side.label} 문항"
                            selected = active
                            heading()
                        }.press(label = "문항 바꾸기") { openList() }, verticalAlignment = Alignment.CenterVertically) {
                            if (company != null) Txt(p.name, style, Modifier.weight(1f, false), color = color, lines = 1)
                            Txt(number, style, Modifier.padding(start = if (company == null) 0.dp else 4.dp), color = color, lines = 1)
                        }
                        if (showTitle) {
                            Txt("·", style, Modifier.padding(horizontal = 6.dp), color = WritingColors.Muted)
                            Box(Modifier.weight(1f).fillMaxHeight().press(label = "질문 펼치기") { readQuestion(draft.tab) },
                                contentAlignment = Alignment.CenterStart) {
                                Prose(title, promptStyle, color = if (company == null) WritingColors.Ink else WritingColors.Muted, lines = 1)
                            }
                        }
                    }
                }
                if (side != null && active && !draft.field.selection.collapsed) {
                    CopySelection(tabs, draft, side.opposite, request)
                } else if (active || over) {
                    val detail = when {
                        over -> "초과 "
                        limit.unit == LimitUnit.CharsNoSpace -> "공백 제외 "
                        else -> ""
                    }
                    val done = if (typing && active) Modifier.press(label = "완료") { focus.clearFocus() } else Modifier
                    Box(Modifier.fillMaxHeight().then(done).padding(start = 6.dp), Alignment.CenterEnd) {
                        FitTxt(detail + limit.progress(text), plain(if (narrow) 12.0 else 12.5, 1.3, 500),
                            Modifier.widthIn(max = countWidth),
                            color = if (over) Crayon.Over else WritingColors.Muted)
                    }
                }
            }
            if (preview) {
                Prose(question, promptStyle, Modifier.fillMaxWidth().press(label = "질문 펼치기") { readQuestion(draft.tab) }
                    .padding(horizontal = pad).padding(bottom = gap), color = WritingColors.Muted, lines = lines)
            }
            CompositionLocalProvider(LocalInk provides WritingColors.Ink) {
                Paper(
                    draft.field, "여기에 써 보세요", answerStyle,
                    Modifier.weight(1f).fillMaxWidth().padding(top = if (preview) 0.dp else gap)
                        .focusRequester(request(draft.tab)).onFocusChanged { f ->
                            draft.focused = f.isFocused
                            if (f.isFocused && draft.tab != tabs.layout.active) tabs.open(draft.tab)
                        },
                    label = if (side == null) "답변" else "${side.label} 답변",
                    padding = PaddingValues(start = pad, end = pad, bottom = 2.dp),
                    scroll = draft.scroll, prose = true,
                )
            }
        }
    }
}

@Composable
private fun paneColor(active: Boolean) = if (active) WritingColors.ActivePane else WritingColors.OtherPane

@Composable
private fun SplitAnswers(
    tabs: AnswerTabs, wide: Boolean, compact: Boolean, shared: Boolean, opened: List<Project>, divider: Place,
    openList: () -> Unit, readQuestion: (Page.Answer) -> Unit, request: (Page.Answer) -> FocusRequester,
) {
    val layout = tabs.layout
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val length = if (wide) constraints.maxWidth else constraints.maxHeight
        val tiny = maxHeight < 270.dp
        val gap = if (wide) 8.dp else if (tiny) 10.dp else 14.dp
        val span = (length - with(LocalDensity.current) { gap.toPx() }).coerceAtLeast(1f)
        val header = when {
            tiny && !wide -> ((maxHeight - gap) / 2 - 30.dp).coerceIn(18.dp, 29.dp)
            tiny -> 29.dp
            compact -> 34.dp
            wide -> 35.dp
            else -> 40.dp
        }
        // 자판이 올라왔을 때도 한 줄을 쓸 수 있도록 화면에 보이는 비율만 조정한다.
        val minimum = with(LocalDensity.current) {
            (if (wide) 218.dp else header + 32.sp.toDp()).toPx() / span
        }.coerceIn(.3f, .5f)
        val share = layout.share.coerceIn(minimum, 1f - minimum)
        val pane: @Composable (Page.Answer, Modifier, AnswerSide) -> Unit = { tab, modifier, side ->
            val p = tabs.desk.project(tab.pid)
            val q = p?.question(tab.qid)
            val draft = tabs.editor(tab)
            if (p != null && q != null && draft != null) {
                AnswerPane(tabs, draft, p, q, if (shared) null else p.nameTag(opened), side,
                    modifier, header, compact, openList, readQuestion, request)
            } else Box(modifier)
        }
        if (wide) Row(Modifier.fillMaxSize()) {
            layout.pair.forEachIndexed { i, tab ->
                if (i == 1) Divider(tabs, true, span, divider, gap, share)
                key(tab) { pane(tab, Modifier.fillMaxHeight().weight(if (i == 0) share else 1f - share), if (i == 0) AnswerSide.Left else AnswerSide.Right) }
            }
        } else Column(Modifier.fillMaxSize()) {
            layout.pair.forEachIndexed { i, tab ->
                if (i == 1) Divider(tabs, false, span, divider, gap, share)
                key(tab) { pane(tab, Modifier.fillMaxWidth().weight(if (i == 0) share else 1f - share), if (i == 0) AnswerSide.Top else AnswerSide.Bottom) }
            }
        }
    }
}

/** 한 번 누르면 두 칸을 맞바꾸고 끌면 첫 칸의 너비나 높이가 달라진다. */
@Composable
private fun Divider(tabs: AnswerTabs, wide: Boolean, span: Float, divider: Place, gap: Dp, share: Float) {
    val focus = LocalFocusManager.current
    val firstActive = tabs.layout.active == tabs.layout.pair.first()
    val firstColor = paneColor(firstActive)
    val secondColor = paneColor(!firstActive)
    val line = WritingColors.Line
    val paper = WritingColors.Paper
    val grip = WritingColors.Muted
    val orientation = if (wide) Orientation.Horizontal else Orientation.Vertical
    val drag = rememberDraggableState { delta -> tabs.resize(tabs.layout.share + delta / span) }
    val first = if (wide) "왼쪽" else "윗칸"
    fun swap() { focus.clearFocus(); tabs.swap() }
    fun resize(value: Float) { tabs.resize(value); tabs.save() }
    Box((if (wide) Modifier.width(gap).fillMaxHeight() else Modifier.fillMaxWidth().height(gap))
        .zIndex(1f).place(divider)
        .draggable(drag, orientation, onDragStopped = { tabs.save() })
        .pointerInput(tabs) { detectTapGestures { swap() } }
        .drawBehind {
            val half = if (wide) Size(center.x, size.height) else Size(size.width, center.y)
            drawRect(firstColor, size = half)
            drawRect(secondColor, if (wide) Offset(center.x, 0f) else Offset(0f, center.y), half)
            val edge = if (wide) Offset(0f, center.y) else Offset(center.x, 0f)
            drawLine(line, center - edge, center + edge, 1.dp.toPx())
            val handle = if (wide) Offset(0f, 14.dp.toPx()) else Offset(14.dp.toPx(), 0f)
            drawLine(paper, center - handle, center + handle, 11.dp.toPx(), StrokeCap.Round)
            drawLine(grip, center - handle, center + handle, 3.dp.toPx(), StrokeCap.Round)
        }, contentAlignment = Alignment.Center) {
        // 선은 가늘게 두고 손잡이 부분만 양옆으로 더 넓게 누를 수 있게 한다.
        val target = if (wide) Modifier.requiredSize(44.dp, 62.dp) else Modifier.requiredSize(62.dp, 44.dp)
        Box(target.semantics {
            contentDescription = "두 문항 자리 바꾸기"
            stateDescription = "$first ${(share * 100).roundToInt()}%"
            customActions = listOf(
                CustomAccessibilityAction("$first 넓히기") { resize(share + .05f); true },
                CustomAccessibilityAction("$first 좁히기") { resize(share - .05f); true },
                CustomAccessibilityAction("같은 크기로") { resize(.5f); true },
            )
        }.press { swap() })
    }
}

/** 클립보드에 자소서를 남기지 않고, 고른 범위만 다른 칸의 커서 뒤에 넣는다. */
@Composable
private fun CopySelection(tabs: AnswerTabs, draft: AnswerDraft, destination: AnswerSide, request: (Page.Answer) -> FocusRequester) {
    val other = tabs.layout.pair.firstOrNull { it != draft.tab } ?: return
    val focus = LocalFocusManager.current
    val range = draft.field.selection
    val text = draft.field.text
    val label = "${destination.label}에 복사"
    fun copy() {
        val target = tabs.editor(other) ?: return
        if (range.collapsed || draft.field.text != text) return
        val words = text.subSequence(range.min, range.max).toString()
        focus.clearFocus()
        target.insertCopy(words)
        tabs.open(other)
        request(other).requestFocus()
    }
    Box(Modifier.fillMaxHeight().press { copy() }.padding(start = 6.dp), Alignment.Center) {
        Txt(label, plain(13.0, 1.2, 600), color = WritingColors.Accent, lines = 1)
    }
}
