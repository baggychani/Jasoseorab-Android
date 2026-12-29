package io.github.baggychani.jasoseorab.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import io.github.baggychani.jasoseorab.Desk
import io.github.baggychani.jasoseorab.PcLink
import io.github.baggychani.jasoseorab.R
import io.github.baggychani.jasoseorab.Samples
import io.github.baggychani.jasoseorab.Toast
import io.github.baggychani.jasoseorab.core.Deadline
import io.github.baggychani.jasoseorab.core.Limit
import io.github.baggychani.jasoseorab.core.LimitUnit
import io.github.baggychani.jasoseorab.core.Project
import io.github.baggychani.jasoseorab.core.Question
import io.github.baggychani.jasoseorab.core.TrashKind
import io.github.baggychani.jasoseorab.core.asApplicationQuestion
import io.github.baggychani.jasoseorab.core.parseQuestions
import io.github.baggychani.jasoseorab.core.tracksDeadline
import kotlinx.coroutines.delay
import java.time.LocalDate

internal fun titleOf(q: Question, i: Int) = q.title.ifBlank { q.prompt.ifBlank { "${i + 1}번 문항" } }

// ---------- 지원서 한 장 ----------
@Composable
fun ColumnScope.AppPage(desk: Desk, link: PcLink, id: String) {
    val pages = LocalPages.current
    val p = desk.project(id) ?: return Gone()
    val top = remember { Place() }
    var menu by remember { mutableStateOf(false) }
    var exporting by rememberSaveable(id) { mutableStateOf(false) }
    var discarding by remember(id) { mutableStateOf(false) }
    fun edit() = pages.open(Page.EditApp(id), top.rect)
    Box(Modifier.weight(1f).fillMaxWidth()) {
        Column(Modifier.fillMaxSize()) {
            Grab(PaddingValues(start = 9.dp, end = 9.dp, top = 15.dp, bottom = 14.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Back()
                    Column(Modifier.weight(1f).place(top).openOnDoubleTap("정보 고치기") { edit() }
                        .semantics { if (p.isArchived) stateDescription = "보관 중" }
                        .padding(start = 2.dp, end = 4.dp)) {
                        Txt(p.name, plain(19.0, 1.3, 700), Modifier.semantics { heading() }, lines = 1)
                        if (p.role.isNotBlank()) Txt(p.role, plain(14.0, 1.35, 500),
                            Modifier.padding(top = TitleInfoGap), color = Crayon.Soft, lines = 1)
                    }
                    DeadlineClock(p.deadline)
                    Glyph(R.drawable.ic_more, "지원서 메뉴") { menu = true }
                }
            }
            Box(Modifier.fillMaxWidth().padding(horizontal = 26.dp).height(1.dp).background(Crayon.Line))
            LazyColumn(Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 26.dp, vertical = 20.dp)) {
                itemsIndexed(p.questions, key = { _, q -> q.id }) { i, q ->
                    Column {
                        if (i > 0) Box(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 20.dp).dashedLine())
                        Column(Modifier.fillMaxWidth().openOnDoubleTap("답변 쓰기") { pages.open(Page.Answer(id, q.id), it) }) {
                            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
                                Number(i + 1, art = if (i % 2 == 0) Crayon.Yellow else Crayon.Blue)
                                Prose(
                                    titleOf(q, i),
                                    plain(15.5, 1.45, 700).copy(letterSpacing = (-.02).em),
                                    Modifier.weight(1f).padding(top = 1.dp),
                                )
                            }
                            val limit = p.limitOf(q)
                            if (!q.isEmpty) Prose(q.content, plain(16.0, 1.75), Modifier.padding(top = 15.dp))
                            Row(Modifier.fillMaxWidth().padding(top = 4.dp).heightIn(min = 44.dp),
                                horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                                val state = if (q.isEmpty) limit.describe() else limit.progress(q.content)
                                Txt(state, plain(13.5, 1.4, 500), color = if (limit.isOver(q.content)) Crayon.Over else WritingColors.Muted)
                                if (!q.isEmpty) CopyGlyph(q.content, "답변 복사")
                            }
                        }
                    }
                }
                item(key = "send") {
                    Column(Modifier.padding(top = 16.dp)) {
                        Link("+ 문항 추가") { pages.open(Page.AddQuestions(id)) }
                        Row(Modifier.fillMaxWidth().padding(top = 8.dp), Arrangement.SpaceBetween) {
                            Link("파일로 내보내기") { exporting = true }
                            Link("이 지원서 버리기", color = Crayon.Over) { discarding = true }
                        }
                    }
                }
            }
        }
        if (menu) Drop({ menu = false }, buildList {
            add("정보 고치기" to { edit() })
            if (!p.isArchived) add((if (p.pinned) "고정 풀기" else "맨 위에 고정") to { pinProject(desk, link, p) })
            add((if (p.isArchived) "보관 해제" else "보관하기") to { moveProject(desk, link, p) })
        })
        if (exporting) ProjectExportDialog(p) { exporting = false }
        if (discarding) ConfirmProjectTrash(p, dismiss = { discarding = false }, confirm = {
            discarding = false
            if (!desk.receiving && pages.top?.page == Page.App(id)) {
                pages.toss { desk.toss(TrashKind.Project, id) }
            }
        })
    }
}

