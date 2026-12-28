package io.github.baggychani.jasoseorab.core

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.security.MessageDigest

/** 같은 문항과 본문에는 최초 번호 하나만 쓰고, 시각과 저장 사유는 가장 나중 줄에서 가져온다. */
data class Snapshot(
    val id: String, val at: Long, val type: String, val label: String, val content: String,
    val name: String = "", val starred: Boolean = false,
) {
    internal fun marked(mark: JsonObject?) = if (mark == null) this else copy(
        name = if ("name" in mark) mark.text("name") else name,
        starred = mark.flag("starred"),
    )
    internal fun mark() = obj("name" to name, "starred" to starred)
}

// PC project-store.js의 historyIndex와 같은 번호. ID가 없거나 다른 본문에 이미 쓰인 옛 기록도 찾을 수 있다.
internal fun legacyId(content: String): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(json(content).stringify().toByteArray())
    return "legacy-" + digest.take(16).joinToString("") { "%02x".format(it) }
}

/** 원문은 그대로 두고 합칠 때만 읽어 둔다. 끊긴 줄도 기존 파일에서 지우지 않는다. */
internal class HistoryLine(val text: String, val row: JsonObject? = runCatching { parseJson(text) }.getOrNull() as? JsonObject) {
    val body = (row?.get("content") as? JsonPrimitive)?.takeIf { it.isString }?.content
    val at = row?.number("t") ?: 0

    fun withId(id: String): HistoryLine {
        val copy = requireNotNull(row).with("id" to id)
        return HistoryLine(copy.stringify(), copy)
    }
}

internal fun historyIndex(lines: List<String>) = indexHistory(lines.asSequence().map { HistoryLine(it) }.asIterable())

internal fun indexHistory(lines: Iterable<HistoryLine>): Map<String, Snapshot> {
    val result = LinkedHashMap<String, Snapshot>()
    val ids = HashSet<String>()
    for (line in lines) {
        val row = line.row ?: continue
        val body = line.body ?: continue
        val prev = result.remove(body)
        val raw = row.text("id")
        val id = prev?.id ?: raw.takeIf { isSafeId(it) && it !in ids } ?: legacyId(body)
        ids += raw
        ids += id
        val type = row.text("type").ifEmpty { "auto" }
        val label = row.text("label")
        val name = label.takeIf { type == "manual" && it.isNotEmpty() } ?: prev?.name.orEmpty()
        result[body] = Snapshot(id, line.at, type, label, body, name)
    }
    return result
}

/** PC와 핸드폰에서 같은 내용을 각각 저장하면 서로 다른 번호가 붙는다. 글 전체가 같을 때만 같은 표시를 쓴다. */
internal fun mergeMarks(
    local: JsonObject, remote: JsonObject, mine: Map<String, Snapshot>, pc: Map<String, Snapshot>,
    pending: List<Note>, handled: Map<String, Handled>, keepExisting: Boolean,
): JsonObject {
    val out = LinkedHashMap(local)
    val addresses = pc.values.associate { row -> row.id to (mine[row.content]?.id ?: row.id) }
    // 이전 PC판은 수동 저장 이름을 본문 옆에 적었다. 같은 글이 이미 있어 줄을 가져오지 않을 때도 이름을 남긴다.
    for ((content, row) in pc) {
        if (row.name.isBlank() || row.id in remote) continue
        val target = mine[content] ?: continue
        if (target.name != row.name && target.id !in out) out[target.id] = row.mark()
    }
    for ((id, value) in remote) {
        val target = addresses[id] ?: id
        if (keepExisting && target in local) continue
        val old = local[target] as? JsonObject
        out[target] = if (old != null && value is JsonObject) JsonObject(old + value) else value
    }
    // 아직 도착하지 않은 표시 파일이 편집 직후의 이름이나 별표를 되돌리지 않게 한다.
    for (note in pending) {
        val id = mine[note.json.text("content")]?.id ?: continue
        val mark = handled[note.id]?.mark ?: note.next as? JsonObject ?: continue
        out[id] = JsonObject((out[id] as? JsonObject).orEmpty() + (mark - "id"))
    }
    return JsonObject(out)
}
