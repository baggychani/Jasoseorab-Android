package io.github.baggychani.jasoseorab.ui

import android.content.Context
import android.content.SharedPreferences
import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import io.github.baggychani.jasoseorab.Desk
import io.github.baggychani.jasoseorab.core.Project
import io.github.baggychani.jasoseorab.core.isSafeId
import io.github.baggychani.jasoseorab.core.parseJson
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/** 같은 문항 번호라도 지원서가 다르면 별개의 탭이다. 한 쌍을 만들어 두고 다른 글도 오갈 수 있다. */
internal data class AnswerLayout(
    val items: List<Page.Answer> = emptyList(),
    val active: Page.Answer? = null,
    val pair: List<Page.Answer> = emptyList(),
    val share: Float = .5f,
) {
    val split get() = active in pair
    val visible get() = if (split) pair else listOfNotNull(active)

    fun open(tab: Page.Answer, beside: Boolean = false): AnswerLayout {
        val all = if (tab in items) items else items + tab
        if (!beside || active == null || active == tab) return copy(items = all, active = tab)
        // 쓰던 쪽에 손대지 않고 반대편만 교체한다.
        val sides = if (split && active == pair[1]) listOf(tab, active) else listOf(active, tab)
        return copy(items = all, pair = sides)
    }

    /** 목록에서 고르면 보고 있던 반대편은 그대로 둔다. 새 탭으로 열 때는 기존 쌍을 잠시 접는다. */
    fun select(tab: Page.Answer): AnswerLayout {
        if (!split || tab in pair) return open(tab)
        val next = open(tab)
        return next.copy(pair = pair.map { if (it == active) tab else it })
    }

    fun drop(tab: Page.Answer, side: Int): AnswerLayout {
        if (tab !in items || active == null || side !in 0..1) return this
        if (split && tab in pair) return if (pair[side] == tab) this else copy(pair = pair.reversed())
        if (tab == active) return this
        val other = if (split) pair[1 - side] else active
        val sides = if (side == 0) listOf(tab, other) else listOf(other, tab)
        return copy(pair = sides, active = if (active in sides) active else tab)
    }

    fun remove(tab: Page.Answer): AnswerLayout {
        val i = items.indexOf(tab)
        if (i < 0) return this
        val left = items - tab
        val other = pair.firstOrNull { it != tab }
        val next = when {
            tab != active -> active
            tab in pair -> other
            else -> left.getOrNull(i) ?: left.lastOrNull()
        }
        return copy(items = left, active = next, pair = if (tab in pair) emptyList() else pair)
    }

    fun resize(value: Float) = copy(share = if (value.isFinite()) value.coerceIn(.3f, .7f) else .5f)
}

internal data class AnswerPosition(val start: Int, val end: Int, val scroll: Int)

