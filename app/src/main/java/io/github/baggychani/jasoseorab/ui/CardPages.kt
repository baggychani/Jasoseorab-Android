package io.github.baggychani.jasoseorab.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.baggychani.jasoseorab.BuildConfig
import io.github.baggychani.jasoseorab.Desk
import io.github.baggychani.jasoseorab.PcLink
import io.github.baggychani.jasoseorab.R
import io.github.baggychani.jasoseorab.Toast
import io.github.baggychani.jasoseorab.Update
import io.github.baggychani.jasoseorab.core.FieldType
import io.github.baggychani.jasoseorab.core.HitKind
import io.github.baggychani.jasoseorab.core.ImportResult
import io.github.baggychani.jasoseorab.core.Material
import io.github.baggychani.jasoseorab.core.Spec
import io.github.baggychani.jasoseorab.core.SpecKind
import io.github.baggychani.jasoseorab.core.TrashItem
import io.github.baggychani.jasoseorab.core.TrashKind
import io.github.baggychani.jasoseorab.core.search
import io.github.baggychani.jasoseorab.core.withId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate

@Composable
fun ColumnScope.PageContent(sheet: Sheet, desk: Desk, link: PcLink, update: Update) = when (val page = sheet.page) {
    is Page.App -> AppPage(desk, link, page.id)
    Page.Archive -> ArchivePage(desk, link)
    is Page.AppMenu -> AppMenuPage(desk, link, page.id)
    is Page.Answer -> AnswerPage(desk)
    is Page.Past -> PastPage(desk, page.pid, page.qid)
    is Page.EditQuestion -> EditQuestionPage(desk, page.pid, page.qid)
    is Page.AddQuestions -> AddQuestionsPage(desk, page.pid)
    is Page.EditApp -> EditAppPage(desk, page.id)
    Page.NewApp -> NewAppPage(desk)
    is Page.Note -> NotePage(desk, link, page)
    Page.PickKind -> PickKindPage(desk)
    is Page.SpecCard -> SpecPage(desk, link, page.id)
    Page.Trash -> TrashPage(desk)
    Page.Find -> FindPage(desk)
    Page.Tools -> ToolsPage(desk, link)
    Page.Drive -> DrivePage(desk, link)
    Page.Update -> UpdatePage(update)
    Page.News -> NewsPage(update)
    Page.Appearance -> AppearancePage()
    is Page.Choose -> ChoosePage(desk, link, page.key)
    is Page.Look -> LookPage(link, page)
}

// ---------- 소재 ----------
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ColumnScope.NotePage(desk: Desk, link: PcLink, page: Page.Note) {
    val pages = LocalPages.current
    val sheet = LocalSheet.current
    val focus = LocalFocusManager.current
    fun now() = desk.shelf.materials.find { it.id == page.id }
    val start = remember { now() ?: Material.new(System.currentTimeMillis()).withId(page.id).takeIf { page.fresh } } ?: return Gone()
    val title = rememberTextFieldState(start.title)
    val notes = rememberParts(start.notes)
    val tags = rememberTextFieldState(start.tags.joinToString(" ") { "#$it" })
    val old = start.oldFields.map { (key, label, text) -> Triple(key, label, rememberParts(text)) }
    val typing = WindowInsets.isImeVisible
    OnEdit(title, tags, *(notes.states + old.flatMap { it.third.states }).toTypedArray()) {
        // 첫 글자를 쓰는 순간 서랍에 넣는다. 그 뒤로는 쓰는 대로 저장된다.
        val next = (now() ?: start).edit(title.text.toString(), notes.text, readTags(tags.text.toString()), System.currentTimeMillis(), old.associate { it.first to it.third.text })
        if (now() != null || !next.isBlank) desk.put(next)
    }
    DisposableEffect(Unit) { onDispose { now()?.let(desk::tidy) } }
    val body = remember { FocusRequester() }
    Grab {
        if (page.fresh) Txt("새 소재", hand(27.0), Modifier.semantics { heading() })
        else Paper(title, "제목", hand(27.0), Modifier.fillMaxWidth().semantics { heading() }, label = "제목", single = true)
    }
    // 종이의 빈 곳 어디를 눌러도 이어 쓸 수 있게, 쓰는 칸이 남은 자리를 모두 차지한다.
    if (old.isEmpty() && notes.plain) Paper(notes.states[0], "한 줄만 적어도 돼요", plain(17.0, 1.75), Modifier.weight(1f).fillMaxWidth().focusRequester(body), label = "소재 글", prose = true, padding = PaddingValues(horizontal = 26.dp))
    else Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 26.dp)) {
        PartsPaper(notes, link, "mat_${page.id}", "한 줄만 적어도 돼요", plain(17.0, 1.75), "소재 글", if (notes.plain) Modifier.heightIn(min = 120.dp).focusRequester(body) else Modifier)
        for ((_, label, state) in old) {
            Txt(label, hand(16.0), Modifier.padding(top = 14.dp, bottom = TitleInfoGap), color = Crayon.Blue)
            PartsPaper(state, link, "mat_${page.id}", "비어 있음", plain(16.0, 1.7), label)
        }
    }
    if (!typing || !page.fresh) Paper(tags, "#태그", plain(14.5, 1.4, 600), Modifier.fillMaxWidth(), label = "태그", single = true, padding = PaddingValues(horizontal = 26.dp, vertical = 8.dp))
    Acts {
        if (now() != null) Btn("버리기") { pages.toss { desk.toss(TrashKind.Material, page.id) } }
        else Btn("취소") { pages.close() }
        Btn(if (page.fresh) "저장" else "닫기", R.drawable.btn_blue) { focus.clearFocus(); pages.close() }
    }
    if (page.fresh) LaunchedEffect(Unit) { while (sheet.t.isRunning) delay(30); runCatching { body.requestFocus() } }
}

