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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.baggychani.jasoseorab.Desk
import io.github.baggychani.jasoseorab.R
import io.github.baggychani.jasoseorab.Toast
import io.github.baggychani.jasoseorab.core.Deadline
import io.github.baggychani.jasoseorab.core.Limit
import io.github.baggychani.jasoseorab.core.LimitUnit
import io.github.baggychani.jasoseorab.core.Project
import io.github.baggychani.jasoseorab.core.ProjectStatus
import io.github.baggychani.jasoseorab.core.Question
import io.github.baggychani.jasoseorab.core.Snapshot
import io.github.baggychani.jasoseorab.core.TrashKind
import io.github.baggychani.jasoseorab.core.format
import io.github.baggychani.jasoseorab.core.parseLimit
import io.github.baggychani.jasoseorab.core.parseQuestions
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

private fun titleOf(q: Question, i: Int) = q.title.ifBlank { "${i + 1}번 문항" }

// ---------- 지원서 한 장 ----------
@Composable
fun ColumnScope.AppPage(desk: Desk, id: String) {
    val pages = LocalPages.current
    val context = LocalContext.current
    val p = desk.project(id) ?: return Gone()
    Grab {
        // 이름과 마감을 누르면 바로 고친다. 연필은 고칠 수 있다는 표시다.
        val top = remember { Place() }
        Column(Modifier.fillMaxWidth().place(top).press(label = "정보 고치기") { pages.open(Page.EditApp(id), top.rect) }) {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
                Txt(p.name, hand(29.0), Modifier.weight(1f).semantics { heading() }, lines = 2)
                DueTag(p)
                Glyph(R.drawable.ic_edit, "정보 고치기") { pages.open(Page.EditApp(id), top.rect) }
            }
            // 마감이 없거나, 이미 낸 지원서의 지난 마감은 적지 않는다.
            val over = p.status.isSubmitted && (Deadline.daysLeft(p.deadline, today()) ?: 0) < 0
            val due = if (over) "" else Deadline.describe(p.deadline).let { if (it.isEmpty()) "" else "$it 마감" }
            val info = listOf(p.role, due).filter(String::isNotBlank).joinToString(" · ")
            if (info.isNotEmpty()) Txt(info, plain(15.0, 1.5), lines = 2)
        }
    }
    LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(start = 26.dp, end = 26.dp, top = 6.dp, bottom = 20.dp)) {
        itemsIndexed(p.questions, key = { _, q -> q.id }) { i, q ->
            Column(Modifier.padding(bottom = 20.dp).press(label = "답변 쓰기") { pages.open(Page.Answer(id, q.id), it) }) {
                Row(Modifier.padding(bottom = 9.dp), Arrangement.spacedBy(10.dp)) {
                    Number(i + 1, art = if (i % 2 == 0) Crayon.Yellow else Crayon.Blue)
                    Txt(titleOf(q, i), hand(19.0), Modifier.weight(1f))
                }
                if (q.isEmpty) Txt("눌러서 쓰기", plain(15.0), color = Crayon.Faint) else Txt(q.content, plain(16.0, 1.75))
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    val limit = p.limitOf(q)
                    val state = if (q.isEmpty) limit.describe() else limit.progress(q.content)
                    Txt(state, plain(14.0), Modifier.weight(1f), color = if (limit.isOver(q.content)) Crayon.Over else Crayon.Soft, lines = 1)
                    if (!q.isEmpty) CopyGlyph(q.content, "답변 복사")
                }
            }
        }
        item(key = "send") {
            Link("+ 문항 추가") { pages.open(Page.AddQuestions(id)) }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), Arrangement.SpaceBetween) {
                Link("파일로 내보내기") { context.shareProject(p) }
                Link("이 지원서 버리기", color = Crayon.Over) { pages.toss { desk.toss(TrashKind.Project, id) } }
            }
        }
    }
    Acts { Btn("닫기", R.drawable.btn_blue) { pages.close() } }
}

/** 보고 있던 것이 사라졌을 때. 종이를 닫는다. */
@Composable
fun ColumnScope.Gone() {
    val pages = LocalPages.current
    val sheet = LocalSheet.current
    LaunchedEffect(Unit) { pages.close(sheet) }
}

