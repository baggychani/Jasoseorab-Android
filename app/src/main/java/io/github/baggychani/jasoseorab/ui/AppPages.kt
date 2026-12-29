package io.github.baggychani.jasoseorab.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.maxLengthReject
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.then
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.baggychani.jasoseorab.Desk
import io.github.baggychani.jasoseorab.PcLink
import io.github.baggychani.jasoseorab.R
import io.github.baggychani.jasoseorab.Toast
import io.github.baggychani.jasoseorab.core.Deadline
import io.github.baggychani.jasoseorab.core.Limit
import io.github.baggychani.jasoseorab.core.LimitUnit
import io.github.baggychani.jasoseorab.core.Project
import io.github.baggychani.jasoseorab.core.ProjectStatus
import io.github.baggychani.jasoseorab.core.Question
import io.github.baggychani.jasoseorab.core.TrashKind
import io.github.baggychani.jasoseorab.core.parseLimit
import io.github.baggychani.jasoseorab.core.parseQuestions
import kotlinx.coroutines.delay
import java.time.LocalDate

internal fun titleOf(q: Question, i: Int) = q.title.ifBlank { "${i + 1}번 문항" }

// ---------- 지원서 한 장 ----------
@Composable
fun ColumnScope.AppPage(desk: Desk, link: PcLink, id: String) {
    val pages = LocalPages.current
    val context = LocalContext.current
    val p = desk.project(id) ?: return Gone()
    val top = remember { Place() }
    var menu by remember { mutableStateOf(false) }
    fun edit() = pages.open(Page.EditApp(id), top.rect)
    Box(Modifier.weight(1f).fillMaxWidth()) {
        Column(Modifier.fillMaxSize()) {
            Grab(PaddingValues(start = 14.dp, end = 12.dp, top = 10.dp, bottom = 8.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Back()
                    // 이름과 마감을 누르면 바로 고친다.
                    Txt(p.name, hand(26.0), Modifier.weight(1f).place(top).press(label = "정보 고치기") { edit() }.semantics { heading() }, lines = 2)
                    DueTag(p, Modifier.padding(start = 6.dp))
                    Glyph(R.drawable.ic_more, "지원서 메뉴") { menu = true }
                }
                // 마감이 없거나, 이미 낸 지원서의 지난 마감은 적지 않는다.
                val over = p.status.isSubmitted && (Deadline.daysLeft(p.deadline, today()) ?: 0) < 0
                val due = if (over) "" else Deadline.describe(p.deadline).let { if (it.isEmpty()) "" else "$it 마감" }
                val pin = if (p.pinned && !p.isArchived) "고정" else ""
                val info = listOf(pin, p.role, due).filter(String::isNotBlank).joinToString(" · ")
                if (info.isNotEmpty()) Txt(info, plain(14.5, 1.4), Modifier.fillMaxWidth().press(label = "정보 고치기") { edit() }.padding(start = 12.dp, end = 14.dp), color = Crayon.Soft, lines = 2)
            }
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 16.dp)) {
                itemsIndexed(p.questions, key = { _, q -> q.id }) { i, q ->
                    // 답변과 다음 문항 사이는 문항과 제 답변 사이보다 넓다.
                    Column(Modifier.padding(top = 6.dp, bottom = 50.dp).press(label = "답변 쓰기") { pages.open(Page.Answer(id, q.id), it) }) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), Arrangement.spacedBy(10.dp)) {
                            Number(i + 1, art = if (i % 2 == 0) Crayon.Yellow else Crayon.Blue)
                            Txt(titleOf(q, i), hand(19.0, 1.4), Modifier.weight(1f).padding(top = 1.dp))
                        }
                        Column(Modifier.padding(start = 12.dp, end = 12.dp, top = AskGap)) {
                            if (q.isEmpty) Txt("눌러서 쓰기", plain(15.0), color = Crayon.Faint) else Txt(q.content, plain(16.0, 1.75))
                            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                                val limit = p.limitOf(q)
                                val state = if (q.isEmpty) limit.describe() else limit.progress(q.content)
                                Txt(state, plain(14.0), Modifier.weight(1f), color = if (limit.isOver(q.content)) Crayon.Over else Crayon.Soft, lines = 1)
                                if (!q.isEmpty) CopyGlyph(q.content, "답변 복사")
                            }
                        }
                    }
                }
                item(key = "send") {
                    Column(Modifier.padding(horizontal = 8.dp)) {
                        Link("+ 문항 추가") { pages.open(Page.AddQuestions(id)) }
                        Row(Modifier.fillMaxWidth().padding(top = 8.dp), Arrangement.SpaceBetween) {
                            Link("파일로 내보내기") { context.shareProject(p) }
                            Link("이 지원서 버리기", color = Crayon.Over) { pages.toss { desk.toss(TrashKind.Project, id) } }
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
    fun now() = desk.project(pid)?.question(qid)
    OnEdit(title, prompt) { now()?.let { desk.put(pid, it.edit(title = title.text.toString(), prompt = prompt.text.toString())) } }
    Top("문항 고치기")
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 26.dp)) {
        Line("문항") { Paper(title, "예) 지원 동기", plain(16.0, 1.5), Modifier.fillMaxWidth()) }
        Line("질문 원문") { Paper(prompt, "공고에 적힌 질문", plain(16.0, 1.6), Modifier.fillMaxWidth()) }
        LimitEditor(p.limitOf(q)) { now()?.let { cur -> desk.put(pid, cur.edit(limit = it)) } }
        Row(Modifier.fillMaxWidth().padding(top = 16.dp), Arrangement.Center) {
            Link("이 문항 삭제", color = Crayon.Over) {
                pages.answers.close(Page.Answer(pid, qid))
                pages.close()
                desk.removeQuestion(pid, qid)
            }
        }
    }
}