/** 종이를 덮거나 앱을 꺼도 이 기기에서만 기억할 값. 회사 이름이나 본문은 복제하지 않는다. */
internal data class AnswerSession(
    val layout: AnswerLayout = AnswerLayout(),
    val positions: Map<Page.Answer, AnswerPosition> = emptyMap(),
    val writing: Boolean = false,
) {
    fun encode(): String = buildJsonObject {
        put("version", 1)
        put("writing", writing)
        put("active", layout.items.indexOf(layout.active))
        put("share", layout.share)
        putJsonArray("pair") { layout.pair.forEach { add(JsonPrimitive(layout.items.indexOf(it))) } }
        putJsonArray("tabs") {
            for (tab in layout.items) add(buildJsonObject {
                put("pid", tab.pid)
                put("qid", tab.qid)
                positions[tab]?.let { pos ->
                    put("start", pos.start)
                    put("end", pos.end)
                    put("scroll", pos.scroll)
                }
            })
        }
    }.toString()

    companion object {
        fun read(raw: String?, valid: (Page.Answer) -> Boolean): AnswerSession {
            if (raw.isNullOrBlank()) return AnswerSession()
            val json = runCatching { parseJson(raw) as? JsonObject }.getOrNull() ?: return AnswerSession()
            fun JsonObject.int(name: String) = (this[name] as? JsonPrimitive)?.intOrNull
            if (json.int("version") != 1) return AnswerSession()
            // 예전 순번을 먼저 연결한다. 사이의 문항 하나가 없어졌다고 양쪽 문항을 바꾸지 않는다.
            val slots = linkedMapOf<Int, Page.Answer>()
            val positions = mutableMapOf<Page.Answer, AnswerPosition>()
            val seen = hashSetOf<Page.Answer>()
            (json["tabs"] as? JsonArray)?.forEachIndexed { index, row ->
                if (row !is JsonObject) return@forEachIndexed
                fun id(key: String) = (row[key] as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf(::isSafeId)
                val tab = Page.Answer(id("pid") ?: return@forEachIndexed, id("qid") ?: return@forEachIndexed)
                if (!seen.add(tab) || !valid(tab)) return@forEachIndexed
                slots[index] = tab
                row.int("start")?.let { start ->
                    positions[tab] = AnswerPosition(start, row.int("end") ?: start, (row.int("scroll") ?: 0).coerceAtLeast(0))
                }
            }
            if (slots.isEmpty()) return AnswerSession()
            val current = json.int("active")
            val indices = (json["pair"] as? JsonArray)?.takeIf { it.size == 2 }
                ?.mapNotNull { (it as? JsonPrimitive)?.intOrNull }.orEmpty()
            val sides = indices.mapNotNull { slots[it] }.distinct()
            val active = slots[current] ?: sides.firstOrNull { current in indices } ?: slots.values.first()
            val layout = AnswerLayout(slots.values.toList(), active, sides.takeIf { it.size == 2 }.orEmpty())
                .resize((json["share"] as? JsonPrimitive)?.floatOrNull ?: .5f)
            return AnswerSession(layout, positions, (json["writing"] as? JsonPrimitive)?.booleanOrNull == true)
        }
    }
}

/** 한 탭에 편집기와 되돌리기 기록이 하나씩만 있다. 두 칸의 자리를 바꿔도 그대로 쓴다. */
internal class AnswerDraft(val tab: Page.Answer, content: String, pos: AnswerPosition?) {
    var field by mutableStateOf(TextFieldState(content, pos?.let {
        TextRange(it.start.coerceIn(0, content.length), it.end.coerceIn(0, content.length))
    } ?: TextRange(content.length)))
        private set
    val scroll = ScrollState(pos?.scroll ?: 0)
    private var saved = content

    // 입력칸에서 나올 때 안드로이드가 선택을 한 점으로 접기 전에 원래 범위를 기억한다.
    private var resting = field.selection
    var focused by mutableStateOf(false)
    fun track() { if (focused) resting = field.selection }

    fun position() = (if (focused) field.selection else resting).let { AnswerPosition(it.start, it.end, scroll.value) }

    // 직접 field.edit로 바꾸면 자판으로 쓴 글의 되돌리기 기록도 사라진다.
    // 복사 직전의 편집기를 함께 기억해 두고, 자판 입력을 다 되돌린 다음 복사도 되돌린다.
    private val beforeCopy = mutableStateListOf<TextFieldState>()
    private data class RedoCopy(val previous: String, val next: TextFieldState)
    private val afterCopy = mutableStateListOf<RedoCopy>()
    val canUndo get() = field.undoState.canUndo || beforeCopy.isNotEmpty()
    val canRedo get() = field.undoState.canRedo || afterCopy.lastOrNull()?.previous == field.text.toString()

    fun insertCopy(words: String) {
        val body = field.text.toString()
        val position = position()
        // 맞은편에서도 글을 선택했었다면 그 뒤에 넣는다. 선택한 글을 덮어쓰지 않는다.
        val at = maxOf(position.start, position.end).coerceIn(0, body.length)
        beforeCopy += field
        if (beforeCopy.size > 10) beforeCopy.removeAt(0)
        afterCopy.clear()
        field = TextFieldState(body.substring(0, at) + words + body.substring(at), TextRange(at + words.length))
        resting = field.selection
    }

    fun undo(desk: Desk) {
        if (field.undoState.canUndo) field.undoState.undo()
        else if (beforeCopy.isNotEmpty()) {
            afterCopy.add(RedoCopy(beforeCopy.last().text.toString(), field))
            field = beforeCopy.removeAt(beforeCopy.lastIndex)
        }
        resting = field.selection
        flush(desk)
    }

    fun redo(desk: Desk) {
        if (field.undoState.canRedo) field.undoState.redo()
        else if (canRedo) {
            beforeCopy.add(field)
            field = afterCopy.removeAt(afterCopy.lastIndex).next
        }
        resting = field.selection
        flush(desk)
    }

    fun flush(desk: Desk) {
        val text = field.text.toString()
        if (text == saved) return
        if (afterCopy.isNotEmpty() && !canRedo) {
            // 복사를 되돌린 뒤 새로 쓴 글 위로 예전 복사본을 덮지 않는다.
            afterCopy.clear()
        }
        // 지원서 전체를 예전 값으로 덮지 않고 항상 지금 보고 있는 문항만 바꾼다.
        desk.write(tab.pid, tab.qid, text)
        saved = text
    }

    fun take(text: String) {
        beforeCopy.clear()
        afterCopy.clear()
        if (field.text.toString() != text) field.edit { replace(0, length, text) }
        resting = field.selection
        saved = text
    }
}

internal class AnswerTabs(val desk: Desk, private val prefs: SharedPreferences, pages: Pages) {
    private fun exists(tab: Page.Answer) = desk.project(tab.pid)?.question(tab.qid) != null
    private val session = AnswerSession.read(prefs.getString("session", null), ::exists)
    var layout by mutableStateOf(session.layout)
        private set
    private val positions = session.positions.toMutableMap()
    private val drafts = mutableMapOf<Page.Answer, AnswerDraft>()
    var sheet by mutableStateOf<Sheet?>(null)
        private set

    init {
        // 안드로이드가 펼쳐 둔 답변 종이를 복원할 때만 마지막 탭으로 맞춘다.
        // 새로 시작하면 종이를 꺼내지 않는다. 홈에서 ‘이어서 쓰기’를 누를 때 같은 배치를 쓴다.
        val active = layout.active
        if (session.writing && active != null) {
            val index = pages.stack.indexOfLast { it.page is Page.Answer }
            if (index >= 0) pages.stack[index] = Sheet(active, null, shown = true)
        }
    }

    fun show(next: Sheet?) {
        if (next === sheet) return
        flush()
        positions.putAll(drafts.mapValues { it.value.position() })
        // 종이가 닫힌 사이에 PC의 글이 바뀔 수 있다. 재진입 때에는 늘 저장소에서 새로 연다.
        drafts.clear()
        sheet = next
        (next?.page as? Page.Answer)?.takeIf(::exists)?.let { layout = layout.open(it) }
        save()
    }

    fun editor(tab: Page.Answer): AnswerDraft? {
        val question = desk.project(tab.pid)?.question(tab.qid) ?: return null
        return drafts.getOrPut(tab) { AnswerDraft(tab, question.content, positions[tab]) }
    }

    fun flush() = drafts.values.forEach { it.flush(desk) }

    fun open(tab: Page.Answer, beside: Boolean = false) {
        if (!exists(tab)) return
        flush()
        layout = layout.open(tab, beside)
        save()
    }

    fun select(tab: Page.Answer) {
        if (!exists(tab)) return
        flush()
        layout = layout.select(tab)
        save()
    }

    fun close(tab: Page.Answer) {
        drafts.remove(tab)?.flush(desk)
        positions.remove(tab)
        layout = layout.remove(tab)
        save()
    }

    fun drop(tab: Page.Answer, side: Int) { flush(); layout = layout.drop(tab, side); save() }
    fun swap() { layout = layout.copy(pair = layout.pair.reversed()); save() }
    fun join() { layout = layout.copy(pair = emptyList()); save() }
    fun resize(value: Float) { layout = layout.resize(value) }
    fun step(delta: Int) {
        val all = layout.items
        if (all.isNotEmpty()) open(all[Math.floorMod(all.indexOf(layout.active) + delta, all.size)])
    }

    fun missing() = layout.items.filterNot(::exists)
    fun snapshot() = AnswerSession(layout, positions + drafts.mapValues { it.value.position() }, sheet?.leaving == false)

    fun save() {
        val snapshot = snapshot()
        prefs.edit { if (snapshot.layout.items.isEmpty()) remove("session") else putString("session", snapshot.encode()) }
    }
}

@Composable
internal fun RestoreAnswers(desk: Desk, pages: Pages) {
    val context = LocalContext.current
    val tabs = remember(pages) { AnswerTabs(desk, context.getSharedPreferences("answers", Context.MODE_PRIVATE), pages) }
    pages.answers = tabs
    val sheet = pages.stack.lastOrNull { it.page is Page.Answer }
    LaunchedEffect(sheet) { tabs.show(sheet) }
    LaunchedEffect(sheet?.leaving) { if (sheet?.leaving == true) { tabs.flush(); tabs.save() } }
    LaunchedEffect(tabs) { snapshotFlow { tabs.missing() }.collect { gone -> gone.forEach(tabs::close) } }
    // 전체 화면인 답변 종이에서만 가로로 돌릴 수 있다. 덮으면 서랍장은 세로로 돌아온다.
    val activity = LocalActivity.current as? ComponentActivity
    if (sheet != null && activity != null) DisposableEffect(activity) {
        val before = activity.requestedOrientation
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_USER
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                tabs.flush()
                tabs.save()
            }
        }
        activity.lifecycle.addObserver(observer)
        onDispose {
            activity.lifecycle.removeObserver(observer)
            activity.requestedOrientation = before
        }
    }
}

