package io.github.baggychani.jasoseorab.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.MessageDigest
import java.time.Instant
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

/** 지난 글 한 장 */
data class Snapshot(val id: String, val at: Long, val type: String, val label: String, val content: String)

/**
 * 폰 안의 저장소. 폴더와 파일의 모양은 PC판의 data 폴더와 똑같다.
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
            if (lost > 50 && lost > before.length * 0.3) keep(id, q.id, before, "guard", "대량 삭제 직전 자동 보관")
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

    fun deleteProject(id: String): TrashItem {
        val project = readProject(id) ?: error("없는 지원서")
        val file = File(trashDir, "project-$id-${stamp()}.json")
        trashDir.mkdirs()
        Files.move(projectFile(id).toPath(), file.toPath(), ATOMIC_MOVE)
        return TrashItem(TrashKind.Project, file.name, project.json, stampTime(file.name))
    }

    // ---------- 소재와 스펙 ----------
    fun save(material: Material) = saveItem(MATERIALS, material.json)
    fun save(spec: Spec) = saveItem(SPECS, spec.json)
    fun deleteMaterial(id: String) = deleteItem(MATERIALS, id)
    fun deleteSpec(id: String) = deleteItem(SPECS, id)

    /** 아무것도 쓰지 않고 닫은 새 메모. 휴지통에도 남기지 않는다. */
    fun discard(material: Material) { if (material.isBlank) writeList(MATERIALS, readList(MATERIALS).filterNot { it.text("id") == material.id }) }
    fun discard(spec: Spec) { if (spec.isBlank) writeList(SPECS, readList(SPECS).filterNot { it.text("id") == spec.id }) }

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
    fun trash(): List<TrashItem> {
        val projects = trashDir.listFiles().orEmpty().mapNotNull { f ->
            if (!TRASH_PROJECT.matches(f.name)) return@mapNotNull null
            (parse(f.readBytes()) as? JsonObject)?.let { TrashItem(TrashKind.Project, f.name, it, stampTime(f.name)) }
        }
        val items = LISTS.flatMap { list ->
            val live = readList(list).mapTo(HashSet()) { it.text("id") }
            trashLines(list).mapNotNull { (_, json) -> json?.let { trashItem(list, it) } }.filter { it.id !in live }
        }
        return (projects + items).sortedByDescending { it.deletedAt }
    }

    private fun trashItem(list: ListFile, line: JsonObject): TrashItem? {
        val item = line[list.item] as? JsonObject ?: return null
        val t = line.number("t")
        return if (item.text("id").isEmpty()) null else TrashItem(list.kind, "$t-${item.text("id")}", item, t)
    }

    private fun trashLines(list: ListFile): List<Pair<String, JsonObject?>> = readLines(File(trashDir, list.trash)).map { it to (parse(it.toByteArray()) as? JsonObject) }

    fun restore(item: TrashItem) {
        when (item.kind) {
            TrashKind.Project -> {
                val file = File(trashDir, trashName(item.key))
                check(!projectFile(item.id).exists()) { "같은 지원서가 이미 있어요." }
                projectsDir.mkdirs()
                Files.move(file.toPath(), projectFile(item.id).toPath(), ATOMIC_MOVE)
            }
            else -> {
                val list = LISTS.first { it.kind == item.kind }
                if (readList(list).none { it.text("id") == item.id }) saveItem(list, item.json)
                dropTrashLine(list, item.key)
            }
        }
    }

    /** 휴지통에서도 완전히 지운다. 날짜별 백업은 그대로 둔다. */
    fun purge(item: TrashItem) {
        when (item.kind) {
            TrashKind.Project -> {
                val file = File(trashDir, trashName(item.key))
                if (file.exists() && !file.delete()) throw IOException("지우지 못했어요.")
                if (!projectFile(item.id).exists() && trash().none { it.kind == TrashKind.Project && it.id == item.id }) File(historyDir, item.id).deleteRecursively()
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

    fun history(pid: String, qid: String): List<Snapshot> = readLines(historyFile(pid, qid)).mapNotNull { line ->
        (parse(line.toByteArray()) as? JsonObject)?.let { Snapshot(it.text("id"), it.number("t"), it.text("type"), it.text("label"), it.text("content")) }
    }

    private val lastSnapshots = HashMap<String, Snapshot?>()
    private fun lastSnapshot(pid: String, qid: String): Snapshot? = lastSnapshots.getOrPut("$pid/$qid") { history(pid, qid).lastOrNull() }

    /** 마지막으로 남긴 글과 다를 때만 지난 글로 남긴다. */
    fun keep(pid: String, qid: String, content: String, type: String, label: String) {
        val last = lastSnapshot(pid, qid)
        if (last?.content == content || (last == null && content.isBlank())) return
        append(pid, qid, content, type, label)
    }

    private fun append(pid: String, qid: String, content: String, type: String, label: String) {
        val snap = Snapshot(newId(), clock(), type, label, content)
        appendLine(historyFile(pid, qid), obj("id" to snap.id, "t" to snap.at, "type" to type, "label" to label, "content" to content).stringify())
        lastSnapshots["$pid/$qid"] = snap
    }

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
        val hash = MessageDigest.getInstance("SHA-256").digest(project.json.stringify().toByteArray()).joinToString("") { "%02x".format(it) }
        val id = "$type-${hash.take(32)}"
        val file = File(versionsDir(project.id), "$id.json")
        if (!file.exists()) writeJson(file, obj("id" to id, "t" to clock(), "type" to type, "label" to label, "project" to project.json))
    }

    // ---------- PC 글 가져오기 ----------
    private val importBase = File(root, "../pc-base").canonicalFile

    /**
     * PC판에서 만든 전체 백업(ZIP)을 폰의 글과 합친다. 폰에서 고친 글은 덮어쓰지 않는다.
     * 양쪽에서 모두 고친 글은 폰의 글을 그대로 두고, PC의 글은 '지난 글'에 넣는다.
     */
    fun importBackup(zip: File): ImportResult {
        val pc = readBackup(zip)
        val result = ImportResult()
        val baseProjects = pc.projects.keys.plus(projectFiles().map { it.nameWithoutExtension }).associateWith { id ->
            File(importBase, "projects/$id.json").takeIf(File::exists)?.readBytes()?.let(::parse) as? JsonObject
        }
        val trashed = trash().filter { it.kind == TrashKind.Project }.associateBy { it.id }

        for ((id, theirs) in pc.projects) {
            val mine = readProject(id)
            val base = baseProjects[id]
            mergeHistory(id, pc.history[id].orEmpty())
            if (mine == null) {
                // 폰에서 지운 지원서는 PC에서 그 뒤로 고친 경우에만 다시 꺼낸다.
                if (id in trashed && base != null && base.content() == theirs.content()) continue
                writeJson(projectFile(id), theirs)
                backup("project-$id.json", theirs)
                result.added++
                continue
            }
            val merged = mergeProject(base, mine.json, theirs)
            if (merged.conflicts.isNotEmpty()) {
                archive(Project(theirs), "conflict-server", "가져오기 충돌 · PC에 있던 글")
                for (q in merged.conflicts) keep(id, q.id, q.content, "guard", "PC에 있던 글")
                result.conflicts += merged.conflicts.map { Conflict(Project(merged.json).name, it.title) }
            }
            if (merged.json.content() != mine.json.content()) { save(Project(merged.json)); result.updated++ }
        }
        // PC에서 지웠고 폰에서 손대지 않은 지원서는 폰에서도 휴지통으로 옮긴다.
        for (file in projectFiles()) {
            val id = file.nameWithoutExtension
            val base = baseProjects[id] ?: continue
            if (id !in pc.projects && readProject(id)?.json?.content() == base.content()) { deleteProject(id); result.removed++ }
        }

        for ((list, theirs) in listOf(MATERIALS to pc.materials, SPECS to pc.specs)) {
            if (theirs == null) continue
            val base = (File(importBase, list.file).takeIf(File::exists)?.readBytes()?.let(::parse) as? JsonArray)?.filterIsInstance<JsonObject>().orEmpty()
            val mine = readList(list)
            val gone = trash().filter { it.kind == list.kind }.mapTo(HashSet()) { it.id }
            val merged = mergeList(base, mine, theirs, gone, list.copyName, clock())
            for (id in merged.removed) { deleteItem(list, id); result.removed++ }
            if (merged.items != mine) writeList(list, merged.items)
            result.added += merged.added
            result.updated += merged.updated
            result.conflicts += merged.conflicts.map { Conflict(it, "") }
        }

        // 다 합친 뒤에야 기준을 바꾼다. 중간에 꺼지면 다음에 처음부터 다시 합친다.
        for ((id, json) in pc.projects) writeJson(File(importBase, "projects/$id.json"), json)
        File(importBase, "projects").listFiles().orEmpty().filter { it.nameWithoutExtension !in pc.projects }.forEach(File::delete)
        pc.materials?.let { writeJson(File(importBase, MATERIALS.file), JsonArray(it)) }
        pc.specs?.let { writeJson(File(importBase, SPECS.file), JsonArray(it)) }
        return result
    }

    /** 폰의 글 전부를 PC판 전체 백업과 같은 모양의 ZIP으로 묶는다. */
    fun exportBackup(out: OutputStream) = ZipOutputStream(out).use { zip ->
        for (file in root.walk().filter { it.isFile && !it.name.endsWith(".tmp") }.sortedBy { it.path }) {
            zip.putNextEntry(ZipEntry("data/" + file.relativeTo(root).invariantSeparatorsPath))
            file.inputStream().use { it.copyTo(zip) }
            zip.closeEntry()
        }
    }

    private fun mergeHistory(pid: String, files: Map<String, List<String>>) {
        for ((qid, lines) in files) {
            val file = historyFile(pid, qid)
            val mine = readLines(file)
            fun id(line: String) = (parse(line.toByteArray()) as? JsonObject)?.text("id") ?: line
            val seen = mine.mapTo(HashSet(), ::id)
            val fresh = lines.filter { seen.add(id(it)) }
            if (fresh.isEmpty()) continue
            val all = (mine + fresh).sortedBy { (parse(it.toByteArray()) as? JsonObject)?.number("t") ?: 0 }
            writeAtomic(file, all.joinToString("") { it + "\n" }.toByteArray())
            lastSnapshots.remove("$pid/$qid")
        }
    }

    // ---------- 파일 ----------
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

    internal data class ListFile(val file: String, val item: String, val trash: String, val kind: TrashKind, val copyName: String)

    companion object {
        private const val SNAPSHOT_GAP = 3 * 60_000L
        private val MATERIALS = ListFile("materials.json", "material", "materials-deleted.jsonl", TrashKind.Material, "title")
        private val SPECS = ListFile("specs.json", "spec", "specs-deleted.jsonl", TrashKind.Spec, "name")
        private val LISTS = listOf(MATERIALS, SPECS)
        private val DAY = DateTimeFormatter.ofPattern("yyyy-MM-dd")
        private val STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH-mm-ss-SSS'Z'").withZone(ZoneOffset.UTC)
        private val TRASH_PROJECT = Regex("^project-([A-Za-z0-9_-]+)-(\\d{4}-\\d\\d-\\d\\dT\\d\\d-\\d\\d-\\d\\d-\\d{3}Z)\\.json$")
    }
}
