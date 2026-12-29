package io.github.baggychani.jasoseorab.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.baggychani.jasoseorab.Desk
import io.github.baggychani.jasoseorab.PcLink
import io.github.baggychani.jasoseorab.R
import io.github.baggychani.jasoseorab.Toast
import io.github.baggychani.jasoseorab.core.Project
import java.text.Normalizer
import java.time.Instant
import java.time.ZoneId

/** 지원서 종이 오른쪽의 점 세 개. 이름과 본문을 누르면 여전히 바로 열린다. */
@Composable
fun AppMenuButton(p: Project, enabled: Boolean, modifier: Modifier = Modifier) {
    val pages = LocalPages.current
    val ink = LocalInk.current
    Box(modifier.size(70.dp, 44.dp).semantics { contentDescription = "${p.name} 지원서 메뉴" }
        .press(enabled) { pages.open(Page.AppMenu(p.id), it) }.drawBehind {
            for (i in -1..1) drawCircle(ink, 2.5.dp.toPx(), center + Offset(i * 9.dp.toPx(), 0f))
        })
}

/** 메뉴를 연 사이에 PC에서 들어온 다른 칸의 값은 그대로 둔다. */
internal fun moveProject(desk: Desk, link: PcLink, shown: Project) {
    val now = desk.project(shown.id) ?: return
    if (desk.receiving || now.archivedAt != shown.archivedAt) return
    desk.put(now.archive(if (now.isArchived) null else System.currentTimeMillis()))
    desk.toast = Toast(if (now.isArchived) "지원서 서랍에 다시 넣었어요" else "보관함에 넣었어요")
    link.nudge()
}

internal fun pinProject(desk: Desk, link: PcLink, shown: Project) {
    val now = desk.project(shown.id) ?: return
    if (desk.receiving || now.isArchived || now.pinned != shown.pinned) return
    desk.put(now.pin(!now.pinned))
    desk.toast = Toast(if (now.pinned) "고정을 풀었어요" else "서랍 맨 위에 고정했어요")
    link.nudge()
}

@Composable
fun ColumnScope.AppMenuPage(desk: Desk, link: PcLink, id: String) {
    val pages = LocalPages.current
    val sheet = LocalSheet.current
    val p = desk.project(id) ?: return Gone()
    Grab {
        Txt(p.name, hand(25.0), Modifier.semantics { heading() }, lines = 2)
        val state = when { p.isArchived -> "보관 중"; p.pinned -> "맨 위에 고정됨"; else -> "" }
        Txt(listOf(state, p.role, p.status.label).filter(String::isNotBlank).joinToString(" · "), plain(14.5), color = Crayon.Soft, lines = 2)
    }
    val ready = !desk.receiving && !sheet.leaving
    Body(Modifier.verticalScroll(rememberScrollState())) {
        Link("정보 고치기", Modifier.fillMaxWidth().dashedLine(), enabled = ready) {
            if (!pages.locked()) { pages.close(sheet); pages.open(Page.EditApp(id)) }
        }
        if (!p.isArchived) {
            Link(if (p.pinned) "고정 풀기" else "맨 위에 고정", Modifier.fillMaxWidth().dashedLine(), enabled = ready) {
                pinProject(desk, link, p)
                pages.close(sheet)
            }
        }
        Link(if (p.isArchived) "보관 해제" else "보관하기", Modifier.fillMaxWidth(), enabled = ready) {
            moveProject(desk, link, p)
            pages.close(sheet)
        }
        Txt(if (p.isArchived) "보관을 해제하면 지원서 서랍에 다시 나타나요." else "보관한 지원서는 보관함에서 열고 고칠 수 있어요. 마감 알림은 오지 않아요.",
            plain(14.0), Modifier.fillMaxWidth().padding(top = 6.dp), color = Crayon.Soft, align = TextAlign.Center)
    }
    Acts { Btn("닫기", R.drawable.btn_blue) { pages.close(sheet) } }
}

private fun String.normalized() = Normalizer.normalize(this, Normalizer.Form.NFC).lowercase()

/** 한 지원서 안에서 이름, 지원 연도, 직무, 서로 다른 문항의 글까지 함께 찾는다. */
internal fun List<Project>.inArchive(query: String): List<Project> {
    val words = query.normalized().split(Regex("\\s+")).filter(String::isNotEmpty)
    return filter { p ->
        if (!p.isArchived) return@filter false
        if (words.isEmpty()) return@filter true
        val text = buildString {
            appendLine(p.name)
            appendLine(p.role)
            p.year?.let { appendLine(it) }
            for (q in p.questions) { appendLine(q.title); appendLine(q.prompt); appendLine(q.content) }
        }.normalized()
        words.all { it in text }
    }.sortedByDescending { it.archivedAt }
}

@Composable
fun ColumnScope.ArchivePage(desk: Desk, link: PcLink) {
    val pages = LocalPages.current
    val word = rememberTextFieldState()
    val query = word.text.toString()
    val all = desk.shelf.projects
    val count = all.count { it.isArchived }
    val list = remember(all, query) { all.inArchive(query) }
    val state = rememberLazyListState()
    LaunchedEffect(query) { state.scrollToItem(0) }
    Grab {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Txt("보관함", hand(29.0), Modifier.semantics { heading() })
            if (count > 0) Txt(if (query.isBlank()) "${count}곳 · 최근 보관순" else "${list.size}곳 / ${count}곳", plain(14.0), color = Crayon.Soft)
        }
    }
    if (count == 0) {
        Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 26.dp), Arrangement.Center, Alignment.CenterHorizontally) {
            Txt("보관한 지원서가 없어요.", hand(22.0))
            Txt("지원서의 점 세 개를 누르고 ‘보관하기’를 고르면 여기에 모아 둘 수 있어요.", plain(15.0),
                Modifier.padding(top = 10.dp), color = Crayon.Soft, align = TextAlign.Center)
        }
    } else {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(54.dp).art(R.drawable.strip).padding(horizontal = 18.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Pic(R.drawable.search, Modifier.size(28.dp))
            Paper(word, "이름, 연도, 직무, 문항, 답변", plain(16.0, 1.4), Modifier.weight(1f), label = "보관한 지원서 찾기", single = true)
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state, contentPadding = PaddingValues(horizontal = 26.dp)) {
            if (list.isEmpty()) item { Txt("찾는 말이 든 지원서가 없어요.", plain(15.0), Modifier.padding(top = 20.dp)) }
            items(list, key = { it.id }) { p ->
                val date = Instant.ofEpochMilli(requireNotNull(p.archivedAt)).atZone(ZoneId.systemDefault()).toLocalDate()
                val info = listOfNotNull(p.year?.let { "${it}년" }, p.role.takeIf(String::isNotBlank), p.status.label).joinToString(" · ")
                Row(Modifier.fillMaxWidth().dashedLine().padding(vertical = 12.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).press { pages.open(Page.App(p.id), it) }) {
                        Txt(marked(p.name, query), hand(21.0), lines = 2)
                        Txt(marked(info, query), plain(14.0), lines = 2)
                        Txt("${date.year}. ${date.monthValue}. ${date.dayOfMonth}. 보관", plain(13.0), color = Crayon.Soft)
                    }
                    Link("보관 해제", Modifier.semantics { contentDescription = "${p.name} 보관 해제" }, enabled = !desk.receiving) { moveProject(desk, link, p) }
                }
            }
        }
    }
    Acts { Btn("닫기", R.drawable.btn_blue) { pages.close() } }
}