/** 지원서 서랍에 남겨 둔 글. 눌러야 종이를 다시 펼친다. */
@Composable
internal fun ResumeAnswers(enabled: Boolean) {
    val pages = LocalPages.current
    val tabs = pages.answers
    val active = tabs.layout.active ?: return
    val p = tabs.desk.project(active.pid) ?: return
    val n = p.questions.indexOfFirst { it.id == active.qid } + 1
    if (n == 0) return
    val hint = listOfNotNull("보관 중".takeIf { p.isArchived }, "${p.name} · ${n}번").joinToString(" · ")
    StripButton("이어서 쓰기", Modifier.padding(bottom = 10.dp), enabled, 68.dp, hint) { pages.open(active, it) }
}

/** 자판이 올라오거나 편집 칸을 옮길 때도 문항별 커서와 스크롤을 남긴다. */
@Composable
internal fun WatchAnswer(tabs: AnswerTabs, draft: AnswerDraft) {
    OnEdit(draft.field) { draft.flush(tabs.desk) }
    LaunchedEffect(draft) {
        snapshotFlow { draft.position() to tabs.layout.share }
            .collectLatest { draft.track(); delay(350); tabs.save() }
    }
}

private val NUMBER = Regex("[0-9]+번")
internal fun List<Project>.matchingAnswers(query: String): List<Page.Answer> {
    val words = query.trim().lowercase().split(Regex("\\s+")).filter(String::isNotEmpty)
    return flatMap { p ->
        p.questions.mapIndexedNotNull { i, q ->
            val all = listOfNotNull(p.name, p.role, p.year?.toString(), q.title, q.prompt, q.content).joinToString("\n").lowercase()
            if (words.all { if (NUMBER.matches(it)) it == "${i + 1}번" else it in all }) Page.Answer(p.id, q.id) else null
        }
    }
}
