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
 * - Chosen: 골랐거나 넣지 않기로 했다. 지금 PC의 글이 최종이다. 핸드폰에서 버린 글이라면 PC에서 그 뒤에 고쳐 남겨 둔 것이다.
 */
internal data class Handled(
    val result: Result, val keep: Set<String> = emptySet(), val at: Long = 0,
    /** 넣지 않은 까닭 */ val reason: String = "",
    /** 핸드폰에서 버린 글을 PC의 휴지통에서 되살렸다. */ val undone: Boolean = false,
    /** 문항을 뺀 뒤 지원서의 저장 시각. 이보다 앞선 지원서는 아직 덜 올라온 것이다. */ val saved: Long = 0,
    val mark: JsonObject? = null,
    val markRevision: Long? = null,
    val existed: Boolean = false,
    val questions: Map<String, String> = emptyMap(),
) { enum class Result { Applied, Kept, Chosen } }

/** 같은 쪽지가 여러 번 나오면 마지막 줄이 맞다. 읽을 수 없는 줄과 모르는 결과는 아직 처리하지 않은 것으로 본다. */
internal fun readHandled(lines: List<String>): Map<String, Handled> {
    val out = LinkedHashMap<String, Handled>()
    for (line in lines) {
        val json = runCatching { parseJson(line) }.getOrNull() as? JsonObject ?: continue
        val result = Handled.Result.entries.find { it.name.lowercase(Locale.ROOT) == json.text("result") } ?: continue
        // PC에서 넣은 뒤에 되돌린 글은 예전 글이 맞으므로, 올라왔는지 견주어 보지 않게 시각을 비운다.
        val undone = json.texts("undone").isNotEmpty()
        out[json.text("id")] = Handled(result, json.texts("keep").toSet(), if (undone) 0 else json.number("t"),
            json.text("reason"), undone, json.number("saved"), json["mark"] as? JsonObject,
            json["markRevision"]?.let { json.number("markRevision") }, json.flag("existed"),
            json.objects("questions").associate { it.text("questionId") to it.text("id") })
    }
    return out
}

@JvmInline
value class Note(val json: JsonObject) {
    val id get() = json.text("id")
    val folderId get() = json.text("folderId")
    val at get() = json.number("at")
    val kind get() = json.text("kind")
    internal val archiveOnly get() = kind == "project.update" && "archivedAt" in after
    internal val child get() = kind == "question.create" && id.startsWith("child-")
    val base get() = json["base"] ?: JsonNull
    val next get() = json["next"] ?: JsonNull
    internal val what get() = kind.substringAfter('.')
    internal val question get() = json.text("questionId")
    /** 고른 칸. 고르기 쪽지에만 있다. */
    internal val field get() = json.text("field")
    internal val usesPhone get() = json.text("use") == "phone"
    /** 칸 이름으로 본 앞뒤 모습. 버리기와 되돌리기, PC 글로 고르기는 핸드폰의 글을 바꿔 달라는 것이 아니라 비어 있다. */
    internal val before get() = when (what) {
        "content" -> mapOf("content" to base)
        "choose" -> if (usesPhone) mapOf(field to base) else emptyMap()
        "trash", "restore" -> emptyMap()
        else -> (base as? JsonObject).orEmpty()
    }
    internal val after get() = when (what) {
        "content" -> mapOf("content" to next)
        "choose" -> if (usesPhone) mapOf(field to next) + ((json["rich"] as? JsonObject)?.let { mapOf(field + "Rich" to it) }.orEmpty()) else emptyMap()
        "trash", "restore" -> emptyMap()
        else -> (next as? JsonObject).orEmpty()
    }
    /** 시각 순서로 줄을 세울 수 있고 서로 겹치지 않는 이름 */
    val fileName get() = "note-%013d-%s.json".format(Locale.ROOT, at, id)
}

/** 쪽지에 적을 고친 내용 하나. ids는 어느 글인지 가리키는 칸이다. */
internal class Change(val kind: String, val ids: List<Pair<String, String>>, val base: JsonElement, val next: JsonElement, val more: List<Pair<String, Any?>> = emptyList())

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

internal fun idsOf(type: String, id: String) = listOf((if (type == PROJECT) "projectId" else "itemId") to id)

