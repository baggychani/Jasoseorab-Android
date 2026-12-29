package io.github.baggychani.jasoseorab.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** 서랍장에 든 것 전부 */
data class Shelf(
    val projects: List<Project> = emptyList(),
    val materials: List<Material> = emptyList(),
    val specs: List<Spec> = emptyList(),
    val trash: List<TrashItem> = emptyList(),
    /** 읽지 못한 파일. 원본은 지우지 않는다. */
    val broken: List<String> = emptyList(),
)

enum class TrashKind { Project, Material, Spec }
data class TrashItem(val kind: TrashKind, val key: String, val json: JsonObject, val deletedAt: Long) {
    val id get() = json.text("id")
    val name get() = when (kind) {
        TrashKind.Project -> Project(json).name
        TrashKind.Material -> Material(json).name
        TrashKind.Spec -> Spec(json).name
    }
}

/** PC와 어디까지 주고받았는지. 글의 이름으로 적는다. */
class Standing(val unsent: List<String> = emptyList(), val waiting: List<String> = emptyList(), val choosing: List<Ask> = emptyList())

/**
 * 핸드폰 안의 저장소. 폴더와 파일의 모양은 PC판의 data 폴더와 똑같다.
 *
 * 글을 잃지 않기 위한 규칙
 * - 파일은 옆에 다 쓴 다음 한 번에 바꿔 낀다. 쓰다가 꺼져도 앞의 글이 남는다.
 * - 많이 지우기 직전, 문항을 지우기 직전, 그리고 3분마다 지난 글을 남긴다.
 * - 날짜마다 그날의 마지막 모습을 backups에 남긴다.
 * - 읽지 못하는 파일은 원본을 휴지통에 옮겨 두고 가장 가까운 백업으로 되돌린다.
 *
 * 한 번에 한 스레드에서만 부른다.
 */
