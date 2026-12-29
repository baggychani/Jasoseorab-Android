package io.github.baggychani.jasoseorab.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.baggychani.jasoseorab.R
import io.github.baggychani.jasoseorab.core.Project

internal enum class PickAnswer { New, Beside, Select }

/** 탭을 오래 눌러 답변 쪽으로 옮긴다. 문자열을 끌어 옮기거나 지우지 않는다. */
internal class TabDrag {
    val body = Place()
    val divider = Place()
    var point by mutableStateOf(Offset.Unspecified)

    fun ratio(wide: Boolean): Float {
        val rect = body.rect
        val grip = divider.rect
        if (rect.isEmpty || grip.isEmpty) return .5f
        return if (wide) (grip.center.x - rect.left) / rect.width else (grip.center.y - rect.top) / rect.height
    }

    fun side(wide: Boolean): Int? {
        if (point == Offset.Unspecified) return null
        val rect = body.rect
        if (!rect.contains(point)) return null
        val first = if (wide) point.x < rect.left + rect.width * ratio(wide)
            else point.y < rect.top + rect.height * ratio(wide)
        return if (first) 0 else 1
    }
}

@Composable
internal fun BoxScope.DropHint(drag: TabDrag, wide: Boolean) {
    val side = drag.side(wide) ?: return
    val ratio = drag.ratio(wide).coerceIn(0f, 1f)
    val part = if (side == 0) ratio else 1f - ratio
    val area = if (wide) Modifier.fillMaxHeight().fillMaxWidth(part) else Modifier.fillMaxHeight(part).fillMaxWidth()
    val where = if (wide) { if (side == 0) "왼쪽" else "오른쪽" } else if (side == 0) "윗칸" else "아랫칸"
    Box(area.align(if (side == 0) Alignment.TopStart else Alignment.BottomEnd)
        .background(Crayon.Yellow.copy(alpha = .28f)).border(2.dp, Crayon.Blue), Alignment.Center) {
        Tag("${where}에 열기", art = R.drawable.tag_blue, width = 116.dp)
    }
}

/** 같은 이름의 지원서는 연도로, 연도까지 같으면 번호로 구분한다. */
internal fun Project.nameTag(projects: List<Project>): String {
    val same = projects.filter { it.name == name }
    if (same.size < 2) return name
    val year = year
    val hint = if (year != null && same.count { it.year == year } == 1) "’${year.toString().takeLast(2)}"
        else "(${same.sortedBy { it.id }.indexOfFirst { it.id == id } + 1})"
    return "$name $hint"
}

@Composable
internal fun BoxScope.AnswerSheet(
    title: String, closeLabel: String, dismiss: () -> Unit, modifier: Modifier = Modifier,
    back: () -> Unit = dismiss, tools: @Composable () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    BackHandler(onBack = back)
    Box(Modifier.matchParentSize().then(modifier)) {
        Box(Modifier.matchParentSize().background(WritingColors.Ink.copy(alpha = .22f))
            .pointerInput(dismiss) { detectTapGestures { dismiss() } })
        Column(Modifier.align(Alignment.BottomCenter).padding(top = 12.dp)
            .widthIn(max = 480.dp).fillMaxWidth()
            .shadow(16.dp, RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
            .background(WritingColors.Paper).pointerInput(Unit) { }
            .semantics { paneTitle = title }) {
            Row(Modifier.fillMaxWidth().padding(start = 17.dp, end = 5.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Txt(title, plain(16.0, 1.4, 600), Modifier.weight(1f).semantics { heading() }, color = WritingColors.Ink, lines = 1)
                tools()
                CloseButton(closeLabel, dismiss)
            }
            content()
        }
    }
}

@Composable
internal fun BoxScope.AnswerMenu(hide: () -> Unit, items: List<Pair<String, () -> Unit>>) {
    AnswerSheet("문항 메뉴", "문항 메뉴 닫기", hide) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 14.dp)) {
            items.forEach { (name, run) ->
                ListAction(name, Modifier.fillMaxWidth().listLine()) { hide(); run() }
            }
        }
    }
}

