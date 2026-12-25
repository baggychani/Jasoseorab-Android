package io.github.baggychani.jasoseorab.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.util.Locale

// 핸드폰에서 고친 글을 PC판에 전하는 쪽지. 핸드폰은 PC의 파일을 고치지 않고, 고친 만큼만 새 쪽지로 남긴다.
// PC판이 쪽지를 읽어 원본에 합친다. 한 번 쓴 쪽지는 다시 고치지 않는다.

/** 쪽지를 주고받는 PC 폴더와 이 핸드폰의 번호 */
data class Connection(val folderId: String, val device: String)

/**
 * PC판이 쪽지를 어떻게 처리했는지. PC판의 history/phone-notes에 한 줄씩 적혀 있다.
 * - Applied: 모두 반영했다.
 * - Kept: keep의 칸은 PC의 글과 달라서 바꾸지 않았고, PC에서 고르기를 기다린다.
 * - Chosen: PC에서 골랐다. 지금 PC의 글이 최종이다.
 */
internal data class Handled(val result: Result, val keep: Set<String> = emptySet(), val at: Long = 0) { enum class Result { Applied, Kept, Chosen } }

/** 같은 쪽지가 여러 번 나오면 마지막 줄이 맞다. 읽을 수 없는 줄과 모르는 결과는 아직 처리하지 않은 것으로 본다. */
internal fun readHandled(lines: List<String>): Map<String, Handled> {
    val out = LinkedHashMap<String, Handled>()
    for (line in lines) {
        val json = runCatching { parseJson(line) }.getOrNull() as? JsonObject ?: continue
        val result = Handled.Result.entries.find { it.name.lowercase(Locale.ROOT) == json.text("result") } ?: continue
        // PC에서 넣은 뒤에 되돌린 글은 예전 글이 맞으므로, 올라왔는지 견주어 보지 않게 시각을 비운다.
        out[json.text("id")] = Handled(result, json.texts("keep").toSet(), if (json.texts("undone").isEmpty()) json.number("t") else 0)
    }
    return out
}

@JvmInline
value class Note(val json: JsonObject) {
    val id get() = json.text("id")
    val at get() = json.number("at")
    val kind get() = json.text("kind")
    val base get() = json["base"] ?: JsonNull
    val next get() = json["next"] ?: JsonNull
    /** 칸 이름으로 본 앞뒤 모습 */
    internal val before get() = if (kind == "question.content") mapOf("content" to base) else (base as? JsonObject).orEmpty()
    internal val after get() = if (kind == "question.content") mapOf("content" to next) else (next as? JsonObject).orEmpty()
    /** 시각 순서로 줄을 세울 수 있고 서로 겹치지 않는 이름 */
    val fileName get() = "note-%013d-%s.json".format(Locale.ROOT, at, id)
}

/** 쪽지에 적을 고친 내용 하나. ids는 어느 글인지 가리키는 칸이다. */
internal class Change(val kind: String, val ids: List<Pair<String, String>>, val base: JsonElement, val next: JsonElement)

// PC판이 쪽지로 받는 칸. 첨삭 위치처럼 PC판이 스스로 맞추는 칸과 저장 시각은 적지 않는다.
private val SPEC_FIELDS = listOf("kind", "name", "language", "grade", "major2", "minor", "score", "issuer", "number", "date", "end", "expires", "hours", "notes", "notesRich")
private val FIELDS = mapOf(
    PROJECT to listOf("name", "role", "deadline", "url", "memo", "memoRich", "status", "pinned", "defaultLimit"),
    "question" to listOf("title", "prompt", "memo", "memoRich", "limit", "materialIds"),
    "material" to listOf("title", "period", "role", "tags", "situation", "situationRich", "action", "actionRich", "result", "resultRich", "lesson", "lessonRich", "notes", "notesRich"),
    "spec" to SPEC_FIELDS,
)
// 글과 서식은 짝이라 하나만 바뀌어도 함께 적는다.
private val PAIRS = listOf("memo", "notes", "situation", "action", "result", "lesson").map { it to it + "Rich" }