/** 분량 기준. 고른 즉시 반영된다. */
@Composable
fun LimitEditor(limit: Limit, change: (Limit) -> Unit) {
    val max = rememberTextFieldState(if (limit.max > 0) limit.max.toString() else "")
    fun fixed(l: Limit) = if (l.max in 1..<l.min) l.copy(min = 0) else l
    OnEdit(max) { change(fixed(limit.copy(max = max.text.toString().toIntOrNull() ?: 0))) }
    Column(Modifier.padding(top = 16.dp)) {
        Txt("분량 기준", hand(16.0), Modifier.padding(bottom = 6.dp), color = Crayon.Blue)
        Choices(LimitUnit.entries, limit.unit, { if (it == LimitUnit.CharsNoSpace) "공백 제외 글자 수" else it.label }, columns = 2) { change(limit.copy(unit = it)) }
        if (limit.unit != LimitUnit.None) Line("최대", trailing = { Txt(limit.suffix, plain(16.0)) }) {
            Paper(max, "제한 없음", plain(17.0, 1.4, 600), Modifier.fillMaxWidth(), label = "최대 분량", single = true, keyboard = KeyboardOptions(keyboardType = KeyboardType.Number), input = DIGITS)
        }
        if (limit.unit == LimitUnit.Bytes) Choices(listOf("utf8", "euckr"), limit.enc, { if (it == "utf8") "한글 3바이트" else "한글 2바이트" }, Modifier.padding(top = 8.dp), columns = 2) { change(limit.copy(enc = it)) }
    }
}

val DIGITS = InputTransformation.maxLengthReject(6).then { if (asCharSequence().any { !it.isDigit() }) revertAllChanges() }

@Composable
fun ColumnScope.AddQuestionsPage(desk: Desk, pid: String) {
    val pages = LocalPages.current
    val p = desk.project(pid) ?: return Gone()
    val text = rememberTextFieldState()
    Top("문항 추가")
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 26.dp)) { QuestionPaste(text, p.defaultLimit) }
    val found = read(text.text.toString(), p.defaultLimit)
    Acts {
        Btn("취소") { pages.close() }
        Btn(if (found.size > 1) "${found.size}개 추가" else "추가", R.drawable.btn_blue, found.isNotEmpty()) {
            desk.project(pid)?.let { desk.put(it.withQuestions(it.questions + found)) }
            pages.close()
        }
    }
}

private fun read(text: String, base: Limit) = parseQuestions(text).map { Question.new(it.title, parseLimit(it.title + "\n" + it.prompt, base), it.prompt) }

/** 공고의 문항을 통째로 붙여 넣는 칸. 번호와 글자 수를 읽어 나눈다. */
@Composable
private fun QuestionPaste(text: TextFieldState, base: Limit) {
    Paper(text, "공고의 문항을 붙여 넣거나 직접 적어 주세요.\n예) 1. 지원 동기 (700자 이내)", plain(16.0, 1.6), Modifier.fillMaxWidth().heightIn(min = 110.dp), label = "문항")
    val found = read(text.text.toString(), base)
    found.forEachIndexed { i, q ->
        Row(Modifier.fillMaxWidth().dashedLine().padding(vertical = 8.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Number(i + 1)
            Txt(q.title, plain(15.0, 1.4, 600), Modifier.weight(1f), lines = 2)
            Txt(Limit.from(q.limitJson).let { if (it.max > 0 && it.unit != LimitUnit.None) "${it.max}${it.suffix}" else "제한 없음" }, plain(14.0), color = Crayon.Soft)
        }
    }
}

// ---------- 지원 정보 ----------
@Composable
fun ColumnScope.NewAppPage(desk: Desk) {
    val pages = LocalPages.current
    val name = rememberTextFieldState(); val role = rememberTextFieldState(); val questions = rememberTextFieldState()
    var due by rememberSaveable { mutableStateOf("") }
    var limit by remember { mutableStateOf(Limit(LimitUnit.Chars, max = 700)) }
    val sheet = LocalSheet.current
    val first = remember { FocusRequester() }
    Top("새 지원서")
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 26.dp)) {
        Line("회사 · 기관") { Paper(name, "어디에 지원하나요?", plain(17.0, 1.4, 600), Modifier.fillMaxWidth().focusRequester(first), single = true) }
        Line("직무") { Paper(role, "예) 콘텐츠 기획", plain(16.0, 1.4), Modifier.fillMaxWidth(), single = true) }
        DueLine(due) { due = it }
        Txt("문항", hand(16.0), Modifier.padding(top = 16.dp, bottom = 6.dp), color = Crayon.Blue)
        QuestionPaste(questions, limit)
        LimitEditor(limit) { limit = it }
        Txt("문항에 글자 수가 적혀 있으면 그 기준을 먼저 써요.", plain(14.0), Modifier.padding(top = 6.dp, bottom = 16.dp), color = Crayon.Soft)
    }
    Acts {
        Btn("취소") { pages.close() }
        Btn("저장", R.drawable.btn_blue, name.text.isNotBlank()) {
            val list = read(questions.text.toString(), limit).ifEmpty { listOf(Question.new("", limit)) }
            val p = Project.new(name.text.toString().trim(), role.text.toString().trim(), due, limit, list)
            desk.put(p)
            pages.close(sheet); pages.open(Page.App(p.id))
        }
    }
    LaunchedEffect(Unit) { while (sheet.t.isRunning) delay(30); runCatching { first.requestFocus() } }
}