/** 보고 있던 것이 사라졌을 때. 종이를 닫는다. */
@Composable
fun ColumnScope.Gone() {
    val pages = LocalPages.current
    val sheet = LocalSheet.current
    LaunchedEffect(Unit) { pages.close(sheet) }
}

// ---------- 문항 ----------
@Composable
fun ColumnScope.EditQuestionPage(desk: Desk, pid: String, qid: String) {
    val pages = LocalPages.current
    val p = desk.project(pid) ?: return Gone()
    val q = p.question(qid) ?: return Gone()
    val title = rememberTextFieldState(q.title)
    val prompt = rememberTextFieldState(q.prompt)
    var deleting by remember(pid, qid) { mutableStateOf(false) }
    fun now() = desk.project(pid)?.question(qid)
    OnEdit(title, prompt) { now()?.let { desk.put(pid, it.edit(title = title.text.toString(), prompt = prompt.text.toString())) } }
    EditLimitForm("문항 고치기", p.limitOf(q), change = { next ->
        now()?.let { cur -> desk.put(pid, cur.edit(limit = next, previousLimit = p.limitOf(cur))) }
    }, actions = {
        Row(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 12.dp), Arrangement.Center) {
            Link("이 문항 삭제", color = Crayon.Over) { deleting = true }
        }
    }) {
        Line("문항 제목") {
            Paper(title, "예) 지원 동기", plain(16.0, 1.5), Modifier.fillMaxWidth(),
                padding = PaddingValues(vertical = 4.dp), prose = true)
        }
        Txt("질문 원문", hand(16.0), Modifier.padding(top = 16.dp, bottom = 6.dp), color = Crayon.Blue)
        Paper(prompt, "공고에 적힌 질문", plain(16.0, 1.6), Modifier.fillMaxWidth().heightIn(min = 180.dp), prose = true)
    }
    if (deleting) {
        val index = p.questions.indexOfFirst { it.id == qid }
        ConfirmQuestionDelete(titleOf(q, index), dismiss = { deleting = false }, confirm = {
            deleting = false
            if (!desk.receiving && pages.top?.page == Page.EditQuestion(pid, qid) && now() == q) {
                pages.answers.close(Page.Answer(pid, qid))
                pages.close()
                desk.removeQuestion(pid, qid)
            }
        })
    }
}

@Composable
fun ColumnScope.AddQuestionsPage(desk: Desk, pid: String) {
    val pages = LocalPages.current
    val p = desk.project(pid) ?: return Gone()
    val text = rememberTextFieldState()
    Top("문항 추가")
    val found = rememberQuestions(text, p.defaultLimit)
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 26.dp)) { QuestionPaste(text, found) }
    Acts {
        Btn("취소") { pages.close() }
        Btn(if (found.size > 1) "${found.size}개 추가" else "추가", R.drawable.btn_blue, found.isNotEmpty()) {
            desk.project(pid)?.let { desk.put(it.withQuestions(it.questions + found)) }
            pages.close()
        }
    }
}