/** PC에 이미 알린 모습(told)에서 지금 모습(mine)까지 고친 내용. 없어진 문항은 버린 것인지 알 수 없으므로 적지 않는다([Link.dropped]). */
internal fun changes(type: String, told: JsonObject?, mine: JsonObject): List<Change> {
    val id = mine.text("id")
    val ids = idsOf(type, id)
    if (told == null) return listOf(Change("$type.create", ids, JsonNull, mine))
    val out = mutableListOf<Change>()
    changedFields(type, told, mine)?.let { (base, next) -> out += Change("$type.update", ids, base, next) }
    if (type != PROJECT) return out
    // 구버전 PC도 직무와 답변을 받을 수 있게, 보관만 별도 쪽지에 넣는다.
    val was = told["archivedAt"] ?: JsonNull
    val at = mine["archivedAt"] ?: JsonNull
    if (at != was) out += Change("project.update", ids, obj("archivedAt" to was), obj("archivedAt" to at))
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
    val qid = note.question
    fun JsonObject.fill(from: JsonObject) = JsonObject(LinkedHashMap(this).apply { for ((k, v) in from) if (wants(k)) { if (v is JsonNull) remove(k) else put(k, v) } })
    fun JsonObject.question(change: (JsonObject) -> JsonObject) = with("questions" to objects("questions").map { if (it.text("id") == qid) change(it) else it })
    return when (note.kind) {
        "project.create", "material.create", "spec.create" -> next as JsonObject
        "question.create" -> this?.let { p -> if (p.objects("questions").any { it.text("id") == qid }) p.question { next as JsonObject } else p.with("questions" to p.objects("questions") + (next as JsonObject)) }
        "question.content" -> if (wants("content")) this?.question { Question(it).write((next as JsonPrimitive).content, note.at).json } else this
        "question.update" -> this?.question { it.fill(next as JsonObject) }
        "question.trash" -> this?.let { p -> p.with("questions" to p.objects("questions").filterNot { it.text("id") == qid }) }
        "question.choose" -> if (note.field == "content" && note.usesPhone) this?.question { Question(it).write((next as JsonPrimitive).content, note.at).json } else this?.question { it.fill(JsonObject(note.after)) }
        "project.choose", "material.choose", "spec.choose" -> this?.fill(JsonObject(note.after))
        "project.trash", "material.trash", "spec.trash" -> this
        "project.restore", "material.restore", "spec.restore" -> this ?: next as JsonObject
        else -> this?.fill(next as JsonObject)
    }
}

internal const val PROJECT = "project"
/** 핸드폰에서 버렸지만 PC에는 아직 알리지 않았다. */
internal const val HERE = "here"
/** PC에서 버려서 핸드폰에서도 치웠다. */
internal const val THERE = "pc"