@Composable
internal fun BoxScope.OpenAnswerList(
    tabs: AnswerTabs, drag: TabDrag, wide: Boolean, tools: AnswerDraft?, dismiss: () -> Unit,
    add: () -> Unit, toggleSplit: () -> Unit, menu: () -> Unit,
) {
    val layout = tabs.layout
    val current = layout.active ?: return
    val project = tabs.desk.project(current.pid) ?: return
    var inProject by rememberSaveable { mutableStateOf(false) }
    val opened = layout.items.mapNotNull { tabs.desk.project(it.pid) }.distinctBy { it.id }
    val choices = if (inProject) project.questions.map { Page.Answer(project.id, it.id) } else layout.items
    val title = if (inProject) project.nameTag(opened) else "열린 문항 ${layout.items.size}"
    // 길게 누르고 끌 때는 목록만 투명하게 한다. 놓을 때까지 같은 행이 터치를 받아야 한다.
    AnswerSheet(
        title, "문항 목록 닫기", dismiss,
        modifier = Modifier.graphicsLayer { alpha = if (drag.point == Offset.Unspecified) 1f else 0f },
        back = { if (inProject) inProject = false else dismiss() },
        tools = {
            if (tools != null) {
                Glyph(R.drawable.ic_undo, "되돌리기", enabled = tools.canUndo) { tools.undo(tabs.desk); dismiss() }
                Glyph(R.drawable.ic_redo, "다시", enabled = tools.canRedo) { tools.redo(tabs.desk); dismiss() }
            }
            Glyph(R.drawable.ic_more, "답변 메뉴") { dismiss(); menu() }
        },
    ) {
        key(inProject) {
            val list = rememberLazyListState()
            LaunchedEffect(current) {
                val index = choices.indexOf(current)
                if (index >= 0 && list.layoutInfo.visibleItemsInfo.none {
                        it.index == index && it.offset + it.size <= list.layoutInfo.viewportEndOffset
                    }) list.scrollToItem(index)
            }
            LazyColumn(Modifier.weight(1f, fill = false).fillMaxWidth(), list, contentPadding = PaddingValues(bottom = 14.dp)) {
                items(choices, key = { it.note()!! }) { tab ->
                    OpenAnswerRow(tabs, tab, opened, inProject, drag, wide, dismiss)
                }
                item {
                    Row(Modifier.fillMaxWidth().listLine()) {
                        ListAction("모든 문항 보기", Modifier.weight(1f)) { dismiss(); add() }
                        if (project.questions.size > 1) {
                            ListAction(if (inProject) "열린 문항으로 돌아가기" else "이 지원서의 문항",
                                Modifier.weight(1f), align = Alignment.CenterEnd) { inProject = !inProject }
                        }
                    }
                    ListAction(if (layout.split) "한 칸으로 쓰기" else "나란히 쓰기",
                        Modifier.fillMaxWidth().listLine()) { dismiss(); toggleSplit() }
                }
            }
        }
    }
}

