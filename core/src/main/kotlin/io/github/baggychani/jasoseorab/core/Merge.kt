package io.github.baggychani.jasoseorab.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import java.io.File
import java.io.IOException
import java.util.zip.ZipFile

// PC의 글과 핸드폰의 글을 합친다. '지난번에 가져온 PC의 글'(base)과 비교해 어느 쪽이 고쳤는지 알아낸다.

data class Conflict(val name: String, val question: String)
data class ImportResult(var added: Int = 0, var updated: Int = 0, var removed: Int = 0, var conflicts: List<Conflict> = emptyList(),
    /** 핸드폰에서 버렸지만 PC에서 그 뒤에 고쳐서 다시 가져온 글의 이름 */
    var returned: List<String> = emptyList())

/** PC판 data 폴더에서 읽어 온 글. 다 읽은 것만 있다. */
class PcCopy internal constructor(
    internal val projects: Map<String, JsonObject>,
    internal val materials: List<JsonObject>?,
    internal val specs: List<JsonObject>?,
    /** 지원서 ID → 문항 ID → 지난 글 줄들 */
    internal val history: Map<String, Map<String, List<String>>>,
    /** PC판이 이미 처리한 쪽지 번호와 결과 */
    internal val handled: Map<String, Handled> = emptyMap(),
    /** 핸드폰에서 만든 백업이면 그 안의 연동 기록. PC의 글로 여기지 않는다. */
    internal val phone: Map<String, ByteArray>? = null,
    /**
     * PC의 휴지통에 있는 지원서. 드라이브에서는 파일을 바꿔 끼우는 사이에 목록에서 잠깐 빠질 수 있으므로,
     * PC에서 버린 것이 확실할 때만 핸드폰에서도 치운다. null이면 목록에 없는 것을 모두 버린 것으로 본다.
     */
    internal val binned: Set<String>? = null,
    /** 파일들의 지문. 같으면 내용도 모두 같다. */
    val mark: String = "",
) {
    /** 핸드폰에서 고친 글을 받을 줄 아는 PC판이 이 폴더를 쓰고 있다. */
    val takesNotes get() = "phone-notes" in history
}

private const val MAX_ENTRY = 64L * 1024 * 1024
private val PROJECT_ENTRY = Regex("^data/projects/([A-Za-z0-9_-]{1,64})\\.json$")
private val HISTORY_ENTRY = Regex("^data/history/([A-Za-z0-9_-]{1,64})/([A-Za-z0-9_-]{1,64})\\.jsonl$")

private val PHONE_ENTRY = Regex("^phone/((?:pc-base/(?:projects/)?|notes/)[A-Za-z0-9_-]{1,80}\\.json|connection\\.json)$")

internal class Entry(val name: String, val size: Long, val read: () -> ByteArray)

/** 백업에서 글만 꺼낸다. */
internal fun readBackup(file: File): PcCopy {
    val zip = try { ZipFile(file) } catch (_: IOException) { throw IOException("자소서랍 백업 파일이 아니에요.") }
    val copy = zip.use { z -> readCopy(z.entries().asSequence().map { e -> Entry(e.name, e.size) { z.getInputStream(e).use { it.readBytes() } } }) }
    if (copy.projects.isEmpty() && copy.materials == null && copy.specs == null) throw IOException("자소서랍 백업 파일이 아니에요.")
    return copy
}

/** PC판의 data 폴더(또는 그 사본)에서 글을 꺼낸다. 폴더에는 아무것도 쓰지 않는다. */
internal fun readFolder(dir: File): PcCopy =
    readCopy(dir.walk().filter(File::isFile).map { f -> Entry("data/" + f.relativeTo(dir).invariantSeparatorsPath, f.length(), f::readBytes) })

internal fun isEntry(name: String) = PROJECT_ENTRY.matches(name) || HISTORY_ENTRY.matches(name) || name == "data/materials.json" || name == "data/specs.json"