/** 글 하나(지원서, 소재, 스펙)를 두고 PC와 어디까지 주고받았는지. 한 파일로 저장해서 쪽지와 기준이 어긋나지 않는다. */
internal data class Link(
    /** PC에 이미 알린 모습. 다음 쪽지의 base가 된다. */
    val told: JsonObject?,
    /** PC판이 아직 끝내지 않은 쪽지 */
    val notes: List<Note> = emptyList(),
    val sent: Set<String> = emptySet(),
    /** PC에서 고르기를 기다리는 쪽지와 그 칸 */
    val choosing: Map<String, Set<String>> = emptyMap(),
    /** 고르기를 기다리는 까닭 */
    val why: Map<String, String> = emptyMap(),
    /** 핸드폰에 이 글이 없는 까닭. [HERE], [THERE], 또는 버렸다고 알린 쪽지의 번호. 비어 있으면 버리지 않았다. */
    val gone: String = "",
    /** 버렸다가 되돌렸다고 알린 쪽지의 번호. PC에 다시 나타날 때까지는 PC에 없어도 치우지 않는다. */
    val back: String = "",
    /** 핸드폰에서 뺀 문항과, 뺐다고 알린 쪽지의 번호([HERE]면 아직 알리지 않았다) */
    val dropped: Map<String, String> = emptyMap(),
    /** 핸드폰에는 있지만 PC에서는 통째로 지웠다. */
    val missing: Boolean = false,
    /** 다른 휴지통을 합치기 전 이 핸드폰에서 버린 글의 열쇠. 빈 문자열이면 이미 완전히 지운 글이다. */
    val trashKey: String? = null,
) {
    fun toJson() = obj("told" to told, "notes" to notes.map { it.json }, "sent" to sent.toList(), "choosing" to JsonObject(choosing.mapValues { json(it.value.toList()) }),
        "why" to words(why), "gone" to gone, "back" to back, "dropped" to words(dropped), "missing" to missing, "trashKey" to trashKey)
    private fun words(map: Map<String, String>) = JsonObject(map.mapValues { json(it.value) })

    /** 다른 폴더에서 같은 번호의 지원서를 만났다. PC가 이미 처리한 각 문항의 결과를 따로 고를 수 있게 한다.
     * 이 번호는 PC가 만들었으므로 전송 목록에는 넣지 않는다. */
    fun withQuestionResults(handled: Map<String, Handled>): Link {
        if (notes.none { it.kind == "project.create" && it.id !in choosing && !handled[it.id]?.questions.isNullOrEmpty() }) return this
        val sentIds = sent.toMutableSet()
        val expanded = buildList {
            for (n in notes) {
                add(n)
                if (n.kind != "project.create" || n.id in choosing) continue
                val childIds = handled[n.id]?.questions ?: continue
                for (q in (n.next as? JsonObject)?.objects("questions").orEmpty()) {
                    val id = childIds[q.text("id")] ?: continue
                    if (!isSafeId(id) || !id.startsWith("child-") || !sentIds.add(id)) continue
                    add(Note(n.json.with("kind" to "question.create", "id" to id, "questionId" to q.text("id"),
                        "next" to q, "after" to n.id)))
                }
            }
        }
        return copy(notes = expanded, sent = sentIds)
    }

    /** 핸드폰에서 버린 글이 PC에 아직 보인다. 참이면 PC가 옮기기를 기다리며 숨겨 둔다. 거짓이면 PC에서 남겨 두었거나 되살린 것이다. */
    fun hides(theirs: JsonObject, handled: Map<String, Handled>, now: Long): Boolean = when (gone) {
        "", THERE -> false
        HERE -> true
        else -> handled[gone]?.let { it.result == Handled.Result.Applied && !it.undone && theirs.number("updatedAt") <= it.at && now - it.at < DAY } ?: true
    }

    /** 핸드폰에서 뺀 문항이 PC에 아직 보인다. 뺀 적이 없으면 null이다. */
    fun hides(question: String, theirs: JsonObject, handled: Map<String, Handled>): Boolean? = when (val mark = dropped[question]) {
        null -> null
        HERE -> true
        else -> handled[mark]?.let { it.result == Handled.Result.Applied && theirs.number("updatedAt") < it.saved } ?: true
    }

    /** PC에서 통째로 지웠다. */
    fun lostThere() = copy(missing = true, why = choosing.mapValues { "gone" })

    /** PC의 글을 다 합쳤다. 더 기억하지 않아도 되는 표시를 지운다. */
    fun merged(theirs: JsonObject, handled: Map<String, Handled>): Link {
        val there = theirs.objects("questions").mapTo(HashSet()) { it.text("id") }
        // PC에서 지웠던 글이 되살아났으면 두 글을 견주어 고르고, 고르기 전에 지웠으면 살릴지 묻는다.
        val reasons = why.mapValues { (id, why) ->
            val here = notes.find { it.id == id }?.question.let { it.isNullOrEmpty() || it in there }
            if (!here) "gone" else if (why == "gone") "both" else why
        }
        return copy(gone = "", missing = false, why = reasons, back = back.takeUnless { it in handled }.orEmpty(),
            dropped = dropped.filter { (id, mark) -> if (id in there) hides(id, theirs, handled) == true else mark != HERE && mark !in handled })
    }

    /**
     * PC판이 넣었다고 적었지만 정작 그 글은 아직 드라이브에 올라오지 않은 쪽지. 드라이브는 파일을 하나씩 따로 올린다.
     * 처리 결과만 먼저 믿으면 핸드폰의 글이 잠깐 고치기 전 글로 돌아가 보이므로, 글이 올라올 때까지 처리하지 않은 것으로 본다.
     */
    fun early(theirs: JsonObject, handled: Map<String, Handled>, now: Long): Set<String> {
        return notes.filterIndexed { i, note ->
            val h = handled[note.id] ?: return@filterIndexed false
            if (h.existed || note.what == "trash" || (note.what == "choose" && !note.usesPhone)) return@filterIndexed false
            if (h.result == Handled.Result.Chosen || now - h.at > DAY || theirs.number("updatedAt") > h.at) return@filterIndexed false
            val there = if (note.question.isEmpty()) theirs else theirs.objects("questions").find { it.text("id") == note.question } ?: return@filterIndexed h.result == Handled.Result.Applied
            note.after.any { (key, next) ->
                val v = there[key] ?: JsonNull
                key !in h.keep && v != next && (note.before[key] == v || notes.take(i).any { it.question == note.question && (it.before[key] == v || it.after[key] == v) })
            }
        }.mapTo(HashSet()) { it.id }
    }

    /** PC판의 처리 결과를 기준(base)에 한 번씩만 반영하고, 끝난 쪽지를 뺀다. */
    fun settle(raw: JsonObject?, handled: Map<String, Handled>): Pair<JsonObject?, Link> {
        var base = raw
        val left = mutableListOf<Note>()
        val waiting = LinkedHashMap<String, Set<String>>()
        val reasons = LinkedHashMap<String, String>()
        for (note in notes) {
            val h = handled[note.id]
            val before = choosing[note.id]
            if (h == null) { left += note; before?.let { waiting[note.id] = it; reasons[note.id] = why[note.id].orEmpty() }; continue }
            if (note.what in SETTLED) { if (h.result == Handled.Result.Applied) base = base.after(note); continue }
            val create = note.kind.endsWith(".create")
            if (h.result == Handled.Result.Kept) {
                left += note; waiting[note.id] = before?.intersect(h.keep) ?: h.keep; reasons[note.id] = h.reason
                if (!create) base = base.after(note) { it !in h.keep && (before == null || it in before) }
            } else base = base.after(note) { before == null || create || it in before }
        }
        val ids = left.mapTo(HashSet()) { it.id }
        return base to copy(notes = left, sent = sent.filterTo(LinkedHashSet()) { it in ids }, choosing = waiting, why = reasons)
    }

    /** 이 칸에서 아직 살아 있는 쪽지. 핸드폰에서 PC의 글로 골랐으면 그 앞의 쪽지는 끝난 것이다. */
    private fun live(question: String, key: String) =
        notes.drop(notes.indexOfLast { it.question == question && it.what == "choose" && !it.usesPhone && (it.field == key || it.field + "Rich" == key || (it.field == "content" && key == "comments")) } + 1)

    /** PC가 아직 끝내지 않은 칸. 여기는 핸드폰의 글을 그대로 두고, 나머지는 모두 PC의 글을 따른다. question이 비어 있으면 지원서나 소재의 칸이다. */
    fun holds(question: String, key: String) = live(question, key).any { note ->
        val fields = when (note.kind) {
            "project.create" -> if (question.isEmpty()) note.next as JsonObject else (note.next as JsonObject).objects("questions").find { it.text("id") == question } ?: return@any false
            else -> { if (note.question != question) return@any false; note.after }
        }
        val kept = choosing[note.id]
        key in fields && (kept == null || (question == note.question && key in kept))
    }

    /** 이 칸을 PC에서 어떻게 할지 아직 정하지 못했으면 그 까닭. 핸드폰에서 이미 골랐거나 겹치지 않으면 null이다. */
    fun asks(question: String, key: String, theirs: JsonElement): String? {
        val all = live(question, key).filter { it.question == question && key in it.after }
        val chosen = all.lastOrNull { it.what == "choose" || (it.what == "create" && it.id !in choosing) }
        val mine = all.drop(all.indexOf(chosen) + 1)
        mine.lastOrNull { key in choosing[it.id].orEmpty() }?.let { return why[it.id].orEmpty().ifEmpty { "both" } }
        // PC가 아직 보지 못했지만, 핸드폰이 아는 어느 글과도 달라 PC에서도 넣지 않을 글이다.
        val open = mine.filter { it.id !in choosing }
        return "both".takeIf { open.isNotEmpty() && (open + listOfNotNull(chosen)).none { same(theirs, it.before[key]) || same(theirs, it.after[key]) } }
    }

    /** PC에서 지워 고르기를 기다리는 문항과 칸 */
    val lost get() = notes.flatMap { n -> if (why[n.id] == "gone") choosing[n.id].orEmpty().map { n.question to it } else emptyList() }.distinct()
        .filterNot { (question, key) -> notes.lastOrNull { it.question == question && key in it.after }?.what == "choose" }

    fun holds(question: String) = notes.any { note -> note.question == question || (note.kind == "project.create" && note.id !in choosing && (note.next as JsonObject).objects("questions").any { it.text("id") == question }) }

    /** 고친 내용을 쪽지로 덧붙인다. 앞의 쪽지 번호를 적어, PC판이 순서대로 합치게 한다. */
    fun add(changes: List<Change>, mine: JsonObject, to: Connection, now: Long): Link {
        val all = notes.toMutableList()
        for (c in changes) {
            val archive = c.kind == "project.update" && (c.next as? JsonObject)?.containsKey("archivedAt") == true
            val previous = when {
                c.kind == "history.mark" -> all.lastOrNull { it.question == c.ids.first { pair -> pair.first == "questionId" }.second }
                archive -> all.lastOrNull { it.archiveOnly || it.kind == "project.create" || it.kind == "project.restore" }
                else -> all.lastOrNull { !it.archiveOnly }
            }
            all += Note(obj(
                "app" to "Jasoseorab", "version" to 1, "folderId" to to.folderId, "id" to newId() + newId(), "device" to to.device,
                "after" to previous?.id, "at" to maxOf(now, (all.lastOrNull()?.at ?: 0) + 1), "kind" to c.kind,
                *c.ids.toTypedArray(), *c.more.toTypedArray(), "base" to c.base, "next" to c.next,
            ))
        }
        return copy(told = mine, notes = all)
    }

    companion object {
        fun from(json: JsonObject) = Link(json["told"] as? JsonObject, json.objects("notes").map(::Note), json.texts("sent").toSet(),
            (json["choosing"] as? JsonObject).orEmpty().mapValues { (_, v) -> (v as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.content }.toSet() },
            words(json["why"]), json.text("gone"), json.text("back"), words(json["dropped"]), (json["missing"] as? JsonPrimitive)?.content == "true",
            (json["trashKey"] as? JsonPrimitive)?.takeIf { it.isString }?.content)
        private fun words(json: JsonElement?) = (json as? JsonObject).orEmpty().mapValues { (_, v) -> (v as? JsonPrimitive)?.content.orEmpty() }
        private const val DAY = 86_400_000L
        private val SETTLED = setOf("trash", "restore", "choose")
    }
}