@Composable
private fun OpenAnswerRow(
    tabs: AnswerTabs, tab: Page.Answer, opened: List<Project>, inProject: Boolean,
    drag: TabDrag, wide: Boolean, dismiss: () -> Unit,
) {
    val layout = tabs.layout
    val focus = LocalFocusManager.current
    val p = tabs.desk.project(tab.pid) ?: return
    val i = p.questions.indexOfFirst { it.id == tab.qid }
    val q = p.questions.getOrNull(i) ?: return
    val name = "${p.nameTag(opened)} ${i + 1}번"
    val number = name.removePrefix(p.name).trimStart()
    val active = tab == layout.active
    val side = if (!layout.split) null else when (layout.pair.indexOf(tab)) {
        0 -> if (wide) "왼쪽" else "윗칸"
        1 -> if (wide) "오른쪽" else "아랫칸"
        else -> null
    }
    val state = listOfNotNull(side, "쓰는 중".takeIf { active }).joinToString(" · ")
    val style = plain(12.0, 1.4, 500)
    val label = if (inProject) "${i + 1}번 문항으로" else "$name 탭"
    val draggable = if (inProject || layout.items.size < 2) Modifier else Modifier.dragTab(tab, drag, wide) {
        focus.clearFocus()
        tabs.drop(tab, it)
        dismiss()
    }
    Row(Modifier.fillMaxWidth().background(if (active) WritingColors.Selected else Color.Transparent)
        .listLine().padding(end = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).semantics { contentDescription = label; selected = active }
            .then(draggable).press { focus.clearFocus(); tabs.select(tab); dismiss() }
            .padding(start = 17.dp, top = 10.dp, bottom = 10.dp, end = 12.dp),
            Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            val soft = if (active) WritingColors.Accent else WritingColors.Muted
            Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Txt(p.name, style, Modifier.weight(1f, false), color = soft, lines = 1)
                    Txt(number, style, color = soft, lines = 1)
                }
                Txt(titleOf(q, i), plain(14.0, 1.45, 600), color = if (active) soft else WritingColors.Ink, lines = 2)
            }
            if (state.isNotEmpty()) Txt(state, style, color = soft, lines = 1)
        }
        if (!inProject && active && layout.items.size > 1) CloseButton("$name 탭 닫기") {
            focus.clearFocus()
            tabs.close(tab)
            dismiss()
        }
    }
}

private fun Modifier.listLine() = drawBehind {
    val margin = 17.dp.toPx()
    drawLine(WritingColors.Line.copy(alpha = .52f), Offset(margin, 0f), Offset(size.width - margin, 0f), 1.dp.toPx())
}

@Composable
private fun ListAction(text: String, modifier: Modifier, align: Alignment = Alignment.CenterStart, click: () -> Unit) {
    Box(modifier.heightIn(min = 46.dp).semantics { contentDescription = text }
        .press { click() }.padding(horizontal = 17.dp, vertical = 8.dp), align) {
        Txt(text, plain(14.0, 1.4, 600), color = WritingColors.Ink)
    }
}

@Composable
private fun CloseButton(label: String, click: () -> Unit) {
    Box(Modifier.size(44.dp).semantics { contentDescription = label }.press { click() }, Alignment.Center) {
        Txt("×", plain(21.0, 1.0, 500), color = WritingColors.Muted)
    }
}

@Composable
private fun Modifier.dragTab(tab: Page.Answer, drag: TabDrag, wide: Boolean, drop: (Int) -> Unit): Modifier {
    val handle = remember { Place() }
    return place(handle).pointerInput(tab, wide) {
        // 목록이 본문 위에 있으므로 길게 누르기만 한 탭을 그 아래 칸으로 옮기지 않는다.
        var start = Offset.Zero
        try {
            detectDragGesturesAfterLongPress(
                onDragStart = { start = it },
                onDragEnd = {
                    drag.side(wide)?.let(drop)
                    drag.point = Offset.Unspecified
                },
                onDragCancel = { drag.point = Offset.Unspecified },
            ) { change, _ ->
                change.consume()
                if (drag.point != Offset.Unspecified || (change.position - start).getDistance() > viewConfiguration.touchSlop) {
                    drag.point = handle.at?.takeIf { it.isAttached }?.localToRoot(change.position) ?: Offset.Unspecified
                }
            }
        } finally { drag.point = Offset.Unspecified }
    }
}

