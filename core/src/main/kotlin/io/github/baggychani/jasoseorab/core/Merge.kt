package io.github.baggychani.jasoseorab.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import java.io.File
import java.io.IOException
import java.util.zip.ZipFile

// PC의 글과 폰의 글을 합친다. '지난번에 가져온 PC의 글'(base)과 비교해 어느 쪽이 고쳤는지 알아낸다.

data class Conflict(val name: String, val question: String)
data class ImportResult(var added: Int = 0, var updated: Int = 0, var removed: Int = 0, var conflicts: List<Conflict> = emptyList())

internal class Backup(
    val projects: Map<String, JsonObject>,
    val materials: List<JsonObject>?,
    val specs: List<JsonObject>?,
    /** 지원서 ID → 문항 ID → 지난 글 줄들 */
    val history: Map<String, Map<String, List<String>>>,
)

private const val MAX_ENTRY = 64L * 1024 * 1024
private val PROJECT_ENTRY = Regex("^data/projects/([A-Za-z0-9_-]{1,64})\\.json$")
private val HISTORY_ENTRY = Regex("^data/history/([A-Za-z0-9_-]{1,64})/([A-Za-z0-9_-]{1,64})\\.jsonl$")

/** 백업에서 글만 꺼낸다. 하나라도 읽을 수 없으면 아무것도 합치지 않도록 처음부터 다 읽어 본다. */
internal fun readBackup(file: File): Backup {
    val projects = LinkedHashMap<String, JsonObject>()
    val history = HashMap<String, HashMap<String, List<String>>>()
    var materials: List<JsonObject>? = null
    var specs: List<JsonObject>? = null
    val zip = try { ZipFile(file) } catch (_: IOException) { throw IOException("자소서랍 백업 파일이 아니에요.") }
    zip.use {
        for (entry in zip.entries()) {
            val project = PROJECT_ENTRY.matchEntire(entry.name)
            val past = HISTORY_ENTRY.matchEntire(entry.name)
            val list = entry.name == "data/materials.json" || entry.name == "data/specs.json"
            if (project == null && past == null && !list) continue
            if (entry.size > MAX_ENTRY) throw IOException("너무 큰 파일이 들어 있어요: ${entry.name}")
            val text = zip.getInputStream(entry).use { it.readBytes() }.toString(Charsets.UTF_8)
            if (past != null) { history.getOrPut(past.groupValues[1], ::HashMap)[past.groupValues[2]] = text.lines().filter(String::isNotBlank); continue }
            val json = runCatching { parseJson(text) }.getOrNull()
            if (project != null) {
                val id = project.groupValues[1]
                if (json !is JsonObject || json.text("id") != id || json["questions"] !is JsonArray || json.objects("questions").any { q -> !isSafeId(q.text("id")) })
                    throw IOException("읽을 수 없는 지원서가 들어 있어요. PC에서 백업을 다시 만들어 주세요.")
                projects[id] = json
            } else {
                if (json !is JsonArray || json.any { x -> x !is JsonObject || x.text("id").isEmpty() }) throw IOException("읽을 수 없는 목록이 들어 있어요. PC에서 백업을 다시 만들어 주세요.")
                val items = json.map { x -> x as JsonObject }
                if (entry.name == "data/materials.json") materials = items else specs = items
            }
        }
    }
    if (projects.isEmpty() && materials == null && specs == null) throw IOException("자소서랍 백업 파일이 아니에요.")
    return Backup(projects, materials, specs, history)
}

/** 저장할 때마다 바뀌는 시각을 뺀 내용 */
internal fun JsonObject.content(): JsonObject = with("updatedAt" to null, "createdAt" to null)

// 앞의 칸이 고른 쪽을 그대로 따라가야 하는 칸. 서식은 그 글과, 상태와 첨삭은 답변과 짝이다.
private val FOLLOWS = mapOf("content" to listOf("status", "hasWritten", "comments")) +
    listOf("memo", "notes", "situation", "action", "result", "lesson").associateWith { listOf(it + "Rich") }

private class Fields(val json: JsonObject, val clashed: Set<String>)