// ---------- 답변 쓰기 ----------
@OptIn(ExperimentalLayoutApi::class, ExperimentalComposeUiApi::class)
@Composable
fun ColumnScope.AnswerPage(desk: Desk, pid: String, first: String) {
    val pages = LocalPages.current
    val context = LocalContext.current
    val p = desk.project(pid) ?: return Gone()
    var qid by rememberSaveable { mutableStateOf(first) }
    val at = p.questions.indexOfFirst { it.id == qid }
    val q = p.questions.getOrNull(at) ?: return Gone()
    // 문항을 오가도 쓰던 글과 되돌리기 기록이 남게, 문항마다 편집기를 하나씩 둔다.
    val fields = remember { HashMap<String, TextFieldState>() }
    val field = fields.getOrPut(qid) { TextFieldState(q.content) }
    val writing = remember { FocusRequester() }
    val focus = LocalFocusManager.current
    val typing = WindowInsets.isImeVisible
    val limit = p.limitOf(q)
    var whole by remember(qid) { mutableStateOf(false) }

    OnEdit(field) { desk.write(pid, qid, field.text.toString()) }
    val incoming = desk.incoming
    LaunchedEffect(incoming) {
        if (incoming == null) return@LaunchedEffect
        fields[incoming.questionId]?.edit { replace(0, length, incoming.text) }
        desk.incoming = null
    }

    Grab {
        if (p.questions.size > 1 && !typing) Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            p.questions.take(8).forEachIndexed { i, other ->
                Box(Modifier.semantics { contentDescription = "${i + 1}번 문항으로" }.press { qid = other.id }.padding(vertical = 8.dp).padding(end = 10.dp)) {
                    Number(i + 1, art = if (other.id == qid) Crayon.Blue else if (other.isEmpty) Crayon.Cream else Crayon.Yellow, size = if (other.id == qid) 30.dp else 26.dp)
                }
            }
        }
        Txt(titleOf(q, at), hand(if (typing) 19.0 else 23.0), Modifier.semantics { heading() }, lines = if (typing) 2 else 5)
        if (q.prompt.isNotBlank() && !typing) Txt(q.prompt, plain(14.5, 1.5), Modifier.padding(top = 4.dp).press(label = "질문 펼치기") { whole = !whole }, color = Crayon.Soft, lines = if (whole) 12 else 2)
    }
    key(qid) {
        Paper(field, "여기에 써 보세요", plain(17.0, 1.75), Modifier.weight(1f).fillMaxWidth().focusRequester(writing), label = "답변", padding = PaddingValues(start = 26.dp, end = 26.dp, bottom = 12.dp))
    }
    val text = field.text.toString()
    val over = limit.isOver(text)
    Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 18.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Txt(limit.progress(text), hand(19.0), color = if (over) Crayon.Over else Crayon.Ink, lines = 1)
            if (over) Txt("${format(limit.measure(text) - limit.max)}${limit.suffix} 넘쳤어요", plain(13.5, 1.3, 700), color = Crayon.Over, lines = 1)
            else if (limit.unit == LimitUnit.CharsNoSpace) Txt("공백 제외", plain(13.5, 1.3), color = Crayon.Soft, lines = 1)
        }
        Link("되돌리기", enabled = field.undoState.canUndo) { field.undoState.undo() }
        Link("다시", enabled = field.undoState.canRedo) { field.undoState.redo() }
        if (typing) Link("완료") { focus.clearFocus() }
    }
    if (!typing) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp), Arrangement.SpaceBetween) {
            Link("지난 글") { pages.open(Page.Past(pid, qid)) }
            CopyGlyph(text, "답변 복사")
            Link("문항 고치기") { pages.open(Page.EditQuestion(pid, qid)) }
        }
        Acts { Btn("닫기", R.drawable.btn_blue) { pages.close() } }
    }
    // 빈 답변을 열면 바로 쓸 수 있게 키보드를 올린다.
    val sheet = LocalSheet.current
    LaunchedEffect(Unit) { if (q.isEmpty && !pages.calm) { while (sheet.t.isRunning) delay(30); if (!sheet.leaving) runCatching { writing.requestFocus() } } }
}