/** 새 지원서와 문항 추가 모두 미리 본 문항을 그대로 넣는다. */
@Composable
private fun rememberQuestions(text: TextFieldState, base: Limit): List<Question> {
    val source = text.text.toString()
    return remember(source, base) { parseQuestions(source).map { it.asApplicationQuestion(base) } }
}

/** 공고의 문항을 통째로 붙여 넣는 칸. 번호와 글자 수를 읽어 나눈다. */
@Composable
private fun QuestionPaste(text: TextFieldState, found: List<Question>) {
    Paper(text, "공고의 문항을 붙여 넣거나 직접 적어 주세요.\n예) 1. 지원 동기 (700자 이내)", plain(16.0, 1.6), Modifier.fillMaxWidth().heightIn(min = 110.dp), label = "문항", prose = true)
    found.forEachIndexed { i, q ->
        Row(Modifier.fillMaxWidth().dashedLine().padding(vertical = 8.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Number(i + 1)
            Prose(q.title, plain(15.0, 1.4, 600), Modifier.weight(1f), lines = 2)
            val size = with(Limit.from(q.limitJson)) {
                when {
                    unit == LimitUnit.None -> "제한 없음"
                    min > 0 && max > 0 -> "$min~$max$suffix"
                    min > 0 -> "$min$suffix 이상"
                    max > 0 -> "$max$suffix"
                    else -> "제한 없음"
                }
            }
            Txt(size, plain(14.0), color = Crayon.Soft)
        }
    }
}

// ---------- 지원 정보 ----------
@Composable
fun ColumnScope.NewAppPage(desk: Desk) {
    val pages = LocalPages.current
    val name = rememberTextFieldState(); val role = rememberTextFieldState(); val questions = rememberTextFieldState()
    var due by rememberSaveable { mutableStateOf("") }
    var unit by rememberSaveable { mutableStateOf(LimitUnit.Chars) }
    var encoding by rememberSaveable { mutableStateOf("utf8") }
    val maximum = rememberTextFieldState("700")
    val limit = Limit(unit, max = if (unit == LimitUnit.None) 0 else maximum.text.toString().toIntOrNull() ?: 0, enc = encoding)
    val found = rememberQuestions(questions, limit)
    val sheet = LocalSheet.current
    val first = remember { FocusRequester() }
    LimitForm("새 지원서", limit, maximum, chooseUnit = { unit = it }, chooseEncoding = { encoding = it },
        hint = "문항에 글자 수가 적혀 있으면 그 기준을 먼저 써요.", actions = {
            Acts {
                Btn("취소") { pages.close() }
                Btn("저장", R.drawable.btn_blue, name.text.isNotBlank()) {
                    val list = found.ifEmpty { listOf(Question.new("", limit)) }
                    val p = Project.new(name.text.toString().trim(), role.text.toString().trim(), due, limit, list)
                    desk.put(p)
                    pages.close(sheet); pages.open(Page.App(p.id))
                }
            }
        }) {
        Line("회사 · 기관") { Paper(name, "어디에 지원하나요?", plain(17.0, 1.4, 600), Modifier.fillMaxWidth().focusRequester(first), single = true) }
        Line("직무") { Paper(role, "예) 콘텐츠 기획", plain(16.0, 1.4), Modifier.fillMaxWidth(), single = true) }
        DueLine(due) { due = it }
        Txt("문항", hand(16.0), Modifier.padding(top = 16.dp, bottom = 6.dp), color = Crayon.Blue)
        QuestionPaste(questions, found)
    }
    LaunchedEffect(Unit) { while (sheet.t.isRunning) delay(30); runCatching { first.requestFocus() } }
}

@Composable
fun ColumnScope.EditAppPage(desk: Desk, id: String) {
    val p = desk.project(id) ?: return Gone()
    val name = rememberTextFieldState(p.title); val role = rememberTextFieldState(p.role); val url = rememberTextFieldState(p.url)
    OnEdit(name, role, url) { desk.project(id)?.let { desk.put(it.edit(name = name.text.toString(), role = role.text.toString(), url = url.text.toString().trim())) } }
    EditLimitForm("지원 정보", p.defaultLimit, change = { next ->
        desk.project(id)?.let { desk.put(it.edit(limit = next)) }
    }, hint = "새로 추가하는 문항에만 적용돼요.",
        trailing = { if (p.isArchived) Tag("보관 중", art = R.drawable.tag_blue) }) {
        Line("회사 · 기관") { Paper(name, "이름 없는 지원서", plain(17.0, 1.4, 600), Modifier.fillMaxWidth(), single = true) }
        Line("직무") { Paper(role, "예) 콘텐츠 기획", plain(16.0, 1.4), Modifier.fillMaxWidth(), single = true) }
        DueLine(p.deadline, showReminders = p.tracksDeadline && !Samples.owns(p.id)) { value ->
            desk.project(id)?.let { desk.put(it.edit(deadline = value)) }
        }
        Line("공고 주소") { Paper(url, "https://", plain(15.0, 1.4), Modifier.fillMaxWidth(), single = true, keyboard = KeyboardOptions(keyboardType = KeyboardType.Uri)) }
        StatusLine(p.status) { status ->
            desk.project(id)?.let { desk.put(it.edit(status = status)) }
        }
    }
}

@Composable
private fun DueLine(value: String, showReminders: Boolean = true, change: (String) -> Unit) {
    val context = LocalContext.current
    val bell = LocalBell.current
    Line("마감") {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Pick(shortDeadline(value.take(10)), "마감 날짜", Modifier.weight(1f)) {
                context.pickDate(value.take(10), clear = { change("") }) { d -> change(if (Deadline.time(value).isEmpty()) "$d" else "${d}T${Deadline.time(value)}") }
            }
            if (value.isNotEmpty()) Pick(shortTime(value), "마감 시간", Modifier.widthIn(min = 44.dp), hint = "시간") {
                context.pickTime(Deadline.time(value)) { change(value.take(10) + "T" + it) }
            }
        }
    }
    if (!showReminders || value.isBlank()) return
    val now = currentMinute()
    val days = remember(value, now) { Deadline.upcomingReminderDays(value, now) }
    if (days.isEmpty()) return
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        val shut = bell.on && !bell.allowed && (bell.asked || android.os.Build.VERSION.SDK_INT < 33)
        val reminder = when {
            !bell.on -> "모든 마감 알림 꺼짐"
            shut -> "핸드폰 설정에서 알림 꺼짐"
            else -> days.joinToString(" · ") { when (it) { 0 -> "당일 아침"; 1 -> "하루 전"; else -> "${it}일 전" } }
        }
        Txt(reminder, plain(14.0, 1.4), Modifier.weight(1f).padding(vertical = 6.dp), color = Crayon.Soft)
        if (shut) Link("설정 열기") { context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)) }
        else Link(if (bell.on) "전체 알림 끄기" else "전체 알림 켜기") { bell.turn(!bell.on) }
    }
}

fun Context.pickDate(value: String, clear: () -> Unit, pick: (LocalDate) -> Unit) {
    val at = Deadline.date(value) ?: LocalDate.now()
    val dialog = DatePickerDialog(this, { _, y, m, d -> pick(LocalDate.of(y, m + 1, d)) }, at.year, at.monthValue - 1, at.dayOfMonth)
    if (value.isNotEmpty()) dialog.setButton(DialogInterface.BUTTON_NEUTRAL, "지우기") { _, _ -> clear() }
    dialog.show()
}

private fun Context.pickTime(value: String, pick: (String) -> Unit) {
    val (h, m) = value.split(':').mapNotNull(String::toIntOrNull).let { if (it.size == 2) it[0] to it[1] else 18 to 0 }
    TimePickerDialog(this, { _, hour, minute -> pick("%02d:%02d".format(hour, minute)) }, h, m, true).show()
}