class Store(
    private val root: File,
    private val clock: () -> Long = System::currentTimeMillis,
    private val zone: ZoneId = ZoneId.systemDefault(),
    /** 둘러보기용 예시처럼 PC에 알리지 않을 글 */
    private val private: (String) -> Boolean = { false },
) {
    private val projectsDir = File(root, "projects")
    private val historyDir = File(root, "history")
    private val backupsDir = File(root, "backups")
    private val trashDir = File(root, "trash")

    // ---------- 읽기 ----------
    fun load(): Shelf {
        val broken = mutableListOf<String>()
        val projects = projectFiles().mapNotNull { file ->
            readOrRecover(file, "project-${file.name}", broken) { isProject(it, file.nameWithoutExtension) }?.let { Project(it as JsonObject) }
        }
        return Shelf(
            projects = projects.sortedByDescending { it.updatedAt },
            materials = readList(MATERIALS, broken).map(::Material),
            specs = readList(SPECS, broken).map(::Spec),
            trash = trash(),
            broken = broken,
        )
    }

    private fun projectFiles() = projectsDir.listFiles { f -> f.isFile && f.name.endsWith(".json") && isSafeId(f.name.removeSuffix(".json")) }
        ?.sortedBy { it.name } ?: emptyList()

    private fun isProject(json: JsonElement, id: String) = json is JsonObject && json.text("id") == id && json["questions"] is JsonArray
    private fun isList(json: JsonElement) = json is JsonArray && json.all { it is JsonObject && it.text("id").isNotEmpty() }

    private fun readList(list: ListFile, broken: MutableList<String> = mutableListOf()): List<JsonObject> {
        val json = readOrRecover(File(root, list.file), list.file, broken, ::isList) ?: return emptyList()
        return (json as JsonArray).map { it as JsonObject }
    }

    private fun readOrRecover(file: File, backupName: String, broken: MutableList<String>, valid: (JsonElement) -> Boolean): JsonElement? {
        if (!file.exists()) return null
        val bytes = file.readBytes() // 디스크를 못 읽는 것은 깨진 파일이 아니므로 그대로 알린다.
        parse(bytes)?.takeIf(valid)?.let { return it }
        broken += file.name
        writeAtomic(File(trashDir, "broken-${file.nameWithoutExtension}-${stamp()}.json"), bytes)
        val saved = backupsDir.listFiles { f -> f.isDirectory }?.sortedByDescending { it.name }.orEmpty()
            .firstNotNullOfOrNull { day -> File(day, backupName).takeIf(File::exists)?.readBytes()?.let(::parse)?.takeIf(valid) }
        if (saved != null) writeJson(file, saved) else file.delete()
        return saved
    }

    // ---------- 지원서 ----------
    private fun projectFile(id: String): File { require(isSafeId(id)); return File(projectsDir, "$id.json") }
    private fun readProject(id: String) = projectFile(id).takeIf(File::exists)?.readBytes()?.let(::parse)?.takeIf { isProject(it, id) }?.let { Project(it as JsonObject) }

    /** 지원서를 저장하고, 저장된 모습을 돌려준다. */
    fun save(project: Project): Project {
        val id = project.id
        val prev = readProject(id)
        val now = maxOf(clock(), (prev?.updatedAt ?: 0) + 1)
        if (prev != null && prev.status.isSubmitted && versions(id).none { it.startsWith("submitted-") }) archive(prev, "submitted", "기존 제출본 · 수정 전")
        for (q in project.questions) {
            require(isSafeId(q.id))
            val before = prev?.question(q.id)?.content ?: ""
            val lost = lost(before, q.content)
            // 많이 지웠거나, 짧아도 모두 지웠으면 지우기 전의 글을 남긴다.
            if ((lost > 50 && lost > before.length * 0.3) || (q.content.isBlank() && before.trim().length > 5)) keep(id, q.id, before, "guard", "대량 삭제 직전 자동 보관")
            val last = lastSnapshot(id, q.id)
            if (q.content.isNotBlank() && (last == null || (last.content != q.content && clock() - last.at >= SNAPSHOT_GAP))) append(id, q.id, q.content, "auto", "")
        }
        for (q in prev?.questions.orEmpty()) if (project.question(q.id) == null && !q.isEmpty) keep(id, q.id, q.content, "guard", "문항 삭제 전 보관: ${q.title}")
        val saved = Project(project.json.with("updatedAt" to now, "createdAt" to (project.json.number("createdAt").takeIf { it > 0 } ?: prev?.json?.number("createdAt")?.takeIf { it > 0 } ?: now)))
        if (saved.status == ProjectStatus.Submitted && prev?.status != ProjectStatus.Submitted) archive(saved, "submitted", "제출 완료")
        writeJson(projectFile(id), saved.json)
        backup("project-$id.json", saved.json)
        return saved
    }

    /** 휴지통에 넣는다. PC와 이어져 있으면 PC에서도 휴지통으로 간다. */
    fun deleteProject(id: String): TrashItem { toss(PROJECT, id, baseProject(id)); return trashProject(id) }

    /** PC도 아는 글이면, 버렸다는 표시를 먼저 적는다. 그냥 없어진 글과 가려야 잘못 버리는 일이 없다. */
    private fun toss(type: String, id: String, base: JsonObject?) {
        if (private(id) || !isSafeId(id)) return
        val link = link(type, id) ?: Link(base)
        // 버렸다고 이미 알린 글을 꺼냈다가 도로 넣는 것이면 PC에는 달라질 것이 없다.
        if (link.told != null && link.gone.isEmpty()) writeJson(linkFile(type, id), link.copy(gone = HERE, trashKey = null).toJson())
    }

    /** 문항을 뺐다고 적는다. 문항이 빠진 지원서는 따로 저장한다. 다시 넣은 문항은 알리지 않는다. */
    fun drop(pid: String, qid: String) {
        if (private(pid) || !isSafeId(pid)) return
        val link = link(PROJECT, pid) ?: Link(baseProject(pid))
        if (link.told?.objects("questions").orEmpty().any { it.text("id") == qid }) writeJson(linkFile(PROJECT, pid), link.copy(dropped = link.dropped + (qid to HERE)).toJson())
    }

    private fun trashProject(id: String): TrashItem {
        val project = readProject(id) ?: error("없는 지원서")
        val file = File(trashDir, "project-$id-${stamp()}.json")
        trashDir.mkdirs()
        Files.move(projectFile(id).toPath(), file.toPath(), ATOMIC_MOVE)
        return TrashItem(TrashKind.Project, file.name, project.json, stampTime(file.name))
    }

    // ---------- 소재와 스펙 ----------
    fun save(material: Material) = saveItem(MATERIALS, material.json)
    fun save(spec: Spec) = saveItem(SPECS, spec.json)
    fun deleteMaterial(id: String) = toss(MATERIALS, id).let { deleteItem(MATERIALS, id) }
    fun deleteSpec(id: String) = toss(SPECS, id).let { deleteItem(SPECS, id) }
    private fun toss(list: ListFile, id: String) = toss(list.item, id, baseList(list)[id])

    /** 아무것도 쓰지 않고 닫은 새 메모. 휴지통에도 남기지 않는다. PC에도 있던 것이면 PC에서는 휴지통으로 간다. */
    fun discard(material: Material) { if (material.isBlank) discard(MATERIALS, material.id) }
    fun discard(spec: Spec) { if (spec.isBlank) discard(SPECS, spec.id) }
    private fun discard(list: ListFile, id: String) { toss(list, id); writeList(list, readList(list).filterNot { it.text("id") == id }) }

    private fun saveItem(list: ListFile, item: JsonObject) {
        require(item.text("id").isNotEmpty())
        val now = readList(list)
        val at = now.indexOfFirst { it.text("id") == item.text("id") }
        // 새로 쓴 것은 PC판과 같이 맨 위에 둔다.
        writeList(list, if (at < 0) listOf(item) + now else now.toMutableList().also { it[at] = item })
    }

    private fun deleteItem(list: ListFile, id: String): TrashItem {
        val now = readList(list)
        val item = now.first { it.text("id") == id }
        val t = clock()
        // 휴지통에 먼저 적고 나서 목록에서 뺀다. 그 사이에 꺼져도 잃지 않는다.
        appendLine(File(trashDir, list.trash), obj("t" to t, list.item to item).stringify())
        writeList(list, now.filterNot { it.text("id") == id })
        return TrashItem(list.kind, "$t-$id", item, t)
    }

    private fun writeList(list: ListFile, items: List<JsonObject>) {
        val json = JsonArray(items)
        writeJson(File(root, list.file), json)
        backup(list.file, json)
    }

    // ---------- 휴지통 ----------
    /** 날짜가 달라져도 예시를 처음 넣은 날을 기준으로 대조한다. 고쳐 쓴 글은 휴지통에 남긴다. */
    fun clearSamples(originals: (LocalDate) -> Shelf): Int {
        val shelf = load()
        val dates = mutableMapOf<LocalDate, Shelf>()
        fun samples(at: Long): Shelf {
            val day = Instant.ofEpochMilli(at).atZone(zone).toLocalDate()
            return dates.getOrPut(day) { originals(day) }
        }
        var kept = 0
        fun remove(item: TrashItem, untouched: Boolean) {
            if (untouched) purge(item) else kept++
        }
        for (p in shelf.projects.filter { private(it.id) }) {
            val created = p.json.number("createdAt")
            val original = samples(created).projects.singleOrNull { it.id == p.id } ?: continue
            val untouched = created == p.updatedAt && original.json.content() == p.json.content() && sampleHistoryOnly(p)
            remove(deleteProject(p.id), untouched)
        }
        val fresh = samples(clock())
        for (m in shelf.materials.filter { private(it.id) }) {
            val original = fresh.materials.singleOrNull { it.id == m.id } ?: continue
            remove(deleteMaterial(m.id), m == original)
        }
        for (s in shelf.specs.filter { private(it.id) }) {
            val original = fresh.specs.singleOrNull { it.id == s.id } ?: continue
            remove(deleteSpec(s.id), s == original)
        }
        return kept
    }

    // 별표와 이름, 삭제한 문항, 알 수 없는 기록은 본문이 예시 그대로여도 지우지 않는다.
    private fun sampleHistoryOnly(p: Project): Boolean {
        val dir = File(historyDir, p.id)
        if (!dir.exists()) return true
        return (dir.listFiles() ?: return false).all { file ->
            if (file == versionsDir(p.id)) {
                val version = file.listFiles()?.singleOrNull() ?: return@all false
                val row = readJson(version) as? JsonObject ?: return@all false
                p.status == ProjectStatus.Submitted && row.text("type") == "submitted" && row["project"] == p.json
            } else {
                if (!file.isFile || file.extension != "jsonl") return@all false
                val q = p.question(file.nameWithoutExtension) ?: return@all false
                val line = readLines(file).singleOrNull() ?: return@all false
                val row = HistoryLine(line).row ?: return@all false
                row.text("type") == "auto" && row.text("content") == q.content && row.text("label").isEmpty() &&
                    row.keys.all { it in setOf("id", "t", "type", "label", "content") }
            }
        }
    }

    fun trash(): List<TrashItem> {
        val projects = trashDir.listFiles().orEmpty().mapNotNull { f ->
            if (!TRASH_PROJECT.matches(f.name)) return@mapNotNull null
            (parse(f.readBytes()) as? JsonObject)?.let { TrashItem(TrashKind.Project, f.name, it, stampTime(f.name)) }
                ?.takeUnless { readProject(it.id)?.json?.projectContent() == it.json.projectContent() } // 서랍에 똑같은 글이 있다.
        }
        val items = LISTS.flatMap { list ->
            val live = readList(list).associateBy { it.text("id") }
            trashLines(list).mapNotNull { (_, json) -> json?.let { trashItem(list, it) } }
                .filter { live[it.id]?.content() != it.json.content() }
        }
        return (projects + items).sortedByDescending { it.deletedAt }
    }

    private fun trashItem(list: ListFile, line: JsonObject): TrashItem? {
        val item = line[list.item] as? JsonObject ?: return null
        val t = line.number("t")
        return if (item.text("id").isEmpty()) null else TrashItem(list.kind, "$t-${item.text("id")}", item, t)
    }

    private fun trashLines(list: ListFile): List<Pair<String, JsonObject?>> = readLines(File(trashDir, list.trash)).map { it to (parse(it.toByteArray()) as? JsonObject) }

    /** 같은 번호에 다른 글이 있어 사본으로 꺼냈으면 참이다. 꺼내는 도중 실패하면 휴지통 원본은 그대로 둔다. */
    fun restore(item: TrashItem): Boolean {
        if (item.kind == TrashKind.Project) {
            val file = File(trashDir, trashName(item.key))
            if (!file.exists()) return false
            if (readJson(file) != item.json || TRASH_PROJECT.matchEntire(item.key)?.groupValues?.get(1) != item.id)
                throw IOException("휴지통의 글이 바뀌었어요.")
            val target = projectFile(item.id)
            if (!target.exists()) {
                projectsDir.mkdirs()
                Files.move(file.toPath(), target.toPath(), ATOMIC_MOVE)
                return false
            }
            val live = readProject(item.id) ?: throw IOException("기존 지원서를 읽지 못했어요.")
            if (live.json.projectContent() == item.json.projectContent()) return false
            val id = newId()
            check(!projectFile(id).exists() && !File(historyDir, id).exists() && !linkFile(PROJECT, id).exists())
            val copy = item.json.with("id" to id, "name" to "${item.name} (휴지통 사본)")
            copyHistory(item.id, id)
            writeJson(projectFile(id), copy)
            backup("project-$id.json", copy)
            if (!file.delete()) throw IOException("사본은 만들었지만 휴지통에서 꺼내지 못했어요.")
            return true
        }
        val list = LISTS.first { it.kind == item.kind }
        val lines = trashLines(list)
        val index = lines.indexOfFirst { (_, row) -> row != null && trashItem(list, row) == item }
        if (index < 0) return false
        val live = readList(list)
        val existing = live.find { it.text("id") == item.id }
        if (existing?.content() == item.json.content()) return false
        val restored = if (existing == null) item.json else list.copy(item.json, "휴지통 사본", clock())
        check(live.none { it.text("id") == restored.text("id") })
        writeList(list, listOf(restored) + live)
        val left = lines.toMutableList().also { it.removeAt(index) }
        writeAtomic(File(trashDir, list.trash), left.joinToString("") { it.first + "\n" }.toByteArray())
        return existing != null
    }

    /** 원본과 사본은 문항 번호를 공유하되, 수정 기록과 표시는 독립된 파일로 둔다. */
    private fun copyHistory(from: String, to: String) {
        val source = File(historyDir, from)
        if (!source.exists()) return
        fun files(dir: File): Array<File> = if (!dir.exists()) emptyArray() else dir.listFiles() ?: throw IOException("수정 기록을 읽지 못했어요.")
        fun broken(): Nothing = throw IOException("지원서 사본을 읽지 못했어요.")
        val temp = Files.createTempDirectory(historyDir.toPath(), ".restore-").toFile()
        try {
            for (row in files(source)) if (row.extension == "jsonl" && isSafeId(row.nameWithoutExtension)) row.copyTo(File(temp, row.name))
            for (mark in files(File(source, "marks"))) if (mark.extension == "json" && isSafeId(mark.nameWithoutExtension)) {
                if (readJson(mark) !is JsonObject) broken()
                mark.copyTo(File(temp, "marks/${mark.name}"))
            }
            for (file in files(versionsDir(from))) if (file.extension == "json" && isSafeId(file.nameWithoutExtension)) {
                val version = readJson(file) as? JsonObject ?: broken()
                val project = version["project"] as? JsonObject ?: broken()
                val type = version.text("type")
                if (project.text("id") != from || version.text("id") != file.nameWithoutExtension || versionId(type, project) != version.text("id")) broken()
                val copy = project.with("id" to to)
                val id = versionId(type, copy)
                writeJson(File(temp, "versions/$id.json"), version.with("id" to id, "project" to copy))
            }
            Files.move(temp.toPath(), File(historyDir, to).toPath(), ATOMIC_MOVE)
        } finally {
            if (temp.exists()) temp.deleteRecursively()
        }
    }

    /** 휴지통에서도 완전히 지운다. 날짜별 백업은 그대로 둔다. */
    fun purge(item: TrashItem) {
        when (item.kind) {
            TrashKind.Project -> {
                val file = File(trashDir, trashName(item.key))
                if (file.exists() && !file.delete()) throw IOException("지우지 못했어요.")
                if (!projectFile(item.id).exists() && trash().none { it.kind == TrashKind.Project && it.id == item.id }) {
                    val queue = markQueue(item.id)
                    if (queue.exists() && !queue.delete()) throw IOException("표시를 지우지 못했어요.")
                    lastSnapshots.keys.removeAll { it.startsWith(item.id + "/") }
                    duplicate.keys.removeAll { it.startsWith(item.id + "/") }
                    if (!File(historyDir, item.id).deleteRecursively()) throw IOException("지난 글을 지우지 못했어요.")
                }
            }
            else -> dropTrashLine(LISTS.first { it.kind == item.kind }, item.key)
        }
    }

    private fun trashName(key: String) = key.also { require(TRASH_PROJECT.matches(it)) }
    private fun dropTrashLine(list: ListFile, key: String) {
        val left = trashLines(list).filterNot { (_, json) -> json != null && trashItem(list, json)?.key == key }
        writeAtomic(File(trashDir, list.trash), left.joinToString("") { it.first + "\n" }.toByteArray())
    }

    // ---------- 지난 글 ----------
    private fun historyFile(pid: String, qid: String): File { require(isSafeId(pid) && isSafeId(qid)); return File(File(historyDir, pid), "$qid.jsonl") }

    private fun marksFile(pid: String, qid: String) = File(historyFile(pid, qid).parentFile, "marks/$qid.json")
    private fun marks(pid: String, qid: String): JsonObject {
        val file = marksFile(pid, qid)
        if (!file.exists()) return obj()
        return readJson(file) as? JsonObject ?: throw IOException("지난 글의 이름과 별표를 읽지 못했어요.")
    }

    fun history(pid: String, qid: String): List<Snapshot> {
        val marks = marks(pid, qid)
        return historyIndex(readLines(historyFile(pid, qid))).values.map { it.marked(marks[it.id] as? JsonObject) }
    }

    /** 지금 쓰는 글도 이름을 붙여 보관할 수 있다. 같은 본문이면 앞의 번호와 별표를 쓴다. */
    fun rememberAnswer(pid: String, qid: String, content: String, name: String): Snapshot {
        require(content.isNotBlank() && name.trim().length <= 100)
        keep(pid, qid, content, "manual", "")
        val row = history(pid, qid).single { it.content == content }
        if (name.isBlank()) return row
        return editHistory(pid, qid, row.id, name, row.starred)
    }

    fun editHistory(pid: String, qid: String, id: String, name: String, starred: Boolean): Snapshot {
        require(name.trim().length <= 100 && isSafeId(id))
        val row = history(pid, qid).single { it.id == id }
        val next = row.copy(name = name.trim(), starred = starred)
        if (row == next) return row
        val marks = marks(pid, qid)
        val mark = JsonObject((marks[id] as? JsonObject).orEmpty() + next.mark())
        if (!private(pid)) {
            val change = Change("history.mark", idsOf(PROJECT, pid) + listOf("questionId" to qid, "snapshotId" to id),
                row.mark(), next.mark(), listOf("content" to row.content))
            // 먼저 쪽지에 남겨 둔다. 연동 전이라면 나중에 연결할 때 받는 폴더를 정한다.
            val queued = markLink(pid).add(listOf(change), obj(), connection ?: Connection("", ""), clock())
            writeJson(markQueue(pid), queued.toJson())
        }
        writeJson(marksFile(pid, qid), marks.with(id to mark))
        return next
    }

    private val lastSnapshots = HashMap<String, Snapshot?>()
    private fun lastSnapshot(pid: String, qid: String): Snapshot? = lastSnapshots.getOrPut("$pid/$qid") {
        historyIndex(readLines(historyFile(pid, qid))).values.lastOrNull()
    }

    /** 같은 본문을 다시 써도 원래의 기록과 표시를 유지한다. */
    fun keep(pid: String, qid: String, content: String, type: String, label: String) {
        val last = lastSnapshot(pid, qid)
        if (last?.content == content || (last == null && content.isBlank())) return
        append(pid, qid, content, type, label)
    }

    private fun append(pid: String, qid: String, content: String, type: String, label: String) {
        val key = "$pid/$qid"
        if (duplicate[key] == content) return
        if (content in historyIndex(readLines(historyFile(pid, qid)))) {
            duplicate[key] = content
            return
        }
        val snap = Snapshot(newId(), clock(), type, label, content)
        appendLine(historyFile(pid, qid), obj("id" to snap.id, "t" to snap.at, "type" to type, "label" to label, "content" to content).stringify())
        lastSnapshots[key] = snap
    }
    private val duplicate = HashMap<String, String>()

    /** 앞뒤로 남은 글을 빼고 사라진 글자 수. 지운 자리에 다른 글을 붙여 넣은 때도 알아챈다. */
    private fun lost(before: String, after: String): Int {
        val head = before.commonPrefixWith(after).length
        val tail = before.drop(head).commonSuffixWith(after.drop(head)).length
        return before.length - head - tail
    }

    // 지원서 전체를 통째로 남긴 사본. 이름은 PC판과 같은 방법(내용의 해시)으로 짓는다.
    private fun versionsDir(pid: String) = File(File(historyDir, pid.also { require(isSafeId(it)) }), "versions")
    private fun versions(pid: String) = versionsDir(pid).list()?.toList().orEmpty()
    private fun archive(project: Project, type: String, label: String) {
        val id = versionId(type, project.json)
        val file = File(versionsDir(project.id), "$id.json")
        if (!file.exists()) writeJson(file, obj("id" to id, "t" to clock(), "type" to type, "label" to label, "project" to project.json))
    }

    // ---------- PC와 주고받기 ----------
    // pc-base에는 마지막으로 본 PC의 글이, notes에는 글마다 PC에 알린 모습과 아직 합쳐지지 않은 쪽지가 있다.
    private val importBase = File(root, "../pc-base").canonicalFile
    private val notesDir = File(root, "../notes").canonicalFile
    private val markDir = File(notesDir, "marks")
    private val connectionFile = File(root, "../connection.json").canonicalFile

    private val linked get() = readJson(connectionFile) as? JsonObject
    val connection: Connection? get() = linked?.let { Connection(it.text("folderId"), it.text("device")) }?.takeIf { it.folderId.isNotBlank() && it.device.isNotBlank() }

    // 휴지통에서 꺼낸 뒤에야 보내는 쪽지도 다른 폴더로 넘어가지 않게 함께 확인한다.
    private fun queuedFolders() = (linkList().asSequence().map { it.third } + markFiles().asSequence().map { markLink(it.nameWithoutExtension) })
        .flatMap { it.notes }.map { it.folderId }.filter { it.isNotBlank() }.toSet()

    /** 이 PC 폴더에 쪽지를 남기기로 한다. */
    fun connect(folderId: String): Connection {
        require(folderId.isNotBlank())
        val now = connection
        if (now?.folderId == folderId) return now
        check(now == null) { "이미 다른 PC 폴더와 연동되어 있어요." }
        val last = linked?.text("last").orEmpty()
        val queued = queuedFolders()
        // 예전 백업은 연결을 끊으면 last도 비웠다. 쪽지로도 출처를 알 수 없는 기준은 쓰지 않는다.
        // 아직 PC와 이은 적이 없어 주소가 비어 있는 지난 글의 표시는 첫 연결 때 보낸다.
        val unknown = last.isBlank() && queued.isEmpty() && connectionFile.exists() && (importBase.exists() || linkList().isNotEmpty())
        if (unknown || (last.isNotBlank() && last != folderId) || queued.any { it != folderId }) setApart()
        return Connection(folderId, newId()).also { writeJson(connectionFile, obj("folderId" to it.folderId, "device" to it.device)) }
    }

    /** PC와 그만 잇는다. 글은 그대로다. 같은 폴더와 다시 이으면 하던 데서 이어 가도록, 주고받은 기록도 남긴다. */
    fun disconnect() { connection?.let { writeJson(connectionFile, obj("folderId" to "", "device" to "", "last" to it.folderId)) } }

    /** 다른 폴더와 주고받은 기록은 새 폴더의 글과 견주는 데 쓰면 안 된다. 지우지 않고 옆에 치워 둔다. */
    private fun setApart() {
        val to = File(root, "../apart/${stamp()}-${newId()}").canonicalFile
        for (dir in listOf(importBase, notesDir)) if (dir.exists()) { to.mkdirs(); Files.move(dir.toPath(), File(to, dir.name).toPath(), ATOMIC_MOVE) }
    }

    private fun linkFile(type: String, id: String): File { require(isSafeId(id)); return File(notesDir, "$type-$id.json") }
    private fun link(type: String, id: String): Link? = linkFile(type, id).takeIf(File::exists)?.let { file ->
        Link.from(readJson(file) as? JsonObject ?: throw IOException("연동 기록을 읽지 못했어요: ${file.name}"))
    }
    private fun saveLink(type: String, id: String, link: Link, pc: JsonObject?) {
        // 알린 모습이 PC의 글과 같고 기다리는 쪽지도 없으면 따로 적어 둘 것이 없다.
        if (link.notes.isEmpty() && link.gone.isEmpty() && link.back.isEmpty() && link.dropped.isEmpty() && (link.told == null || (pc != null && changes(type, pc, link.told).isEmpty()))) linkFile(type, id).delete()
        else writeJson(linkFile(type, id), link.toJson())
    }

    private fun baseProject(id: String) = readJson(File(importBase, "projects/$id.json")) as? JsonObject
    private fun markQueue(pid: String): File {
        require(isSafeId(pid))
        return File(markDir, "$pid.json")
    }
    private fun markLink(pid: String): Link {
        val file = markQueue(pid)
        if (!file.exists()) return Link(null)
        return Link.from(readJson(file) as? JsonObject ?: throw IOException("지난 글의 연동 기록을 읽지 못했어요."))
    }
    private fun markFiles() = markDir.listFiles { f -> f.name.endsWith(".json") && isSafeId(f.nameWithoutExtension) }.orEmpty()
    private fun activeMarkFiles() = markFiles().filter { !private(it.nameWithoutExtension) && projectFile(it.nameWithoutExtension).isFile }

    // 새로 쓴 지원서나 문항이 PC에 먼저 도착해야 그 문항에 이름과 별표를 붙일 수 있다.
    private fun addressMarks(to: Connection) {
        for (file in activeMarkFiles()) {
            val pid = file.nameWithoutExtension
            val queue = markLink(pid)
            val project = link(PROJECT, pid)
            val addressed = queue.notes.map { n ->
                if (n.folderId.isNotBlank() && n.folderId != to.folderId) throw IOException("다른 PC 폴더에 보낼 표시가 남아 있어요.")
                if (n.id in queue.sent || n.json.flag("addressed")) n else {
                    val create = project?.notes?.lastOrNull { it.kind == "project.create" || it.kind == "project.restore" ||
                        (it.kind == "question.create" && it.question == n.question) }
                    val after = n.json.text("after").ifBlank { create?.id.orEmpty() }
                    Note(n.json.with("folderId" to to.folderId, "device" to to.device, "addressed" to true,
                        "after" to (after.ifEmpty { null } ?: JsonNull)))
                }
            }
            if (addressed != queue.notes) writeJson(file, queue.copy(notes = addressed).toJson())
        }
    }
    private fun baseList(list: ListFile) = (readJson(File(importBase, list.file)) as? JsonArray)?.filterIsInstance<JsonObject>().orEmpty().associateBy { it.text("id") }

    /**
     * 마지막으로 알린 뒤에 고친 글을 쪽지로 적어 둔다. 인터넷이 없어도 된다. 아직 올리지 않은 쪽지를 모두 돌려준다.
     * PC의 파일을 고치는 일은 여기에도 다른 어디에도 없다.
     */
    fun writeNotes(): List<Note> {
        val to = connection ?: return emptyList()
        fun write(type: String, mine: JsonObject, base: JsonObject?) {
            val id = mine.text("id")
            if (private(id) || !isSafeId(id)) return
            val was = link(type, id) ?: Link(base)
            var link = was
            if (link.gone.isNotEmpty()) {
                // 버렸다고 알린 뒤에 도로 꺼냈다. 알리기 전이었으면 없던 일이다.
                if (link.gone != HERE) {
                    val restore = Change("$type.restore", idsOf(type, id), JsonNull, link.told ?: mine)
                    // 다른 폴더의 휴지통에서 처음 만난 글은 서로 다른 두 사본일 수 있다.
                    // 일단 PC의 글을 복구하고, 그 뒤 핸드폰에 있던 글과 칸마다 비교한다.
                    val compare = if (link.told == null) changes(type, null, mine) else emptyList()
                    link = link.add(listOf(restore) + compare, link.told ?: mine, to, clock())
                        .let { it.copy(back = it.notes.last { note -> note.what == "restore" }.id) }
                }
                link = link.copy(gone = "")
            }
            link = tellDropped(link, id, mine, to)
            val changes = changes(type, link.told, mine)
            if (changes.isNotEmpty()) link = link.add(changes, mine, to, clock())
            if (link !== was) writeJson(linkFile(type, id), link.toJson())
        }
        for (file in projectFiles()) readProject(file.nameWithoutExtension)?.let { write(PROJECT, it.json, baseProject(it.id)) }
        for (list in LISTS) {
            val base = baseList(list)
            for (item in readList(list)) if (item.text("id") in base || !list.isBlank(item)) write(list.item, item, base[item.text("id")])
        }
        for ((type, id, link) in linkList()) {
            if (link.gone != HERE || private(id) || (if (type == PROJECT) projectFile(id).exists() else readList(LISTS.first { it.item == type }).any { it.text("id") == id })) continue
            // 버리기 직전에 고친 것까지 알리고 나서 버린다. PC의 휴지통에도 마지막 글이 남는다.
            val told = link.told ?: continue
            val last = trash().find { it.kind == kindOf(type) && it.id == id && (link.trashKey == null || it.key == link.trashKey) }?.json ?: told
            val left = tellDropped(link, id, last, to).let { it.add(changes(type, it.told, last), last, to, clock()) }.add(listOf(Change("$type.trash", idsOf(type, id), last, JsonNull)), last, to, clock())
            writeJson(linkFile(type, id), left.copy(gone = left.notes.last().id).toJson())
        }
        addressMarks(to)
        return links().flatMap { link -> link.notes.filter { it.id !in link.sent } }.sortedBy { it.at }
    }

    /** 핸드폰에서 뺀 문항을 쪽지로 적는다. 도로 넣은 문항은 뺐다는 표시를 지운다. */
    private fun tellDropped(from: Link, id: String, mine: JsonObject, to: Connection): Link {
        var link = from
        val here = mine.objects("questions").mapTo(HashSet()) { it.text("id") }
        for ((qid, mark) in from.dropped) {
            val told = link.told?.objects("questions").orEmpty()
            val question = told.find { it.text("id") == qid }
            if (qid in here || (mark == HERE && question == null)) { link = link.copy(dropped = link.dropped - qid); continue }
            if (mark != HERE) continue
            link = link.add(listOf(Change("question.trash", idsOf(PROJECT, id) + ("questionId" to qid), question!!, JsonNull)), link.told!!.with("questions" to told.filterNot { it === question }), to, clock())
                .let { it.copy(dropped = it.dropped + (qid to it.notes.last().id)) }
        }
        return link
    }

    private fun kindOf(type: String) = if (type == PROJECT) TrashKind.Project else LISTS.first { it.item == type }.kind
    private fun typeOf(kind: TrashKind) = if (kind == TrashKind.Project) PROJECT else LISTS.first { it.kind == kind }.item
    private fun linkList() = notesDir.listFiles { f -> f.name.endsWith(".json") }.orEmpty().mapNotNull { f ->
        (readJson(f) as? JsonObject)?.let { Triple(f.name.substringBefore('-'), f.nameWithoutExtension.substringAfter('-'), Link.from(it)) }
    }

    private fun noteFiles() = notesDir.listFiles { f -> f.name.endsWith(".json") }.orEmpty().toList() + activeMarkFiles()
    private fun links() = noteFiles().mapNotNull { readJson(it) as? JsonObject }.map(Link::from)

    /** PC판이 아직 끝내지 않은 쪽지 전부. 이미 올린 것도 들어 있다. */
    fun openNotes(): List<Note> = links().flatMap { it.notes }.filterNot { it.child }.sortedBy { it.at }

    /** PC와 어디까지 주고받았는지. 아직 올리지 못한 글, 올렸지만 PC에 들어가지 않은 글, PC에서 고르기를 기다리는 글의 이름이다. */
    fun standing(): Standing {
        val shelf = load()
        val asks = asks(shelf)
        val names = shelf.projects.associate { it.id to it.name } + shelf.materials.associate { it.id to it.name } + shelf.specs.associate { it.id to it.name }
        val links = linkList() + activeMarkFiles().map { Triple(PROJECT, it.nameWithoutExtension, markLink(it.nameWithoutExtension)) }
        fun names(pick: (String, Link) -> Boolean) = links.filter { (_, id, link) -> pick(id, link) }
            .mapNotNull { (type, id, link) -> names[id] ?: link.told?.let { nameOf(type, it) } }.distinct()
        return Standing(
            unsent = names { _, link -> link.notes.any { it.id !in link.sent } },
            waiting = names { id, link -> asks.none { it.id == id } && link.notes.isNotEmpty() && link.notes.all { it.id in link.sent } },
            choosing = asks,
        )
    }

    private fun nameOf(type: String, json: JsonObject) = if (type == PROJECT) Project(json).name else LISTS.first { it.item == type }.nameOf(json)

    // ---------- 고르기 ----------
    /** PC와 핸드폰에서 다르게 고친 칸. PC가 꺼져 있어도, 마지막으로 본 PC의 글과 견주어 미리 알려 준다. */
    private fun asks(shelf: Shelf): List<Ask> {
        if (connection == null) return emptyList()
        val lists = LISTS.associateWith(::baseList)
        return linkList().flatMap { (type, id, link) ->
            val mine = when (type) {
                PROJECT -> shelf.projects.find { it.id == id }?.json
                MATERIALS.item -> shelf.materials.find { it.id == id }?.json
                else -> shelf.specs.find { it.id == id }?.json
            } ?: return@flatMap emptyList()
            val theirs = if (type == PROJECT) baseProject(id) else lists.getValue(LISTS.first { it.item == type })[id]
            if (link.notes.isEmpty()) return@flatMap emptyList()
            fun JsonObject.part(qid: String) = if (qid.isEmpty()) this else objects("questions").find { it.text("id") == qid }
            fun gone(qid: String, lost: List<Pair<String, String>>) = Ask(kindOf(type), id, qid, "", nameOf(type, mine), mine.part(qid)?.text("title").takeIf { qid.isNotEmpty() }.orEmpty(), JsonNull,
                json(lost.mapNotNull { (q, field) -> mine.part(q)?.text(field)?.trim()?.ifEmpty { null } }.joinToString("\n\n")), Ask.Reason.Gone,
                locked = qid.isNotEmpty() && theirs != null && Project(theirs).status.isSubmitted)
            if (link.missing) return@flatMap link.lost.let { if (it.isEmpty()) emptyList() else listOf(gone("", it)) }
            if (theirs == null) return@flatMap emptyList()
            val order = mine.objects("questions").map { it.text("id") }
            link.notes.mapTo(LinkedHashSet()) { it.question }.sortedBy(order::indexOf).flatMap inside@{ qid ->
                val a = mine.part(qid) ?: return@inside emptyList()
                val b = theirs.part(qid) ?: return@inside link.lost.filter { it.first == qid }
                    .takeIf { it.isNotEmpty() }?.let { listOf(gone(qid, it)) }.orEmpty()
                fun ask(field: String, reason: Ask.Reason) = Ask(kindOf(type), id, qid, field, nameOf(type, mine), a.text("title").takeIf { qid.isNotEmpty() }.orEmpty(),
                    b[field] ?: JsonNull, a[field] ?: JsonNull, reason, if (type == SPECS.item) Spec(a).kind else null)
                val fields = link.notes.filter { it.question == qid }.flatMap { it.after.keys }.distinct()
                    .filterNot { it.endsWith("Rich") || it == "pinned" || it == "archivedAt" || (qid.isNotEmpty() && it == "status") }
                val open = fields.mapNotNull { field -> link.asks(qid, field, b[field] ?: JsonNull)?.let { field to it } }
                if (open.any { it.second == "gone" }) return@inside listOf(gone(qid, link.lost.filter { it.first == qid }))
                open.filterNot { (field) -> same(a[field], b[field]) }.map { (field, why) ->
                    ask(field, when { qid.isNotEmpty() && field in LOCKED && Project(theirs).status.isSubmitted -> Ask.Reason.Submitted; why == "photo" -> Ask.Reason.Photo; else -> Ask.Reason.Both })
                }
            }
        }.sortedByDescending { it.kind == TrashKind.Project }
    }

    /**
     * 어느 글로 할지 고른다. 고르지 않은 글도 지난 글이나 휴지통에 남는다.
     * 그 사이에 글이 바뀌어 [ask]가 보여 준 것과 다르면 아무것도 하지 않고 거짓을 돌려준다.
     */
    fun choose(ask: Ask, phone: Boolean): Boolean {
        val to = connection ?: return false
        writeNotes()
        val now = asks(load()).find { it.key == ask.key && same(it.pc, ask.pc) && same(it.phone, ask.phone) && it.reason == ask.reason } ?: return false
        if (phone && now.locked) return false
        val type = typeOf(ask.kind)
        var link = link(type, ask.id) ?: return false
        val qid = ask.questionId
        val ids = idsOf(type, ask.id) + if (qid.isEmpty()) emptyList() else listOf("questionId" to qid)
        val list = LISTS.find { it.item == type }
        val mine = (if (list == null) readProject(ask.id)?.json else readList(list).find { it.text("id") == ask.id }) ?: return false
        fun JsonObject.part(q: String = qid) = if (q.isEmpty()) this else objects("questions").find { it.text("id") == q }
        fun JsonObject.put(part: JsonObject) = if (qid.isEmpty()) part else with("questions" to objects("questions").map { if (it.text("id") == qid) part else it })
        val a = mine.part() ?: return false
        fun pick(field: String, pc: JsonElement?, q: String = qid) = Change("${if (q.isEmpty()) type else "question"}.choose", idsOf(type, ask.id) + if (q.isEmpty()) emptyList() else listOf("questionId" to q),
            pc ?: JsonNull, mine.part(q)?.get(field) ?: JsonNull, listOf("of" to link.notes.lastOrNull { it.question == q && it.what != "choose" && field in it.after }?.id,
                "field" to field, "use" to if (phone) "phone" else "now", "rich" to mine.part(q)?.get(field + "Rich")))

        if (now.reason == Ask.Reason.Gone) {
            when {
                // 버리면 PC에서도 더 묻지 않는다.
                !phone && qid.isNotEmpty() -> { drop(ask.id, qid); save(Project(mine).let { p -> p.withQuestions(p.questions.filterNot { it.id == qid }) }) }
                !phone -> if (list == null) deleteProject(ask.id) else { toss(list, ask.id); deleteItem(list, ask.id) }
                // PC에서 뺀 문항을 핸드폰의 글로 다시 넣는다.
                qid.isNotEmpty() -> writeJson(linkFile(type, ask.id), link.copy(told = link.told?.let { t -> t.with("questions" to t.objects("questions").filterNot { it.text("id") == qid }) }).toJson())
                // PC의 휴지통에서 꺼내고, 핸드폰에서 고친 칸은 핸드폰의 글로 바꾼다.
                else -> {
                    val seen = (if (list == null) baseProject(ask.id) else baseList(list)[ask.id]) ?: mine
                    val fields = link.notes.filter { it.what == "content" || it.what == "update" }.flatMap { n -> (link.choosing[n.id] ?: n.after.keys).filterNot { it.endsWith("Rich") }.map { n.question to it } }
                        .distinct().filter { (q, _) -> mine.part(q) != null }
                    link = link.add(listOf(Change("$type.restore", ids, JsonNull, link.told ?: mine)) + fields.map { (q, field) -> pick(field, seen.part(q)?.get(field), q) }, link.told ?: mine, to, clock())
                    writeJson(linkFile(type, ask.id), link.copy(back = link.notes.last { it.what == "restore" }.id).toJson())
                }
            }
            writeNotes()
            return true
        }
        if (phone) {
            link = link.add(listOf(pick(ask.field, now.pc)), link.told ?: mine, to, clock())
        } else {
            val seen = ((if (list == null) baseProject(ask.id) else baseList(list)[ask.id]) ?: return false).part() ?: return false
            // 글과 짝인 칸(서식, 첨삭)도 함께 PC의 것으로 바꾼다.
            fun JsonObject.follow() = JsonObject(LinkedHashMap(this).also { out -> for (k in listOf(ask.field) + FOLLOWS[ask.field].orEmpty()) seen[k]?.let { v -> out[k] = v } ?: out.remove(k) })
            // 저장을 먼저 한다. 도중에 꺼지면 다시 묻는다.
            if (list == null) {
                if (ask.field == "content") keep(ask.id, qid, a.text("content"), "guard", "PC 글로 바꾸기 직전 핸드폰의 글") else archive(Project(mine), "conflict-mine", "PC 글로 바꾸기 직전 핸드폰의 글")
                save(Project(mine.put(a.follow())))
            } else {
                appendLine(File(trashDir, list.trash), obj("t" to clock(), list.item to list.copy(a, "핸드폰에서 고친 것", clock())).stringify())
                saveItem(list, a.follow())
            }
            link = link.add(listOf(pick(ask.field, now.pc)), link.told?.let { t -> t.part()?.let { t.put(it.follow()) } } ?: mine, to, clock())
        }
        writeJson(linkFile(type, ask.id), link.toJson())
        writeNotes()
        return true
    }

    /** 이 쪽지들은 올렸다. PC판이 처리했다고 알려 줄 때까지는 핸드폰에도 그대로 둔다. */
    fun markSent(ids: Set<String>) {
        for (file in noteFiles()) {
            val link = Link.from(readJson(file) as? JsonObject ?: continue)
            val sent = link.sent + link.notes.map { it.id }.filter(ids::contains)
            if (sent != link.sent) writeJson(file, link.copy(sent = sent).toJson())
        }
    }

    /**
     * PC판에서 만든 전체 백업(ZIP)을 핸드폰의 글과 합친다. 핸드폰에서 고친 글은 덮어쓰지 않는다.
     * 양쪽에서 모두 고친 글은 핸드폰의 글을 그대로 두고, PC의 글은 '지난 글'에 넣는다.
     */
    fun importBackup(zip: File): ImportResult {
        val backup = readBackup(zip)
        val copy = backup.copy
        // 드라이브를 잠시 끊어 두었어도 다음에 비교할 기준은 보존한다. PC 백업에 없는 글을 지워서는 안 된다.
        val phone = copy.phone ?: return receive(copy, fromPc = !connectionFile.exists())
        // 핸드폰의 백업. 빈 핸드폰이면 연동 기록까지 되살리고, 아니면 없는 글만 더한다.
        val fresh = !connectionFile.exists() && !importBase.exists() && noteFiles().isEmpty() && markFiles().isEmpty() &&
            load() == Shelf() && historyDir.walk().none { it.isFile } && trashDir.walk().none { it.isFile }
        val result = receive(copy, fromPc = false)
        restoreArchive(backup, result)
        if (fresh) {
            // 쪽지와 기준을 다 읽은 뒤 연결을 마지막에 연다. 서로 다른 폴더의 기록이 섞인 백업은 글만 살린다.
            for ((name, bytes) in phone) if (name != "connection.json") writeAtomic(File(root, "../$name").canonicalFile, bytes)
            val saved = phone["connection.json"]?.let(::parse) as? JsonObject
            val folder = saved?.text("folderId").orEmpty()
            val queued = queuedFolders()
            if (folder.isNotBlank() && queued.any { it != folder }) setApart()
            else if (saved != null || queued.isNotEmpty() || importBase.exists() || linkList().isNotEmpty()) {
                writeJson(connectionFile, saved ?: JsonNull)
            }
        }
        return result
    }

    /** 휴지통을 되살릴 때는 PC에 삭제를 요청하지 않는다. 같은 시각에 다른 글을 버렸어도 둘 다 꺼낼 수 있게 한다. */
    private fun restoreArchive(backup: Backup, result: ImportResult) {
        // 아직 PC에 알리지 못한 삭제라면 지금 휴지통에 있는 글을 가리키게 한다. 백업 파일 쪽이 더 최근일 수도 있다.
        val previous by lazy { trash().groupBy { it.kind to it.id } }
        fun rememberDeletion(type: String, id: String) {
            val pending = link(type, id) ?: return
            if (pending.gone != HERE || pending.trashKey != null) return
            val key = previous[kindOf(type) to id]?.firstOrNull()?.key.orEmpty()
            writeJson(linkFile(type, id), pending.copy(trashKey = key).toJson())
        }
        val deletedIds = backup.trash.values.mapTo(HashSet()) { it.text("id") }
        for (pid in (deletedIds + backup.versions.keys) - backup.copy.projects.keys) {
            mergeHistory(pid, backup.copy, fromPc = false)
        }
        for ((pid, versions) in backup.versions) for ((id, version) in versions) {
            val file = File(versionsDir(pid), "$id.json")
            if (file.exists()) continue
            writeJson(file, version)
            result.restoredVersions++
        }
        if (deletedIds.isNotEmpty()) {
            val known = trashDir.listFiles().orEmpty().filter { TRASH_PROJECT.matchEntire(it.name)?.groupValues?.get(1) in deletedIds }
                .mapNotNullTo(HashSet()) { readJson(it) as? JsonObject }
            for ((name, project) in backup.trash) {
                val id = project.text("id")
                if (readProject(id)?.json == project || !known.add(project)) continue
                rememberDeletion(PROJECT, id)
                var file = File(trashDir, name)
                var at = stampTime(name)
                while (file.exists()) file = File(trashDir, "project-$id-${STAMP.format(Instant.ofEpochMilli(++at))}.json")
                writeJson(file, project)
                result.restoredTrash++
            }
        }
        for (list in LISTS) {
            val rows = backup.lists[list.item] ?: continue
            val live = readList(list).toHashSet()
            val old = trashLines(list).mapNotNull { it.second }
            val known = old.mapTo(HashSet()) { it.with("t" to null) }
            val keys = old.mapNotNullTo(HashSet()) { trashItem(list, it)?.key }
            for (row in rows) {
                val item = trashItem(list, row) ?: continue
                if (item.json in live || !known.add(row.with("t" to null))) continue
                rememberDeletion(list.item, item.id)
                var at = item.deletedAt
                while (!keys.add("$at-${item.id}")) at++
                appendLine(File(trashDir, list.trash), row.with("t" to at).stringify())
                result.restoredTrash++
            }
        }
    }

    /** PC의 글을 받아 핸드폰의 글과 합친다. 다 읽은 [PcCopy]만 받으므로 중간에 끊긴 글을 합치는 일은 없다. */
    fun receive(pc: PcCopy): ImportResult = receive(pc, fromPc = true)

    private fun receive(copy: PcCopy, fromPc: Boolean): ImportResult {
        val pc = copy
        val result = ImportResult()
        val there = if (fromPc) "PC" else "백업"
        val connected = fromPc && connection != null
        // 고친 글을 먼저 쪽지로 적어, 합친 뒤에도 무엇을 고쳤는지 잃지 않는다.
        if (connected) writeNotes()
        val baseIds = if (fromPc) File(importBase, "projects").list().orEmpty().map { it.removeSuffix(".json") }.filter(::isSafeId) else emptyList()
        // 핸드폰에서 버렸거나 방금 되돌린 글은 PC에 잠시 없는 것이 당연하다. PC에서 버린 것으로 잘못 알지 않게 기준에서 뺀다.
        // 되돌렸다는 말을 PC가 받고 하루가 지나도 보이지 않으면, PC에서 다시 버린 것이다.
        fun late(link: Link) = pc.handled[link.back]?.let { clock() - it.at > DAY_LONG } == true
        fun away(type: String, id: String) = isSafeId(id) && link(type, id)?.let { it.gone.isNotEmpty() || (it.back.isNotEmpty() && !late(it)) } == true
        fun again(type: String) = if (!fromPc) emptyMap() else linkList().filter { (t, _, link) -> t == type && link.gone.isEmpty() && link.told != null && late(link) }.associate { (_, id, link) -> id to link.told!! }
        val raw = again(PROJECT) + baseIds.filterNot { away(PROJECT, it) }.associateWith(::baseProject)
        val lists = listOf(MATERIALS to pc.materials, SPECS to pc.specs)
        val seenLists = lists.associate { (list, _) -> list to if (fromPc) baseList(list) else emptyMap() }
        val rawLists = seenLists.mapValues { (list, base) -> again(list.item) + base.filterKeys { !away(list.item, it) } }
        // 겹치는 글이 하나도 없으면 다른 사람의 글이거나 비어 있는 폴더다. 그것을 보고 핸드폰의 글을 치우지 않는다.
        val pcIds = pc.projects.keys + pc.materials.orEmpty().map { it.text("id") } + pc.specs.orEmpty().map { it.text("id") }
        val mayRemove = (baseIds + seenLists.values.flatMap { it.keys }).any { it in pcIds || pc.binned?.contains(it) == true }

        fun linkOf(type: String, id: String, base: JsonObject?) = if (fromPc) link(type, id) ?: Link(base) else Link(null)
        fun handled(link: Link, theirs: JsonObject) = if (link.notes.isEmpty()) pc.handled else pc.handled - link.early(theirs, pc.handled, clock())
        fun Link.chosen() = notes.any { n -> pc.handled[n.id]?.let { h ->
            h.result == Handled.Result.Chosen || (h.existed && h.result == Handled.Result.Applied) ||
                choosing[n.id]?.let { !h.keep.containsAll(it) } == true
        } == true }
        /** 버렸다가 되돌리는 중이면, 버릴 때 PC에 있던 글 */
        fun Link.returning() = notes.find { it.id == back }?.next as? JsonObject
        /** 핸드폰에서 버렸는데 PC에 남아 있거나 되살아났다. 버릴 때의 모습으로 꺼내 놓고 PC의 글과 합친다. */
        fun bringBack(type: String, id: String, link: Link): JsonObject? {
            val told = link.told.takeIf { link.gone.isNotEmpty() } ?: return null
            if (pc.handled[link.gone]?.result == Handled.Result.Chosen) result.returned += nameOf(type, told)
            return told
        }

        val trashed = trash().filter { it.kind == TrashKind.Project }.mapTo(HashSet()) { it.id }
        for ((id, theirs) in pc.projects) {
            val link = linkOf(PROJECT, id, raw[id]).withQuestionResults(pc.handled)
            val (base, left) = link.settle(raw[id] ?: link.returning(), handled(link, theirs))
            mergeHistory(id, pc, fromPc)
            var mine = readProject(id)
            if (mine == null && link.hides(theirs, pc.handled, clock())) { saveLink(PROJECT, id, left, theirs); continue }
            if (mine == null) bringBack(PROJECT, id, link)?.let { mine = Project(it); writeJson(projectFile(id), it); result.added++ }
            if (mine == null) {
                // 핸드폰에서 지운 지원서는 PC에서 그 뒤로 고친 경우에만 다시 꺼낸다.
                if (id in trashed && base != null && base.projectContent() == theirs.projectContent()) continue
                writeJson(projectFile(id), theirs)
                backup("project-$id.json", theirs)
                if (fromPc) saveLink(PROJECT, id, left.copy(told = theirs).merged(theirs, pc.handled), theirs)
                result.added++
                continue
            }
            val merged = mergeProject(base, link.told, mine.json, theirs, left.takeIf { connected }) { left.hides(it, theirs, pc.handled) }
            left.dropped.keys.filter { left.hides(it, theirs, pc.handled) == false && pc.handled[left.dropped[it]]?.result == Handled.Result.Chosen }.forEach { q ->
                result.returned += "${Project(merged.json).name} · ${Project(theirs).question(q)?.title.orEmpty()}".trimEnd(' ', '·')
            }
            // 핸드폰이 전에 보낸 글이 PC에 반영된 것이면 겹친 것이 아니다.
            val conflicts = merged.conflicts.filterNot { q -> link.notes.any { it.kind == "question.content" && it.json.text("questionId") == q.id && it.next == json(q.content) } }
            if (conflicts.isNotEmpty()) {
                archive(Project(theirs), "conflict-server", "가져오기 충돌 · ${there}에 있던 글")
                for (q in conflicts) keep(id, q.id, q.content, "guard", "${there}에 있던 글")
                result.conflicts += conflicts.map { Conflict(Project(merged.json).name, it.title) }
            }
            if (merged.json.content() != mine.json.content()) {
                // PC의 글로 바뀌는 답변은 핸드폰의 글을 지난 글로 남기고 바꾼다.
                if (link.chosen()) archive(mine, "conflict-mine", "연동 충돌 · 핸드폰에 있던 글")
                for (q in mine.questions) if (Project(merged.json).question(q.id)?.content != q.content) keep(id, q.id, q.content, "guard", "PC 글로 바뀌기 직전 핸드폰의 글")
                save(Project(merged.json)); result.updated++
            }
            if (fromPc) saveLink(PROJECT, id, left.copy(told = merged.told).merged(theirs, pc.handled), theirs)
        }
        // PC에서 지웠고 핸드폰에서 손대지 않은 지원서는 핸드폰에서도 휴지통으로 옮긴다.
        if (mayRemove) for (file in projectFiles()) {
            val id = file.nameWithoutExtension
            val seen = raw[id] ?: continue
            if (id in pc.projects || pc.binned?.contains(id) == false) continue
            val missing = connected && link(PROJECT, id)?.notes.orEmpty().isNotEmpty()
            val (base, left) = linkOf(PROJECT, id, seen).settle(seen, pc.handled)
            if (left.notes.isEmpty() && (connected || readProject(id)?.json?.projectContent() == base?.projectContent())) {
                trashProject(id); result.removed++
                // 핸드폰에서 도로 꺼내면 PC에서도 꺼낼 수 있게 적어 둔다.
                writeJson(linkFile(PROJECT, id), Link(base ?: seen, gone = THERE, dropped = left.dropped).toJson())
            } else if (missing) writeJson(linkFile(PROJECT, id), left.lostThere().toJson())
        }

        for ((list, theirs) in lists) {
            if (theirs == null) continue
            val base = rawLists.getValue(list)
            val mine = readList(list)
            val mineById = mine.associateBy { it.text("id") }
            val gone = trash().filter { it.kind == list.kind }.mapTo(HashSet()) { it.id }
            val links = mutableListOf<Triple<String, Link, JsonObject>>()
            val fromTheirs = theirs.flatMap { b ->
                val id = b.text("id"); var a = mineById[id]
                if (!isSafeId(id)) return@flatMap listOf(a ?: b)
                val link = linkOf(list.item, id, base[id])
                val (o, left) = link.settle(base[id] ?: link.returning(), handled(link, b))
                if (a == null && link.hides(b, pc.handled, clock())) { saveLink(list.item, id, left, b); return@flatMap emptyList() }
                if (a == null) bringBack(list.item, id, link)?.let { a = it; result.added++ }
                if (a == null) {
                    if (id in gone && o != null && o.content() == b.content()) return@flatMap emptyList()
                    links += Triple(id, left.copy(told = b).merged(b, pc.handled), b); result.added++
                    return@flatMap listOf(b)
                }
                val m = mergeItem(o, link.told, a, b, left.takeIf { connected })
                links += Triple(id, left.copy(told = m.told).merged(b, pc.handled), b)
                if (m.json.content() != a.content()) {
                    result.updated++
                    // 지난 글이 없는 소재와 스펙은, PC가 고른 글로 바뀔 때 핸드폰의 글을 휴지통에 한 장 남긴다.
                    if (link.chosen()) appendLine(File(trashDir, list.trash), obj("t" to clock(), list.item to list.copy(a, "핸드폰에서 고친 것", clock())).stringify())
                }
                if (!m.clashed) return@flatMap listOf(m.json)
                result.conflicts += Conflict(list.nameOf(a), "")
                // 이어져 있으면 PC의 글은 PC에 그대로 있고, 핸드폰의 글은 쪽지로 간다. 백업 파일이면 PC의 글을 한 장 더 둔다.
                if (connected) listOf(m.json) else listOf(m.json, list.copy(b, "${there}에 있던 것", clock()))
            }
            val theirIds = theirs.mapTo(HashSet()) { it.text("id") }
            val removed = if (!mayRemove) emptyList() else mine.map { it.text("id") }.filter { id ->
                if (id in theirIds || id !in base) return@filter false
                val (seen, left) = linkOf(list.item, id, base[id]).settle(base[id], pc.handled)
                if (connected && left.notes.isNotEmpty()) writeJson(linkFile(list.item, id), left.lostThere().toJson())
                left.notes.isEmpty() && (connected || seen?.content() == mineById.getValue(id).content())
            }
            for (id in removed) { deleteItem(list, id); writeJson(linkFile(list.item, id), Link(base.getValue(id), gone = THERE).toJson()); result.removed++ }
            val merged = mine.filter { it.text("id") !in theirIds && it.text("id") !in removed } + fromTheirs
            if (merged != mine) writeList(list, merged)
            if (fromPc) for ((id, link, b) in links) saveLink(list.item, id, link, b)
        }
        if (!fromPc) return result
        // PC에서 이미 버린 문항·지원서에 대한 표시 쪽지도 처리 결과를 받으면 전송을 마친다.
        for (queue in markFiles()) {
            val pid = queue.nameWithoutExtension
            if (pid !in pc.projects) settleMarks(pid, pc)
        }

        // 핸드폰에서 버린 글이 PC에서도 사라졌다. 휴지통에서 도로 꺼낼 수 있는 동안만 기억한다.
        for ((type, id, link) in linkList()) {
            // 연동 기준이 없어도 PC가 같은 번호를 휴지통에서 찾았다고 명시한 경우에만 옮긴다.
            // 새로 고친 글이 아직 대기 중이거나 드라이브에서 파일 하나만 빠졌을 때는 그대로 둔다.
            if (connected && id !in pcIds && link.gone.isEmpty() && link.notes.size == 1) {
                val note = link.notes.single()
                val receipt = pc.handled[note.id]
                if (note.kind == "$type.create" && receipt?.existed == true && receipt.reason == "gone" &&
                    receipt.result == Handled.Result.Applied) {
                    val list = lists.firstOrNull { it.first.item == type && it.second != null }?.first
                    if (type == PROJECT && pc.binned?.contains(id) != false && projectFile(id).isFile) trashProject(id)
                    else if (list != null && readList(list).any { it.text("id") == id }) deleteItem(list, id)
                    else continue
                    writeJson(linkFile(type, id), Link(null, gone = THERE).toJson())
                    result.removed++
                    continue
                }
            }
            if (link.gone.isEmpty() || link.gone == HERE || id in pcIds || (type != PROJECT && lists.first { it.first.item == type }.second == null)) continue
            val left = link.settle(null, pc.handled).second
            val done = left.notes.isEmpty() && (left.gone == THERE || left.gone in pc.handled)
            if (done && trash().none { it.kind == kindOf(type) && it.id == id }) linkFile(type, id).delete()
            else if (left != link) writeJson(linkFile(type, id), left.toJson())
        }

        // 다 합친 뒤에야 기준을 바꾼다. 중간에 꺼지면 다음에 처음부터 다시 합친다.
        // PC에서 고르기를 기다리는 글은 PC에서 지워졌어도 기준을 남긴다. 고른 뒤에 핸드폰에서도 정리할 수 있다.
        fun waiting(type: String, id: String) = isSafeId(id) && link(type, id)?.notes.orEmpty().isNotEmpty()
        for ((id, json) in pc.projects) {
            val asked = link(PROJECT, id)?.notes.orEmpty().mapTo(HashSet()) { it.json.text("questionId") }
            val here = json.objects("questions").mapTo(HashSet()) { it.text("id") }
            val gone = raw[id]?.objects("questions").orEmpty().filter { it.text("id") in asked && it.text("id") !in here }
            writeJson(File(importBase, "projects/$id.json"), if (gone.isEmpty()) json else json.with("questions" to json.objects("questions") + gone))
        }
        if (mayRemove) File(importBase, "projects").listFiles().orEmpty().map { it to it.nameWithoutExtension }
            .filter { (_, id) -> id !in pc.projects && pc.binned?.contains(id) != false && !waiting(PROJECT, id) }.forEach { (file, _) -> file.delete() }
        for ((list, theirs) in lists) if (theirs != null) {
            val here = theirs.mapTo(HashSet()) { it.text("id") }
            val left = seenLists.getValue(list).values.filter { it.text("id") !in here && (!mayRemove || waiting(list.item, it.text("id"))) }
            writeJson(File(importBase, list.file), JsonArray(theirs + left))
        }
        return result
    }

    /** 핸드폰의 글 전부를 PC판 전체 백업과 같은 모양의 ZIP으로 묶는다. 연동 기록은 phone 폴더에 따로 넣는다. */
    fun exportBackup(out: OutputStream) = ZipOutputStream(out).use { zip ->
        fun put(name: String, write: (OutputStream) -> Unit) { zip.putNextEntry(ZipEntry(name)); write(zip); zip.closeEntry() }
        fun files(dir: File) = dir.walk().filter { it.isFile && !it.name.endsWith(".tmp") }.sortedBy { it.path }
        for (file in files(root)) put("data/" + file.relativeTo(root).invariantSeparatorsPath) { o -> file.inputStream().use { it.copyTo(o) } }
        val saved = connection?.let { obj("folderId" to it.folderId, "device" to it.device) }
            ?: linked?.text("last")?.takeIf { it.isNotBlank() }?.let { obj("folderId" to "", "device" to "", "last" to it) }
        put("phone/connection.json") { o -> o.write(json(saved).stringify().toByteArray()) }
        for (dir in listOf(importBase, notesDir)) for (file in files(dir)) put("phone/" + file.relativeTo(root.canonicalFile.parentFile).invariantSeparatorsPath) { o -> file.inputStream().use { it.copyTo(o) } }
    }

    private fun settleMarks(pid: String, pc: PcCopy): List<Note> {
        val queue = markLink(pid)
        if (queue.notes.isEmpty()) return emptyList()
        val left = queue.notes.filterIndexed { i, note ->
            val receipt = pc.handled[note.id] ?: return@filterIndexed true
            val expected = receipt.mark ?: return@filterIndexed false
            if (clock() - receipt.at > DAY_LONG) return@filterIndexed false
            // 같은 글을 연달아 바꿨다면 가장 마지막 응답의 값만 기다린다.
            if (queue.notes.drop(i + 1).any { it.question == note.question && it.json["content"] == note.json["content"] }) return@filterIndexed false
            val remote = pc.marks[pid]?.get(note.question)?.get(expected.text("id")) as? JsonObject
                ?: return@filterIndexed receipt.markRevision != 0L && pid in pc.projects
            // 별표를 켰다가 끄면 처리 전과 같은 값이 된다. PC의 표시 번호로 뒤늦게 온 파일을 구별한다.
            receipt.markRevision?.let { return@filterIndexed remote.number("revision") < it }
            fun sameMark(v: JsonObject) = remote.text("name") == v.text("name") && remote.flag("starred") == v.flag("starred")
            // 지금 값이 처리 전 값이면 아직 옛 파일이다. 다른 값이면 PC에서 그 뒤에 고친 것이다.
            !sameMark(expected) && queue.notes.take(i + 1).any {
                it.question == note.question && it.json["content"] == note.json["content"] && sameMark(it.base as JsonObject)
            }
        }
        if (left.size != queue.notes.size) {
            if (left.isEmpty()) markQueue(pid).delete()
            else writeJson(markQueue(pid), queue.copy(notes = left, sent = left.map { it.id }.intersect(queue.sent)).toJson())
        }
        return left
    }

    private fun mergeHistory(pid: String, pc: PcCopy, fromPc: Boolean) {
        val files = pc.history[pid].orEmpty()
        val marks = pc.marks[pid].orEmpty()
        val waiting = if (fromPc) settleMarks(pid, pc).groupBy { it.question } else emptyMap()
        for (qid in files.keys + marks.keys + waiting.keys) {
            val lines = files[qid].orEmpty().map { HistoryLine(it) }
            val file = historyFile(pid, qid)
            val mine = readLines(file).map { HistoryLine(it) }
            val local = indexHistory(mine)
            val remote = indexHistory(lines)
            // PC의 옛 기록이 앞에 끼어들어도 기존 표시의 번호를 뺏지 않는다.
            val reserved = local.values.mapTo(mutableSetOf()) { it.id }
            val fresh = lines.mapNotNull { line ->
                val body = line.body ?: return@mapNotNull null
                if (body in local) return@mapNotNull null
                if (line.row?.text("id") in reserved) line.withId(legacyId(body)) else line
            }
            val all = if (fresh.isEmpty()) mine else {
                val combined = (mine + fresh).sortedBy { it.at }
                writeAtomic(file, combined.joinToString("") { it.text + "\n" }.toByteArray())
                lastSnapshots.remove("$pid/$qid")
                duplicate.remove("$pid/$qid")
                combined
            }
            val open = waiting[qid].orEmpty()
            if (qid !in marks && open.isEmpty() && remote.values.none { it.name.isNotBlank() }) continue
            val old = marks(pid, qid)
            val next = mergeMarks(old, marks[qid] ?: obj(), if (all === mine) local else indexHistory(all),
                remote, open, pc.handled, keepExisting = !fromPc)
            if (old != next) writeJson(marksFile(pid, qid), next)
        }
    }

    // ---------- 파일 ----------
    private fun readJson(file: File): JsonElement? = if (file.exists()) parse(file.readBytes()) else null
    private fun parse(bytes: ByteArray): JsonElement? = runCatching { parseJson(bytes.toString(Charsets.UTF_8)) }.getOrNull()
    private fun writeJson(file: File, json: JsonElement) = writeAtomic(file, json.stringify(2).toByteArray())
    private fun backup(name: String, json: JsonElement) {
        // 사본을 못 만들어도 원본은 이미 저장됐다.
        runCatching { writeJson(File(File(backupsDir, DAY.format(Instant.ofEpochMilli(clock()).atZone(zone))), name), json) }
    }

    private fun writeAtomic(file: File, bytes: ByteArray) {
        val dir = file.parentFile!!
        if (!dir.isDirectory && !dir.mkdirs() && !dir.isDirectory) throw IOException("폴더를 만들지 못했어요: ${dir.name}")
        val tmp = File(dir, "${file.name}.${newId()}.tmp")
        try {
            FileOutputStream(tmp).use { it.write(bytes); it.fd.sync() }
            Files.move(tmp.toPath(), file.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
        } finally {
            tmp.delete()
        }
    }

    private fun appendLine(file: File, line: String) {
        val dir = file.parentFile!!
        if (!dir.isDirectory && !dir.mkdirs() && !dir.isDirectory) throw IOException("폴더를 만들지 못했어요: ${dir.name}")
        // 앞의 줄을 쓰다가 끊겼으면 새 줄에서 시작한다.
        val torn = file.length() > 0 && file.inputStream().use { it.channel.position(file.length() - 1); it.read() } != '\n'.code
        FileOutputStream(file, true).use { it.write(((if (torn) "\n" else "") + line + "\n").toByteArray()); it.fd.sync() }
    }

    private fun readLines(file: File) = if (file.exists()) file.readLines().filter(String::isNotBlank) else emptyList()

    private fun stamp(): String = STAMP.format(Instant.ofEpochMilli(clock()))
    private fun stampTime(name: String): Long = TRASH_PROJECT.matchEntire(name)?.groupValues?.get(2)?.let {
        runCatching { STAMP.parse(it, Instant::from).toEpochMilli() }.getOrNull()
    } ?: 0

    internal data class ListFile(val file: String, val item: String, val trash: String, val kind: TrashKind, val copyName: String) {
        fun nameOf(json: JsonObject) = if (kind == TrashKind.Material) Material(json).name else Spec(json).name
        fun isBlank(json: JsonObject) = if (kind == TrashKind.Material) Material(json).isBlank else Spec(json).isBlank
        fun copy(json: JsonObject, why: String, now: Long) = json.with("id" to newId(), copyName to "${nameOf(json)} ($why)", "updatedAt" to now)
    }

    companion object {
        private const val DAY_LONG = 86_400_000L
        private const val SNAPSHOT_GAP = 3 * 60_000L
        private val MATERIALS = ListFile("materials.json", "material", "materials-deleted.jsonl", TrashKind.Material, "title")
        private val SPECS = ListFile("specs.json", "spec", "specs-deleted.jsonl", TrashKind.Spec, "name")
        private val LISTS = listOf(MATERIALS, SPECS)
        /** 제출한 지원서에서 PC판이 바꾸지 않는 칸 */
        private val LOCKED = listOf("title", "prompt", "content", "limit")
        private val DAY = DateTimeFormatter.ofPattern("yyyy-MM-dd")
        private val STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH-mm-ss-SSS'Z'").withZone(ZoneOffset.UTC)
    }
}