/** 지난 글. 3분마다, 그리고 많이 지우기 직전에 저절로 남은 글이다. */
@Composable
fun ColumnScope.PastPage(desk: Desk, pid: String, qid: String) {
    val pages = LocalPages.current
    val q = desk.project(pid)?.question(qid) ?: return Gone()
    var list by remember { mutableStateOf<List<Snapshot>?>(null) }
    var opened by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { list = desk.history(pid, qid).filter { it.content != q.content } }
    Grab { Txt("지난 글", hand(29.0), Modifier.semantics { heading() }); Txt("눌러서 펼쳐 보고, 다시 가져올 수 있어요.", plain(14.5), color = Crayon.Soft) }
    LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(horizontal = 26.dp)) {
        val shown = list ?: return@LazyColumn
        if (shown.isEmpty()) item { Txt("아직 남은 지난 글이 없어요. 쓰는 동안 저절로 남겨 둘게요.", plain(15.0), Modifier.padding(top = 20.dp), color = Crayon.Faint) }
        items(shown, key = { it.id }) { s ->
            val open = opened == s.id
            Column(Modifier.fillMaxWidth().dashedLine().press(label = if (open) "접기" else "펼치기") { opened = if (open) null else s.id }.padding(vertical = 12.dp)) {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                    Txt(whenWritten(s.at), hand(18.0), Modifier.weight(1f), lines = 1)
                    Txt("${s.content.codePointCount(0, s.content.length)}자", plain(14.0), color = Crayon.Soft)
                }
                if (s.label.isNotBlank()) Txt(s.label.substringBefore(':'), plain(13.5, 1.4, 600), color = Crayon.Blue, lines = 1)
                Txt(s.content, plain(15.0, 1.7), Modifier.padding(top = 4.dp), lines = if (open) Int.MAX_VALUE else 2)
                if (open) Row(Modifier.fillMaxWidth().padding(top = 6.dp), Arrangement.Center) {
                    Btn("이 글로 바꾸기", R.drawable.btn_yellow) { desk.bringBack(pid, qid, s.content); pages.close() }
                }
            }
        }
    }
    Acts { Btn("닫기", R.drawable.btn_blue) { pages.close() } }
}

@Composable
private fun whenWritten(t: Long): String {
    val at = Instant.ofEpochMilli(t).atZone(ZoneId.systemDefault())
    val day = when (at.toLocalDate()) { today() -> "오늘"; today().minusDays(1) -> "어제"; else -> "${at.monthValue}월 ${at.dayOfMonth}일" }
    return "$day %02d:%02d".format(at.hour, at.minute)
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
    Grab { Txt("문항 고치기", hand(29.0), Modifier.semantics { heading() }) }
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 26.dp)) {
        Line("문항") { Paper(title, "예) 지원 동기", plain(16.0, 1.5), Modifier.fillMaxWidth()) }
        Line("질문 원문") { Paper(prompt, "공고에 적힌 질문", plain(16.0, 1.6), Modifier.fillMaxWidth()) }
        LimitEditor(p.limitOf(q)) { now()?.let { cur -> desk.put(pid, cur.edit(limit = it)) } }
        Row(Modifier.fillMaxWidth().padding(top = 16.dp), Arrangement.Center) { Link("이 문항 삭제", color = Crayon.Over) { pages.shut(Page.Answer(pid, qid)); pages.close(); desk.removeQuestion(pid, qid) } }
    }
    Acts { Btn("닫기", R.drawable.btn_blue) { pages.close() } }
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
    Grab { Txt("문항 추가", hand(29.0), Modifier.semantics { heading() }) }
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
    Grab { Txt("새 지원서", hand(29.0), Modifier.semantics { heading() }) }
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
    Grab { Txt("지원 정보", hand(29.0), Modifier.semantics { heading() }) }
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 26.dp)) {
        Line("회사 · 기관") { Paper(name, "이름 없는 지원서", plain(17.0, 1.4, 600), Modifier.fillMaxWidth(), single = true) }
        Line("직무") { Paper(role, "예) 콘텐츠 기획", plain(16.0, 1.4), Modifier.fillMaxWidth(), single = true) }
        DueLine(p.deadline) { value -> desk.project(id)?.let { desk.put(it.edit(deadline = value)) } }
        Line("공고 주소") { Paper(url, "https://", plain(15.0, 1.4), Modifier.fillMaxWidth(), single = true, keyboard = KeyboardOptions(keyboardType = KeyboardType.Uri)) }
        Txt("진행 상태", hand(16.0), Modifier.padding(top = 16.dp, bottom = 6.dp), color = Crayon.Blue)
        Choices(ProjectStatus.entries, p.status, { it.label }) { s -> desk.project(id)?.let { desk.put(it.edit(status = s)) } }
        LimitEditor(p.defaultLimit) { l -> desk.project(id)?.let { desk.put(it.edit(limit = l)) } }
        Txt("새로 추가하는 문항에 쓰는 기준이에요. 이미 있는 문항은 바뀌지 않아요.", plain(14.0), Modifier.padding(top = 6.dp, bottom = 16.dp), color = Crayon.Soft)
    }
    Acts { Btn("닫기", R.drawable.btn_blue) { pages.close() } }
}

@Composable
private fun DueLine(value: String, change: (String) -> Unit) {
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
    if (value.isNotEmpty()) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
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