private fun readTags(text: String) = text.split(',', '，', '#').map(String::trim).filter(String::isNotEmpty).distinct()

// ---------- 스펙 ----------
@Composable
fun ColumnScope.PickKindPage(desk: Desk) {
    val pages = LocalPages.current
    val sheet = LocalSheet.current
    Grab { Txt("무엇을 적을까요?", hand(27.0), Modifier.semantics { heading() }) }
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 22.dp)) {
        for (row in SpecKind.entries.chunked(3)) Row(Modifier.fillMaxWidth()) {
            for (kind in row) Column(Modifier.weight(1f).press {
                val spec = Spec.new(kind, System.currentTimeMillis())
                desk.put(spec)
                pages.close(sheet); pages.open(Page.SpecCard(spec.id), it)
            }.padding(vertical = 12.dp), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
                Pic(kindArt(kind), Modifier.size(80.dp))
                Txt(kind.label, hand(17.0), align = TextAlign.Center, lines = 1)
            }
        }
    }
    Acts { Btn("취소") { pages.close() } }
}

@Composable
fun ColumnScope.SpecPage(desk: Desk, link: PcLink, id: String) {
    val pages = LocalPages.current
    val context = LocalContext.current
    fun now() = desk.shelf.specs.find { it.id == id }
    val spec = now() ?: return Gone()
    val kind = remember { spec.kind }
    val fields = kind.fields.associate { f -> f.key to rememberTextFieldState(spec[f.key]) }
    val notes = rememberTextFieldState(spec.notes)
    OnEdit(*fields.values.toTypedArray(), notes) {
        now()?.let { desk.put(it.edit(fields.mapValues { (_, s) -> s.text.toString() } + ("notes" to notes.text.toString()), System.currentTimeMillis())) }
    }
    DisposableEffect(Unit) { onDispose { now()?.let(desk::tidy) } }
    Grab {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Column(Modifier.weight(1f), Arrangement.spacedBy(TitleInfoGap)) {
                Txt(spec["name"].ifBlank { kind.label }, hand(27.0), Modifier.semantics { heading() }, lines = 2)
                if (spec["name"].isNotBlank()) Txt(kind.label, plain(14.0), color = Crayon.Soft)
            }
            Pic(kindArt(kind), Modifier.size(60.dp))
        }
    }
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 26.dp)) {
        for (f in kind.fields) {
            val state = fields.getValue(f.key)
            val text = state.text.toString()
            val forever = f.key == "expires" && spec.noExpiry
            Line(f.label, trailing = { if (text.isNotBlank() && !forever) CopyGlyph(text, "${f.label} 복사") }) {
                if (forever) Pick("만료 없음", f.label, Modifier.fillMaxWidth()) { desk.toast = Toast("PC에서 ‘만료 없음’으로 정한 스펙이에요. PC에서 바꿀 수 있어요.") }
                else if (f.type == FieldType.Text) Paper(state, f.hint, plain(16.0, 1.4, 600), Modifier.fillMaxWidth(), label = f.label, single = true)
                else Pick(text, f.label, Modifier.fillMaxWidth()) {
                    fun set(value: String) = state.edit { replace(0, length, value) }
                    context.pickDate(if (f.type == FieldType.Month && text.length == 7) "$text-01" else text, clear = { set("") }) { d: LocalDate ->
                        set(if (f.type == FieldType.Month) d.toString().take(7) else d.toString())
                    }
                }
            }
        }
        Txt("메모", hand(16.0), Modifier.padding(top = 14.dp, bottom = TitleInfoGap), color = Crayon.Blue)
        Paper(notes, kind.notes, plain(16.0, 1.6), Modifier.fillMaxWidth().heightIn(min = 80.dp), label = "메모")
        val files = link.files["spec_$id"].orEmpty()
        if (files.isNotEmpty()) {
            Txt("증빙 파일", hand(16.0), Modifier.padding(top = 14.dp, bottom = 4.dp), color = Crayon.Blue)
            for (file in files) FileRow(file.name, sizeOf(file.size)) { pages.open(Page.Look("spec_$id", file.name), it) }
        }
    }
    Acts {
        Btn("버리기") { if (now()?.isBlank != false) pages.close() else pages.toss { desk.toss(TrashKind.Spec, id) } }
        Btn("닫기", R.drawable.btn_blue) { pages.close() }
    }
}