/** 하나라도 읽을 수 없으면 아무것도 합치지 않도록 처음부터 다 읽어 본다. */
internal fun readCopy(entries: Sequence<Entry>, binned: Set<String>? = null, mark: String = ""): PcCopy {
    val projects = LinkedHashMap<String, JsonObject>()
    val history = HashMap<String, HashMap<String, List<String>>>()
    var materials: List<JsonObject>? = null
    var specs: List<JsonObject>? = null
    var phone: HashMap<String, ByteArray>? = null
    for (entry in entries) {
        val project = PROJECT_ENTRY.matchEntire(entry.name)
        val past = HISTORY_ENTRY.matchEntire(entry.name)
        val link = PHONE_ENTRY.matchEntire(entry.name)
        val list = entry.name == "data/materials.json" || entry.name == "data/specs.json"
        if (project == null && past == null && !list && link == null) continue
        if (entry.size > MAX_ENTRY) throw IOException("너무 큰 파일이 들어 있어요: ${entry.name}")
        val bytes = entry.read()
        if (link != null) { phone = (phone ?: HashMap()).also { it[link.groupValues[1]] = bytes }; continue }
        val text = bytes.toString(Charsets.UTF_8)
        if (past != null) { history.getOrPut(past.groupValues[1], ::HashMap).merge(past.groupValues[2], text.lines().filter(String::isNotBlank)) { a, b -> a + b }; continue }
        val json = runCatching { parseJson(text) }.getOrNull()
        if (project != null) {
            val id = project.groupValues[1]
            if (json !is JsonObject || json.text("id") != id || json["questions"] !is JsonArray || json.objects("questions").any { q -> !isSafeId(q.text("id")) })
                throw IOException("읽을 수 없는 지원서가 들어 있어요.")
            projects[id] = json
        } else {
            if (json !is JsonArray || json.any { x -> x !is JsonObject || x.text("id").isEmpty() }) throw IOException("읽을 수 없는 목록이 들어 있어요.")
            val items = json.map { x -> x as JsonObject }
            if (entry.name == "data/materials.json") materials = items else specs = items
        }
    }
    return PcCopy(projects, materials, specs, history, readHandled(history["phone-notes"].orEmpty().toSortedMap().values.flatten()), phone, binned, mark)
}

/** 저장할 때마다 바뀌는 시각을 뺀 내용 */
internal fun JsonObject.content(): JsonObject = with("updatedAt" to null, "createdAt" to null)
internal fun JsonObject.projectContent(): JsonObject = content().with("questions" to objects("questions").map { it.content() })

// 앞의 칸이 고른 쪽을 그대로 따라가야 하는 칸. 서식은 그 글과, 첨삭은 답변과 짝이다.
internal val FOLLOWS = mapOf("content" to listOf("comments")) +
    listOf("memo", "notes", "situation", "action", "result", "lesson").associateWith { listOf(it + "Rich") }

private class Fields(val json: JsonObject, val told: JsonObject, val clashed: Set<String>)

/**
 * 칸마다 고친 쪽을 고른다. 둘 다 고쳤으면 핸드폰(mine)을 남기고 그 칸을 알려 준다.
 * told는 PC가 알고 있는 핸드폰의 모습이다. PC의 것을 받아들인 칸만 새로 맞추므로, 핸드폰의 글을 남긴 칸은
 * 고치기 전에 본 글이 쪽지의 base로 남아 PC판이 덮어쓰지 않고 견주어 볼 수 있다.
 * holds는 PC와 이어져 있을 때 PC가 아직 끝내지 않은 칸을 알려 준다. 고친 것은 모두 쪽지에 있으므로 그 칸만 핸드폰의 글을 둔다.
 */
private fun mergeFields(base: JsonObject?, told: JsonObject?, mine: JsonObject, theirs: JsonObject, skip: Set<String>, holds: ((String) -> Boolean)?): Fields {
    fun JsonObject.at(key: String): JsonElement? = this[key]?.takeUnless { it is JsonNull }
    val out = LinkedHashMap(mine)
    val known = LinkedHashMap(told ?: base ?: JsonObject(emptyMap()))
    val clashed = HashSet<String>()
    val decided = HashSet<String>()
    fun MutableMap<String, JsonElement>.copyFrom(from: JsonObject, key: String) { val v = from[key]; if (v == null) remove(key) else put(key, v) }
    for (key in FOLLOWS.keys + theirs.keys + mine.keys) {
        if (key in skip) { known.copyFrom(theirs, key); continue }
        if (key in decided) continue
        val a = mine.at(key); val b = theirs.at(key); val o = base?.at(key)
        if (a == b) { known.copyFrom(theirs, key); continue }
        val pickTheirs = if (holds != null) !holds(key).also { if (it && b != null && b != o) clashed += key } else when {
            base != null && a == o -> true
            base != null && b == o -> false
            a == null -> true
            else -> { if (b != null) clashed += key; false }
        }
        val from = if (pickTheirs) theirs else mine
        for (k in listOf(key) + FOLLOWS[key].orEmpty()) {
            out.copyFrom(from, k); decided += k
            if (pickTheirs) known.copyFrom(theirs, k)
        }
    }
    return Fields(JsonObject(out), JsonObject(known), clashed)
}