@Composable
fun ColumnScope.EditAppPage(desk: Desk, id: String) {
    val pages = LocalPages.current
    val p = desk.project(id) ?: return Gone()
    val name = rememberTextFieldState(p.title); val role = rememberTextFieldState(p.role); val url = rememberTextFieldState(p.url)
    OnEdit(name, role, url) { desk.project(id)?.let { desk.put(it.edit(name = name.text.toString(), role = role.text.toString(), url = url.text.toString().trim())) } }
    Top("지원 정보") { if (p.isArchived) Tag("보관 중", art = R.drawable.tag_blue) }
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 26.dp)) {
        Line("회사 · 기관") { Paper(name, "이름 없는 지원서", plain(17.0, 1.4, 600), Modifier.fillMaxWidth(), single = true) }
        Line("직무") { Paper(role, "예) 콘텐츠 기획", plain(16.0, 1.4), Modifier.fillMaxWidth(), single = true) }
        DueLine(p.deadline, p.isArchived) { value -> desk.project(id)?.let { desk.put(it.edit(deadline = value)) } }
        Line("공고 주소") { Paper(url, "https://", plain(15.0, 1.4), Modifier.fillMaxWidth(), single = true, keyboard = KeyboardOptions(keyboardType = KeyboardType.Uri)) }
        Txt("진행 상태", hand(16.0), Modifier.padding(top = 16.dp, bottom = 6.dp), color = Crayon.Blue)
        Choices(ProjectStatus.entries, p.status, { it.label }) { s -> desk.project(id)?.let { desk.put(it.edit(status = s)) } }
        LimitEditor(p.defaultLimit) { l -> desk.project(id)?.let { desk.put(it.edit(limit = l)) } }
        Txt("새로 추가하는 문항에 쓰는 기준이에요. 이미 있는 문항은 바뀌지 않아요.", plain(14.0), Modifier.padding(top = 6.dp, bottom = 16.dp), color = Crayon.Soft)
    }
}

@Composable
private fun DueLine(value: String, archived: Boolean = false, change: (String) -> Unit) {
    val context = LocalContext.current
    val bell = LocalBell.current
    Line("마감") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Pick(Deadline.date(value)?.let { Deadline.describe(it.toString()) } ?: "", "마감 날짜", Modifier.weight(1f)) {
                context.pickDate(value.take(10), clear = { change("") }) { d -> change(if (Deadline.time(value).isEmpty()) "$d" else "${d}T${Deadline.time(value)}") }
            }
            if (value.isNotEmpty()) Pick(Deadline.time(value), "마감 시간", hint = "시간") { context.pickTime(Deadline.time(value)) { change(value.take(10) + "T" + it) } }
        }
    }
    if (value.isNotEmpty() && archived) {
        Txt("보관한 지원서는 마감을 알려 드리지 않아요.", plain(14.0), Modifier.padding(vertical = 8.dp), color = Crayon.Soft)
    } else if (value.isNotEmpty()) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        val shut = bell.on && !bell.allowed && bell.asked
        Txt(if (!bell.on) "마감 알림을 모두 꺼 두었어요." else if (shut) "핸드폰 설정에서 알림이 꺼져 있어요." else "3일 전, 하루 전, 당일 아침에 알려 드려요.", plain(14.0), Modifier.weight(1f), color = Crayon.Soft)
        if (shut) Link("설정 열기") { context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)) }
        else Link(if (bell.on) "알림 끄기" else "알림 켜기") { bell.turn(!bell.on) }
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