// ---------- 휴지통 ----------
@Composable
fun ColumnScope.TrashPage(desk: Desk) {
    val pages = LocalPages.current
    Grab { Txt("휴지통", hand(29.0), Modifier.semantics { heading() }) }
    val trash = desk.shelf.trash
    if (trash.isEmpty()) Column(Modifier.weight(1f).fillMaxWidth(), Arrangement.Center, Alignment.CenterHorizontally) {
        Pic(R.drawable.bin_empty, Modifier.size(160.dp))
        Txt("버린 것이 없어요.", plain(16.0))
        Box(Modifier.height(60.dp))
    } else LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(horizontal = 26.dp)) {
        items(trash, key = { it.kind.name + it.key }) { item -> Junk(desk, item, Modifier.animateItem()) }
    }
    Acts { Btn("닫기", R.drawable.btn_blue) { pages.close() } }
}

@Composable
private fun Junk(desk: Desk, item: TrashItem, modifier: Modifier) {
    var sure by remember { mutableStateOf(false) }
    LaunchedEffect(sure) { if (sure) { delay(4000); sure = false } }
    val what = when (item.kind) { TrashKind.Project -> "지원서"; TrashKind.Material -> "소재"; TrashKind.Spec -> "스펙" }
    Column(modifier.fillMaxWidth().dashedLine().padding(vertical = 10.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Pic(R.drawable.ball, Modifier.size(46.dp))
            Column(Modifier.weight(1f), Arrangement.spacedBy(TitleInfoGap)) {
                Txt(item.name, hand(18.0), lines = 2)
                Txt(what, plain(14.0), color = Crayon.Soft)
            }
            Box(Modifier.size(90.dp, 44.dp).press { desk.restore(item) }.art(R.drawable.btn_yellow), Alignment.Center) { FitTxt("되돌리기", hand(16.0), color = Crayon.FixedInk) }
        }
        Row(Modifier.fillMaxWidth(), Arrangement.End) {
            Link(if (sure) "한 번 더 누르면 완전히 지워요" else "완전히 지우기", color = if (sure) Crayon.Over else Crayon.Soft) { if (sure) desk.purge(item) else sure = true }
        }
    }
}

// ---------- 찾기 ----------
@Composable
fun ColumnScope.FindPage(desk: Desk) {
    val pages = LocalPages.current
    val sheet = LocalSheet.current
    val word = rememberTextFieldState()
    val focus = remember { FocusRequester() }
    Grab { Txt("찾기", hand(29.0), Modifier.semantics { heading() }) }
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(54.dp).art(R.drawable.strip).padding(horizontal = 18.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Pic(R.drawable.search, Modifier.size(28.dp))
        Paper(word, "기억나는 말을 적어 보세요", plain(17.0, 1.4), Modifier.weight(1f).focusRequester(focus), single = true)
    }
    val query = word.text.toString()
    val hits = remember(query, desk.shelf) { desk.shelf.search(query) }
    LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(start = 26.dp, end = 26.dp, bottom = 20.dp)) {
        if (query.isNotBlank() && hits.isEmpty()) item { Txt("찾는 말이 든 글이 없어요.", plain(15.0), Modifier.padding(top = 20.dp)) }
        items(hits, key = { "${it.kind}/${it.id}/${it.questionId}" }) { hit ->
            Column(Modifier.fillMaxWidth().dashedLine().press {
                pages.open(when (hit.kind) { HitKind.Answer -> Page.Answer(hit.id, hit.questionId); HitKind.Material -> Page.Note(hit.id); HitKind.Spec -> Page.SpecCard(hit.id) }, it)
            }.padding(vertical = 13.dp)) {
                Txt(hit.title, hand(18.0, 1.3), lines = 2)
                if (hit.text.isNotBlank()) {
                    val snippet = marked(hit.text, query)
                    val belowTitle = Modifier.padding(top = TitleInfoGap)
                    if (hit.kind == HitKind.Spec) Txt(snippet, plain(14.5, 1.55), belowTitle, lines = 3)
                    else Prose(snippet, plain(14.5, 1.55), belowTitle, lines = 3)
                }
                val current = pages.answers.layout.active
                if (hit.kind == HitKind.Answer && current != null && current != Page.Answer(hit.id, hit.questionId)) {
                    Link("쓰던 글과 나란히 열기", enabled = !desk.receiving) {
                        pages.answers.open(Page.Answer(hit.id, hit.questionId), beside = true)
                        pages.open(current)
                    }
                }
            }
        }
    }
    Acts { Btn("닫기", R.drawable.btn_blue) { pages.close() } }
    LaunchedEffect(Unit) { while (sheet.t.isRunning) delay(30); runCatching { focus.requestFocus() } }
}