@Composable
internal fun BoxScope.AnswerPicker(tabs: AnswerTabs, mode: PickAnswer, dismiss: () -> Unit) {
    val focus = LocalFocusManager.current
    val word = rememberTextFieldState()
    val beside = mode == PickAnswer.Beside
    val layout = tabs.layout
    val all = tabs.desk.shelf.projects
    val projects = remember(all, layout.active?.pid) { all.sortedBy { it.id != layout.active?.pid } }
    var openedOnly by rememberSaveable { mutableStateOf(false) }
    val query = word.text.toString()
    val choices = remember(projects, layout, openedOnly, query) {
        val found = projects.matchingAnswers(query)
        if (openedOnly) layout.items.filter { it in found } else found
    }
    val list = rememberLazyListState()
    LaunchedEffect(query, openedOnly) { list.scrollToItem(0) }

    val title = when (mode) {
        PickAnswer.New -> "새 탭으로 열기"
        PickAnswer.Beside -> "나란히 쓸 문항"
        PickAnswer.Select -> "모든 문항"
    }
    AnswerSheet(title, "닫기", { focus.clearFocus(); dismiss() }) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 17.dp).height(44.dp)
            .border(1.dp, WritingColors.Line, RoundedCornerShape(8.dp)).padding(horizontal = 12.dp),
            Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Pic(R.drawable.search, Modifier.size(20.dp))
            Paper(word, "지원서, 연도, 문항 번호 또는 본문", plain(14.0, 1.3, 500),
                Modifier.weight(1f), label = "지원서 또는 문항 찾기", single = true)
        }
        LazyColumn(Modifier.weight(1f, fill = false).fillMaxWidth(), list, contentPadding = PaddingValues(bottom = 14.dp)) {
            item {
                Row(Modifier.fillMaxWidth().padding(horizontal = 17.dp), verticalAlignment = Alignment.CenterVertically) {
                    Txt("문항 ${choices.size}개", plain(13.0), Modifier.weight(1f), color = WritingColors.Muted)
                    Link(if (openedOnly) "모든 문항 보기" else "열린 탭만 보기") { openedOnly = !openedOnly }
                }
            }
            if (choices.isEmpty()) item { Txt("찾는 문항이 없어요.", plain(14.0), Modifier.padding(17.dp), color = WritingColors.Muted) }
            items(choices, key = { it.note()!! }) { tab ->
                val p = tabs.desk.project(tab.pid) ?: return@items
                val i = p.questions.indexOfFirst { it.id == tab.qid }
                val q = p.questions.getOrNull(i) ?: return@items
                val active = tab == layout.active
                val name = p.nameTag(all)
                val info = listOfNotNull("$name ${i + 1}번", p.year?.let { "${it}년" },
                    p.role.takeIf { it.isNotBlank() }, "보관 중".takeIf { p.isArchived }).joinToString(" · ")
                val soft = if (active) WritingColors.Accent else WritingColors.Muted
                Row(Modifier.fillMaxWidth().background(if (active) WritingColors.Selected else Color.Transparent).listLine()
                    .semantics { contentDescription = "$name ${i + 1}번 열기"; selected = active }
                    .press(enabled = !active || !beside) {
                        focus.clearFocus()
                        if (mode == PickAnswer.Select) tabs.select(tab) else tabs.open(tab, beside)
                        dismiss()
                    }.padding(horizontal = 17.dp, vertical = 10.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
                        Txt(info, plain(12.0, 1.4, 500), color = soft, lines = 2)
                        Txt(titleOf(q, i), plain(14.0, 1.45, 600), color = if (active) soft else WritingColors.Ink, lines = 2)
                        if (query.isNotBlank() && q.content.isNotBlank()) Txt(marked(q.content.take(160), query), plain(13.5, 1.45, 500), lines = 2)
                    }
                    if (tab in layout.items) Txt(if (active) "쓰는 중" else "열림", plain(12.0, 1.4, 500), color = soft)
                    else Image(painterResource(R.drawable.ic_add), null, Modifier.size(16.dp), colorFilter = ColorFilter.tint(soft))
                }
            }
        }
    }
}