/** 칸마다 고친 쪽을 고른다. 둘 다 고쳤으면 폰(mine)을 남기고 그 칸을 알려 준다. */
private fun mergeFields(base: JsonObject?, mine: JsonObject, theirs: JsonObject, skip: Set<String>): Fields {
    fun JsonObject.at(key: String): JsonElement? = this[key]?.takeUnless { it is JsonNull }
    val out = LinkedHashMap(mine)
    val clashed = HashSet<String>()
    val decided = HashSet<String>()
    fun put(key: String, from: JsonObject) { val v = from[key]; if (v == null) out.remove(key) else out[key] = v }
    for (key in FOLLOWS.keys + theirs.keys + mine.keys) {
        if (key in skip || key in decided) continue
        val a = mine.at(key); val b = theirs.at(key); val o = base?.at(key)
        if (a == b) continue
        val pickTheirs = when {
            base != null && a == o -> true
            base != null && b == o -> false
            a == null -> true
            else -> { if (b != null) clashed += key; false }
        }
        val from = if (pickTheirs) theirs else mine
        put(key, from)
        for (f in FOLLOWS[key].orEmpty()) { put(f, from); decided += f }
    }
    return Fields(JsonObject(out), clashed)
}

/** 합친 결과가 한쪽과 같으면 그쪽의 시각까지, 섞였으면 더 나중 시각을 쓴다. */
private fun newer(merged: JsonObject, mine: JsonObject, theirs: JsonObject) = when (merged.content()) {
    mine.content() -> mine
    theirs.content() -> theirs
    else -> merged.with("updatedAt" to maxOf(mine.number("updatedAt"), theirs.number("updatedAt")))
}

internal class MergedProject(val json: JsonObject, val conflicts: List<Question>)

internal fun mergeProject(base: JsonObject?, mine: JsonObject, theirs: JsonObject): MergedProject {
    val conflicts = mutableListOf<Question>()
    val baseQ = base?.objects("questions").orEmpty().associateBy { it.text("id") }
    val mineQ = mine.objects("questions").associateBy { it.text("id") }
    val theirsQ = theirs.objects("questions").associateBy { it.text("id") }
    val order = if (base != null && mineQ.keys.toList() == baseQ.keys.toList()) theirsQ.keys + mineQ.keys else mineQ.keys + theirsQ.keys
    val questions = order.mapNotNull { id ->
        val a = mineQ[id]; val b = theirsQ[id]; val o = baseQ[id]
        when {
            a == null -> b!!.takeIf { o == null || o.content() != b.content() } // 폰에서 지운 문항
            b == null -> a.takeIf { o == null || o.content() != a.content() } // PC에서 지운 문항
            else -> {
                val m = mergeFields(o, a, b, setOf("updatedAt"))
                if ("content" in m.clashed && b.text("content").isNotBlank()) conflicts += Question(b)
                newer(m.json, a, b)
            }
        }
    }
    val fields = mergeFields(base, mine, theirs, setOf("questions", "updatedAt", "createdAt", "id"))
    return MergedProject(fields.json.with("questions" to questions), conflicts)
}

internal class MergedList(val items: List<JsonObject>, val removed: List<String>, val added: Int, val updated: Int, val conflicts: List<String>)

/** 소재와 스펙. 지난 글이 없으므로, 둘 다 고친 것은 PC의 것을 따로 한 장 더 둔다. */
internal fun mergeList(base: List<JsonObject>, mine: List<JsonObject>, theirs: List<JsonObject>, trashed: Set<String>, nameKey: String, now: Long): MergedList {
    val baseById = base.associateBy { it.text("id") }
    val mineById = mine.associateBy { it.text("id") }
    val theirsIds = theirs.mapTo(HashSet()) { it.text("id") }
    var added = 0; var updated = 0
    val conflicts = mutableListOf<String>()
    val fromPc = theirs.flatMap { b ->
        val id = b.text("id"); val a = mineById[id]; val o = baseById[id]
        if (a == null) {
            if (id in trashed && o != null && o.content() == b.content()) return@flatMap emptyList()
            added++
            return@flatMap listOf(b)
        }
        val m = mergeFields(o, a, b, setOf("updatedAt", "createdAt", "id"))
        if (m.json.content() != a.content()) updated++
        val item = newer(m.json, a, b)
        if (m.clashed.isEmpty()) return@flatMap listOf(item)
        val name = if (nameKey == "title") Material(b).name else Spec(b).name
        conflicts += name
        listOf(item, b.with("id" to newId(), nameKey to "$name (PC에 있던 것)", "updatedAt" to now))
    }
    val removed = mine.filter { a -> val o = baseById[a.text("id")]; a.text("id") !in theirsIds && o != null && o.content() == a.content() }.map { it.text("id") }
    val onlyMine = mine.filter { it.text("id") !in theirsIds && it.text("id") !in removed }
    return MergedList(onlyMine + fromPc, removed, added, updated, conflicts)
}