// ---------- 백업 ----------
@Composable
fun ColumnScope.ToolsPage(desk: Desk, link: PcLink) {
    val pages = LocalPages.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<Result<ImportResult>?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            result = runCatching {
                val copy = File.createTempFile("import-", ".zip", context.cacheDir)
                try {
                    withContext(Dispatchers.IO) { context.contentResolver.openInputStream(uri)!!.use { input -> copy.outputStream().use(input::copyTo) } }
                    link.importBackup(copy).getOrThrow()
                } finally { copy.delete() }
            }
            busy = false
        }
    }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) scope.launch { desk.toast = Toast(if (desk.exportBackup { context.contentResolver.openOutputStream(uri) }) "백업 파일을 만들었어요" else "백업 파일을 만들지 못했어요") }
    }
    Grab { Txt("백업", hand(29.0), Modifier.semantics { heading() }) }
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 26.dp), Arrangement.spacedBy(8.dp)) {
        Txt("파일로 남겨 두기", hand(20.0))
        Txt("지원서와 소재, 스펙은 물론 지난 글과 휴지통까지 한 파일에 담아요.", plain(15.0))
        StripButton("백업 파일 만들기", enabled = !busy, height = 62.dp) { save.launch("자소서랍 핸드폰 백업 ${LocalDate.now()}.zip") }
        Txt("백업에서 되살리기", hand(20.0), Modifier.padding(top = 14.dp))
        Txt("지금 핸드폰에 없는 글을 되살려요. 핸드폰에서 고친 글은 덮어쓰지 않아요.", plain(15.0))
        StripButton(if (busy) "되살리는 중이에요" else "백업 파일 고르기", enabled = !busy, height = 62.dp) { pick.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) }
        result?.fold({ r ->
            val parts = listOfNotNull(
                r.added.takeIf { it > 0 }?.let { "새로 넣은 것 ${it}개" },
                r.updated.takeIf { it > 0 }?.let { "고친 것 ${it}개" },
                r.removed.takeIf { it > 0 }?.let { "휴지통으로 옮긴 것 ${it}개" },
                r.restoredTrash.takeIf { it > 0 }?.let { "휴지통에 되살린 것 ${it}개" },
                r.restoredVersions.takeIf { it > 0 }?.let { "되살린 지원서 사본 ${it}개" },
            )
            Txt(if (parts.isEmpty() && r.conflicts.isEmpty()) "이미 모두 들어 있어요." else parts.joinToString(", "), plain(15.0, weight = 700), color = Crayon.Blue)
            if (link.linked && link.account == null) {
                Txt("PC 연동 기록도 되살렸어요. 이전에 쓰던 구글 계정을 고르면 기다리던 글을 이어서 보내요.", plain(15.0))
                StripButton("PC 연동 확인하기") { pages.open(Page.Drive, it) }
            }
            if (r.conflicts.isNotEmpty()) Txt("서로 다른 글은 핸드폰의 글을 그대로 두었어요. 백업에 있던 글은 답변의 ‘지난 글’이나 따로 만든 소재에 있어요.\n" +
                r.conflicts.joinToString("\n") { listOf(it.name, it.question).filter(String::isNotBlank).joinToString(" · ", "• ") }, plain(14.5))
        }, { Txt("되살리기를 마치지 못했어요.\n${it.message.orEmpty()}", plain(15.0, weight = 700), color = Crayon.Over) })
        if (desk.hasSamples) StripButton("예시 지우기", height = 62.dp) { desk.clearSamples() }
        else if (desk.shelf.projects.isNotEmpty()) Unit else StripButton("예시로 둘러보기", height = 62.dp) { desk.addSamples(); pages.close() }
        Txt("자소서랍 ${BuildConfig.VERSION_NAME} · 글꼴 히조이체, Pretendard (OFL)", plain(13.5), Modifier.padding(top = 14.dp, bottom = 10.dp), color = Crayon.Soft)
    }
    Acts { Btn("닫기", R.drawable.btn_blue) { pages.close() } }
}
