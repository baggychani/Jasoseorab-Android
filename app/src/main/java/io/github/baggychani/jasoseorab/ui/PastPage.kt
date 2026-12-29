package io.github.baggychani.jasoseorab.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.maxLengthReject
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.baggychani.jasoseorab.Desk
import io.github.baggychani.jasoseorab.R
import io.github.baggychani.jasoseorab.Toast
import io.github.baggychani.jasoseorab.core.Snapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId

@Composable
fun ColumnScope.PastPage(desk: Desk, pid: String, qid: String) {
    val pages = LocalPages.current
    val project = desk.project(pid) ?: return Gone()
    val q = project.question(qid) ?: return Gone()
    val limit = project.limitOf(q)
    val scope = rememberCoroutineScope()
    val state = rememberLazyListState()
    var list by remember { mutableStateOf<List<Snapshot>?>(null) }
    var opened by rememberSaveable { mutableStateOf<String?>(null) }
    var naming by rememberSaveable { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf(false) }
    fun refresh() = scope.launch {
        problem = false
        try { list = desk.history(pid, qid) }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { problem = true }
    }
    LaunchedEffect(pid, qid) { refresh() }

    fun save(row: Snapshot?, name: String, starred: Boolean) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                val saved = desk.markHistory(pid, qid, row, name, starred)
                val updated = desk.history(pid, qid)
                list = updated
                if (naming != null) {
                    naming = null
                    opened = saved.id
                    desk.toast = Toast(if (saved.name.isEmpty()) "이름을 지웠어요" else "지난 글에 이름을 붙였어요")
                }
                val at = updated.indexOfFirst { it.id == saved.id }
                if (at >= 0 && (starred || opened == saved.id)) state.requestScrollToItem(at)
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { desk.toast = Toast("저장하지 못했어요. 다시 시도해 주세요") }
            finally { busy = false }
        }
    }

    val target = naming
    if (target != null && list != null) {
        val row = list?.find { it.id == target }
        val input = rememberTextFieldState(row?.name.orEmpty())
        val focus = remember { FocusRequester() }
        BackHandler { if (!busy) naming = null }
        Grab { Txt(if (row == null) "지금 글 남기기" else "지난 글 이름", hand(25.0), Modifier.semantics { heading() }) }
        Body(Modifier.verticalScroll(rememberScrollState())) {
            Paper(input, "예) 면접 전에 읽을 글", plain(18.0), Modifier.fillMaxWidth().heightIn(min = 52.dp).dashedLine().focusRequester(focus),
                label = "기록 이름", single = true, input = InputTransformation.maxLengthReject(100), padding = PaddingValues(vertical = 10.dp))
            Txt("${input.text.length} / 100자", plain(13.0), Modifier.padding(vertical = 8.dp), color = Crayon.Soft)
            Prose(row?.content ?: q.content, plain(15.0, 1.7), Modifier.padding(top = 8.dp), lines = 6)
        }
        Acts {
            Btn("취소", enabled = !busy) { naming = null }
            Btn("저장", R.drawable.btn_yellow, enabled = !busy && (row != null || input.text.isNotBlank())) {
                save(row, input.text.toString(), row?.starred == true)
            }
        }
        LaunchedEffect(target) { focus.requestFocus() }
        return
    }
    Top("지난 글")
    Txt("별표를 누르면 맨 위에 고정돼요.", plain(14.5), Modifier.padding(start = 26.dp, end = 26.dp, bottom = 6.dp), color = Crayon.Soft)
    LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = state, contentPadding = PaddingValues(horizontal = 26.dp)) {
        if (problem) item { Link("지난 글 다시 불러오기") { refresh() } }
        val shown = list ?: return@LazyColumn
        if (shown.isEmpty()) item { Txt("쓰는 동안 지난 글을 저절로 남겨 둘게요.", plain(15.0), Modifier.padding(top = 20.dp), color = Crayon.Soft) }
        items(shown, key = { it.id }) { s ->
            val open = opened == s.id
            val current = s.content == q.content
            val title = s.name.ifBlank { whenWritten(s.at) }
            Column(Modifier.fillMaxWidth().dashedLine().padding(bottom = 12.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).press(label = if (open) "접기" else "펼치기") { opened = if (open) null else s.id }.padding(vertical = 8.dp)) {
                        Txt(title, hand(20.0), lines = if (open) Int.MAX_VALUE else 2)
                        val info = listOfNotNull(
                            "지금 글".takeIf { current },
                            whenWritten(s.at).takeIf { s.name.isNotBlank() },
                            limit.measuredText(s.content),
                        )
                        Txt(info.joinToString(" · "), plain(13.5, 1.35), Modifier.padding(top = TitleInfoGap),
                            color = if (current) Crayon.Blue else Crayon.Soft)
                    }
                    Box(Modifier.size(48.dp).semantics { contentDescription = title + if (s.starred) " 별표 해제" else " 별표 고정" }
                        .press(!busy) { save(s, s.name, !s.starred) }, Alignment.Center) {
                        Txt(if (s.starred) "★" else "☆", plain(25.0, 1.0), color = Crayon.Blue)
                    }
                }
                if (s.type != "manual" && s.label.isNotBlank()) Txt(s.label.substringBefore(':'), plain(13.5, 1.4), color = Crayon.Blue, lines = 1)
                Prose(s.content.ifEmpty { "빈 답변" }, plain(15.0, 1.7), Modifier.fillMaxWidth().press(label = if (open) "접기" else "펼치기") {
                    opened = if (open) null else s.id
                }.padding(top = 4.dp), lines = if (open) Int.MAX_VALUE else 2)
                if (open) Row(Modifier.fillMaxWidth().padding(top = 6.dp), Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically) {
                    Link(if (s.name.isBlank()) "이름 붙이기" else "이름 고치기", enabled = !busy) { naming = s.id }
                    if (!current) Btn("이 글로 바꾸기", R.drawable.btn_yellow, enabled = !busy) { desk.bringBack(pid, qid, s.content); pages.close() }
                }
            }
        }
    }
    if (q.content.isNotBlank()) Acts {
        Btn("지금 글 남기기", enabled = !busy && list != null) {
            naming = list?.find { it.content == q.content }?.id.orEmpty()
        }
    }
}

@Composable
private fun whenWritten(t: Long): String {
    val at = Instant.ofEpochMilli(t).atZone(ZoneId.systemDefault())
    val day = when (at.toLocalDate()) {
        today() -> "오늘"
        today().minusDays(1) -> "어제"
        else -> (if (at.year == today().year) "" else "${at.year}년 ") + "${at.monthValue}월 ${at.dayOfMonth}일"
    }
    return "$day %02d:%02d".format(at.hour, at.minute)
}