/** 바뀐 칸만 담은 앞뒤 모습. 없는 칸은 null로 적는다. */
private fun changedFields(type: String, told: JsonObject, mine: JsonObject): Pair<JsonObject, JsonObject>? {
    fun JsonObject.at(key: String) = this[key] ?: JsonNull
    val fields = FIELDS.getValue(type)
    val changed = fields.filterTo(LinkedHashSet()) { told.at(it) != mine.at(it) }
    if (changed.isEmpty()) return null
    for ((text, rich) in PAIRS) if (text in fields && (text in changed || rich in changed)) { changed += text; changed += rich }
    return JsonObject(changed.associateWith(told::at)) to JsonObject(changed.associateWith(mine::at))
}

/** PC에 이미 알린 모습(told)에서 지금 모습(mine)까지 고친 내용. 핸드폰에서 지운 것은 적지 않는다. */
internal fun changes(type: String, told: JsonObject?, mine: JsonObject): List<Change> {
    val id = mine.text("id")
    val ids = listOf((if (type == PROJECT) "projectId" else "itemId") to id)
    if (told == null) return listOf(Change("$type.create", ids, JsonNull, mine))
    val out = mutableListOf<Change>()
    changedFields(type, told, mine)?.let { (base, next) -> out += Change("$type.update", ids, base, next) }
    if (type != PROJECT) return out
    val known = told.objects("questions").associateBy { it.text("id") }
    for (q in mine.objects("questions")) {
        val where = ids + ("questionId" to q.text("id"))
        val before = known[q.text("id")]
        if (before == null) { out += Change("question.create", where, JsonNull, q); continue }
        if (before.text("content") != q.text("content")) out += Change("question.content", where, json(before.text("content")), json(q.text("content")))
        changedFields("question", before, q)?.let { (base, next) -> out += Change("question.update", where, base, next) }
    }
    return out
}

/** PC판이 이 쪽지를 처리했을 때 핸드폰이 기준으로 삼을 모습. wants에 든 칸만 따라간다. */
internal fun JsonObject?.after(note: Note, wants: (String) -> Boolean = { true }): JsonObject? {
    val next = note.next
    val qid = note.json.text("questionId")
    fun JsonObject.fill(from: JsonObject) = JsonObject(LinkedHashMap(this).apply { for ((k, v) in from) if (wants(k)) { if (v is JsonNull) remove(k) else put(k, v) } })
    fun JsonObject.question(change: (JsonObject) -> JsonObject) = with("questions" to objects("questions").map { if (it.text("id") == qid) change(it) else it })
    return when (note.kind) {
        "project.create", "material.create", "spec.create" -> next as JsonObject
        "question.create" -> this?.let { p -> if (p.objects("questions").any { it.text("id") == qid }) p.question { next as JsonObject } else p.with("questions" to p.objects("questions") + (next as JsonObject)) }
        "question.content" -> if (wants("content")) this?.question { Question(it).write((next as JsonPrimitive).content, note.at).json } else this
        "question.update" -> this?.question { it.fill(next as JsonObject) }
        else -> this?.fill(next as JsonObject)
    }
}

internal const val PROJECT = "project"

