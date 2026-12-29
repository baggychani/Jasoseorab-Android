package io.github.baggychani.jasoseorab.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.baggychani.jasoseorab.R
import io.github.baggychani.jasoseorab.core.Project

internal enum class PickAnswer { New, Beside }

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
internal fun TabStrip(tabs: AnswerTabs, drag: TabDrag, wide: Boolean, add: () -> Unit, menu: () -> Unit) {
    val layout = tabs.layout
    val focus = LocalFocusManager.current
    val strip = rememberLazyListState()
    val opened = layout.items.mapNotNull { tabs.desk.project(it.pid) }.distinctBy { it.id }
    LaunchedEffect(layout.active, layout.items) {
        val index = layout.items.indexOf(layout.active)
        if (index >= 0) {
            val info = strip.layoutInfo
            if (info.visibleItemsInfo.none { it.index == index && it.offset >= 0 && it.offset + it.size <= info.viewportEndOffset }) {
                strip.scrollToItem(index)
            }
        }
    }
    Row(Modifier.fillMaxWidth().height(46.dp), verticalAlignment = Alignment.CenterVertically) {
        Back()
        LazyRow(Modifier.weight(1f), state = strip, horizontalArrangement = Arrangement.spacedBy(if (layout.items.size > 1) 6.dp else 0.dp)) {
            items(layout.items, key = { it.note()!! }) { tab ->
                val p = tabs.desk.project(tab.pid) ?: return@items
                val n = p.questions.indexOfFirst { it.id == tab.qid } + 1
                val active = tab == layout.active
                val name = p.nameTag(opened)
                val title = "$name ${n}번"
                val alone = layout.items.size == 1
                val color = if (active) Crayon.Ink else Crayon.Soft.copy(alpha = .62f)
                val handle = remember { Place() }
                // 하나뿐이면 제목처럼 글씨만 두고, 여럿이면 지금 쓰는 것에만 진한 글씨와 밑줄, 닫기를 둔다.
                val close = !alone && active
                val width = when {
                    alone -> Modifier.fillParentMaxWidth()
                    wide -> Modifier.width(158.dp)
                    else -> Modifier.fillParentMaxWidth(if (active) .55f else .425f)
                }
                Row(width.height(40.dp).drawBehind {
                    if (!alone) drawLine(if (active) Crayon.Ink else Crayon.Line, Offset(0f, size.height), Offset(size.width, size.height), (if (active) 2.dp else 1.dp).toPx())
                }, verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f).fillMaxHeight().place(handle)
                        .semantics { contentDescription = "$title 탭"; selected = active }
                        .pointerInput(tab, wide) {
                            try {
                                detectDragGesturesAfterLongPress(
                                    onDragStart = { drag.point = handle.rect.topLeft + it },
                                    onDragEnd = {
                                        drag.side(wide)?.let { side ->
                                            focus.clearFocus()
                                            tabs.drop(tab, side)
                                        }
                                        drag.point = Offset.Unspecified
                                    },
                                    onDragCancel = { drag.point = Offset.Unspecified },
                                ) { change, _ -> change.consume(); drag.point = handle.rect.topLeft + change.position }
                            } finally { drag.point = Offset.Unspecified }
                        }
                        .press { if (!active) { focus.clearFocus(); tabs.open(tab) } }
                        .padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        val style = plain(if (alone) 17.0 else 15.0, 1.3, if (active) 700 else 500)
                        FitTxt(name, style, Modifier.weight(1f, false), color = color)
                        Txt("${n}번", style, Modifier.padding(start = 4.dp), color = color, lines = 1)
                    }
                    if (close) Box(Modifier.width(30.dp).fillMaxHeight().semantics { contentDescription = "$title 탭 닫기" }
                        .press { if (active) focus.clearFocus(); tabs.close(tab) }, Alignment.Center) {
                        Txt("×", plain(18.0, 1.0), color = Crayon.Soft)
                    }
                }
            }
        }
        Glyph(R.drawable.ic_add, "새 탭", onClick = add)
        Glyph(R.drawable.ic_more, "답변 메뉴", onClick = menu)
    }
}

@Composable
internal fun ColumnScope.AnswerPicker(tabs: AnswerTabs, mode: PickAnswer, dismiss: () -> Unit) {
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

    Column(Modifier.fillMaxWidth().padding(start = 22.dp, end = 22.dp, top = 12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Txt(if (beside) "나란히 쓸 문항" else "새 탭으로 열기", hand(25.0), Modifier.weight(1f).semantics { heading() }, lines = 1)
            Link("닫기") { focus.clearFocus(); dismiss() }
        }
        Row(Modifier.fillMaxWidth().height(52.dp).art(R.drawable.strip).padding(horizontal = 14.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Pic(R.drawable.search, Modifier.size(24.dp))
            Paper(word, "지원서, 연도, 문항 번호 또는 본문", plain(15.0, 1.3), Modifier.weight(1f), label = "지원서 또는 문항 찾기", single = true)
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Txt("문항 ${choices.size}개", plain(14.0), Modifier.weight(1f), color = Crayon.Soft)
            Link(if (openedOnly) "모든 문항 보기" else "열린 탭만 보기") { openedOnly = !openedOnly }
        }
    }
    LazyColumn(Modifier.weight(1f).fillMaxWidth(), list, contentPadding = PaddingValues(start = 26.dp, end = 26.dp, bottom = 20.dp)) {
        if (choices.isEmpty()) item { Txt("찾는 문항이 없어요.", plain(16.0), color = Crayon.Soft) }
        items(choices, key = { it.note()!! }) { tab ->
            val p = tabs.desk.project(tab.pid) ?: return@items
            val i = p.questions.indexOfFirst { it.id == tab.qid }
            val q = p.questions.getOrNull(i) ?: return@items
            val active = tab == layout.active
            val name = p.nameTag(all)
            val info = listOfNotNull("보관 중".takeIf { p.isArchived }, name, p.year?.let { "${it}년" }, p.role.takeIf { it.isNotBlank() }).joinToString(" · ")
            val mark = when {
                active -> "쓰는 중"
                tab in layout.items -> "열림"
                else -> "+"
            }
            Row(Modifier.fillMaxWidth().dashedLine()
                .semantics { contentDescription = "$name ${i + 1}번 열기"; selected = active }
                .press(enabled = !active || !beside) {
                    focus.clearFocus()
                    tabs.open(tab, beside)
                    dismiss()
                }.padding(vertical = 12.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                Number(i + 1, art = if (active) Crayon.Blue else if (q.isEmpty) Crayon.Cream else Crayon.Yellow, size = 30.dp)
                Column(Modifier.weight(1f)) {
                    Txt(info, plain(13.5, 1.35), color = Crayon.Soft, lines = 2)
                    Txt(titleOf(q, i), hand(19.0), Modifier.padding(top = 2.dp), lines = 2)
                    if (query.isNotBlank() && q.content.isNotBlank()) Txt(marked(q.content.take(160), query), plain(14.0, 1.45), lines = 2)
                }
                Txt(mark, hand(16.0), color = Crayon.Blue)
            }
        }
    }
}