/** 합친 결과가 한쪽과 같으면 그쪽의 시각까지, 섞였으면 더 나중 시각을 쓴다. */
private fun newer(merged: JsonObject, mine: JsonObject, theirs: JsonObject) = when (merged.content()) {
    mine.content() -> mine
    theirs.content() -> theirs
    else -> merged.with("updatedAt" to maxOf(mine.number("updatedAt"), theirs.number("updatedAt")))
}

internal class MergedProject(val json: JsonObject, val told: JsonObject, val conflicts: List<Question>)

internal fun mergeProject(base: JsonObject?, told: JsonObject?, mine: JsonObject, theirs: JsonObject, link: Link? = null, hides: (String) -> Boolean? = { null }): MergedProject {
    fun JsonObject?.byId() = this?.objects("questions").orEmpty().associateBy { it.text("id") }
    val conflicts = mutableListOf<Question>()
    val baseQ = base.byId(); val toldQ = told.byId(); val mineQ = mine.byId(); val theirsQ = theirs.byId()
    val order = if (base != null && mineQ.keys.toList() == baseQ.keys.filter(mineQ::contains)) theirsQ.keys + mineQ.keys else mineQ.keys + theirsQ.keys
    val known = mutableListOf<JsonObject>()
    val questions = order.mapNotNull { id ->
        val a = mineQ[id]; val b = theirsQ[id]; val o = baseQ[id]
        when {
            a == null -> when (hides(id)) { // 핸드폰에 없는 문항
                true -> null // 핸드폰에서 뺐고, PC에서도 빠지기를 기다린다.
                false -> b!!.also(known::add) // PC에서 남겨 두었거나 되살렸다.
                null -> { known += b!!; b.takeIf { link != null || o == null || o.content() != b.content() } } // 백업을 넣을 때만, 지난번에 본 뒤로 그대로면 핸드폰에서 뺀 것으로 본다.
            }
            // PC에 없는 문항. 이어져 있으면 PC가 아직 모르는 문항과 답을 기다리는 문항만 남기고, 나머지는 PC에서 뺀 것이다.
            b == null -> a.takeIf { if (link != null) link.holds(id) || (toldQ[id] ?: o) == null else o == null || o.content() != a.content() }?.also { (toldQ[id] ?: o)?.let(known::add) }
            else -> {
                val m = mergeFields(o, toldQ[id], a, b, setOf("updatedAt"), link?.let { l -> { key -> l.holds(id, key) } })
                if ("content" in m.clashed && b.text("content").isNotBlank()) conflicts += Question(b)
                known += m.told
                newer(m.json, a, b)
            }
        }
    }
    val fields = mergeFields(base, told, mine, theirs, setOf("questions", "updatedAt", "createdAt", "id"), link?.let { l -> { key -> l.holds("", key) } })
    return MergedProject(fields.json.with("questions" to questions), fields.told.with("questions" to known), conflicts)
}

/** 소재나 스펙 하나. 둘 다 고친 칸이 있으면 clashed가 참이다. */
internal class MergedItem(val json: JsonObject, val told: JsonObject, val clashed: Boolean)

internal fun mergeItem(base: JsonObject?, told: JsonObject?, mine: JsonObject, theirs: JsonObject, link: Link? = null): MergedItem {
    val m = mergeFields(base, told, mine, theirs, setOf("updatedAt", "createdAt", "id"), link?.let { l -> { key -> l.holds("", key) } })
    return MergedItem(newer(m.json, mine, theirs), m.told, m.clashed.isNotEmpty())
}