/** 글 하나(지원서, 소재, 스펙)를 두고 PC와 어디까지 주고받았는지. 한 파일로 저장해서 쪽지와 기준이 어긋나지 않는다. */
internal data class Link(
    /** PC에 이미 알린 모습. 다음 쪽지의 base가 된다. */
    val told: JsonObject?,
    /** PC판이 아직 끝내지 않은 쪽지 */
    val notes: List<Note> = emptyList(),
    val sent: Set<String> = emptySet(),
    /** PC에서 고르기를 기다리는 쪽지와 그 칸 */
    val choosing: Map<String, Set<String>> = emptyMap(),
) {
    fun toJson() = obj("told" to told, "notes" to notes.map { it.json }, "sent" to sent.toList(), "choosing" to JsonObject(choosing.mapValues { json(it.value.toList()) }))

    /**
     * PC판이 넣었다고 적었지만 정작 그 글은 아직 드라이브에 올라오지 않은 쪽지. 드라이브는 파일을 하나씩 따로 올린다.
     * 처리 결과만 먼저 믿으면 핸드폰의 글이 잠깐 고치기 전 글로 돌아가 보이므로, 글이 올라올 때까지 처리하지 않은 것으로 본다.
     */
    fun early(theirs: JsonObject, handled: Map<String, Handled>, now: Long): Set<String> {
        fun Note.where() = json.text("questionId")
        return notes.filterIndexed { i, note ->
            val h = handled[note.id] ?: return@filterIndexed false
            if (h.result == Handled.Result.Chosen || now - h.at > 86_400_000 || theirs.number("updatedAt") > h.at) return@filterIndexed false
            val there = if (note.where().isEmpty()) theirs else theirs.objects("questions").find { it.text("id") == note.where() } ?: return@filterIndexed h.result == Handled.Result.Applied
            note.after.any { (key, next) ->
                val v = there[key] ?: JsonNull
                key !in h.keep && v != next && (note.before[key] == v || notes.take(i).any { it.where() == note.where() && (it.before[key] == v || it.after[key] == v) })
            }
        }.mapTo(HashSet()) { it.id }
    }

    /** PC판의 처리 결과를 기준(base)에 한 번씩만 반영하고, 끝난 쪽지를 뺀다. */
    fun settle(raw: JsonObject?, handled: Map<String, Handled>): Pair<JsonObject?, Link> {
        var base = raw
        val left = mutableListOf<Note>()
        val waiting = LinkedHashMap<String, Set<String>>()
        for (note in notes) {
            val h = handled[note.id]
            val before = choosing[note.id]
            if (h == null) { left += note; before?.let { waiting[note.id] = it }; continue }
            val create = note.kind.endsWith(".create")
            if (h.result == Handled.Result.Kept) {
                left += note; waiting[note.id] = before ?: h.keep
                if (before == null && !create) base = base.after(note) { it !in h.keep }
            } else base = base.after(note) { before == null || create || it in before }
        }
        val ids = left.mapTo(HashSet()) { it.id }
        return base to copy(notes = left, sent = sent.filterTo(LinkedHashSet()) { it in ids }, choosing = waiting)
    }

    /** PC가 아직 끝내지 않은 칸. 여기는 핸드폰의 글을 그대로 두고, 나머지는 모두 PC의 글을 따른다. question이 비어 있으면 지원서나 소재의 칸이다. */
    fun holds(question: String, key: String) = notes.any { note ->
        val fields = when (note.kind) {
            "project.create" -> if (question.isEmpty()) note.next as JsonObject else (note.next as JsonObject).objects("questions").find { it.text("id") == question } ?: return@any false
            else -> { if (note.json.text("questionId") != question) return@any false; note.after }
        }
        key in fields && (note.kind.endsWith(".create") || choosing[note.id]?.contains(key) ?: true)
    }

    fun holds(question: String) = notes.any { note -> note.json.text("questionId") == question || (note.kind == "project.create" && (note.next as JsonObject).objects("questions").any { it.text("id") == question }) }

    /** 고친 내용을 쪽지로 덧붙인다. 앞의 쪽지 번호를 적어, PC판이 순서대로 합치게 한다. */
    fun add(changes: List<Change>, mine: JsonObject, to: Connection, now: Long): Link {
        val all = notes.toMutableList()
        for (c in changes) all += Note(obj(
            "app" to "Jasoseorab", "version" to 1, "folderId" to to.folderId, "id" to newId() + newId(), "device" to to.device,
            "after" to all.lastOrNull()?.id, "at" to maxOf(now, (all.lastOrNull()?.at ?: 0) + 1), "kind" to c.kind,
            *c.ids.toTypedArray(), "base" to c.base, "next" to c.next,
        ))
        return copy(told = mine, notes = all)
    }

    companion object {
        fun from(json: JsonObject) = Link(json["told"] as? JsonObject, json.objects("notes").map(::Note), json.texts("sent").toSet(),
            (json["choosing"] as? JsonObject).orEmpty().mapValues { (_, v) -> (v as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.content }.toSet() })
    }
}