/** 빈 칸의 여러 모양과 줄바꿈 글자의 차이는 다른 글로 보지 않는다. PC판의 equal과 같다. */
internal fun same(a: JsonElement?, b: JsonElement?): Boolean {
    fun blank(v: JsonElement?) = v == null || v is JsonNull || (v is JsonPrimitive && (v.content.isEmpty() || (!v.isString && v.content == "false"))) || (v is JsonArray && v.isEmpty())
    fun canon(v: JsonElement?) = if (v is JsonPrimitive && v.isString) json(v.content.replace("\r\n", "\n").replace('\r', '\n')) else v
    return (blank(a) && blank(b)) || canon(a) == canon(b)
}

// ---------- 고르기 ----------
/** PC와 핸드폰에서 다르게 고쳐, 어느 글로 할지 골라야 하는 칸 하나 */
class Ask internal constructor(
    val kind: TrashKind, val id: String, val questionId: String,
    /** 칸 이름. PC에서 통째로 지운 글이면 비어 있다. */
    val field: String,
    /** 지원서, 소재, 스펙의 이름과 문항 제목 */
    val name: String, val question: String,
    /** 칸의 값. PC에서 통째로 지운 글이면 phone은 핸드폰에서 고친 글을 이은 것이다. */
    val pc: JsonElement, val phone: JsonElement,
    val reason: Reason,
    val specKind: SpecKind? = null,
    val locked: Boolean = reason == Reason.Submitted,
) {
    enum class Reason { /** 양쪽에서 고쳤다. */ Both, /** 제출한 지원서라 PC에서 바꾸지 않았다. */ Submitted, /** 핸드폰의 글에 사진이 빠졌다. */ Photo, /** PC에서는 지웠다. */ Gone }
    val key get() = "$kind/$id/$questionId/$field"
}
