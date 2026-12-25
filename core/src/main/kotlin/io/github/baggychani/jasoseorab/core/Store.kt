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

/** PC와 어디까지 주고받았는지. 글의 이름으로 적는다. */
class Standing(val unsent: List<String> = emptyList(), val waiting: List<String> = emptyList(), val choosing: List<String> = emptyList())

/** 지난 글 한 장 */
data class Snapshot(val id: String, val at: Long, val type: String, val label: String, val content: String)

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

    // ---------- PC와 주고받기 ----------
    // pc-base에는 마지막으로 본 PC의 글이, notes에는 글마다 PC에 알린 모습과 아직 합쳐지지 않은 쪽지가 있다.
    private val importBase = File(root, "../pc-base").canonicalFile
    private val notesDir = File(root, "../notes").canonicalFile
    private val connectionFile = File(root, "../connection.json").canonicalFile

    private val linked get() = readJson(connectionFile) as? JsonObject
    val connection: Connection? get() = linked?.let { Connection(it.text("folderId"), it.text("device")) }?.takeIf { it.folderId.isNotEmpty() && it.device.isNotEmpty() }

    /** 이 PC 폴더에 쪽지를 남기기로 한다. */
    fun connect(folderId: String): Connection {
        require(folderId.isNotBlank())
        val now = connection
        if (now?.folderId == folderId) return now
        check(now == null) { "이미 다른 PC 폴더와 이어져 있어요." }
        val last = linked?.text("last").orEmpty()
        if (last.isNotEmpty() && last != folderId) setApart()
        return Connection(folderId, newId()).also { writeJson(connectionFile, obj("folderId" to it.folderId, "device" to it.device)) }
    }

    /** PC와 그만 잇는다. 글은 그대로다. 같은 폴더와 다시 이으면 하던 데서 이어 가도록, 주고받은 기록도 남긴다. */
    fun disconnect() { connection?.let { writeJson(connectionFile, obj("folderId" to "", "device" to "", "last" to it.folderId)) } }

    /** 다른 폴더와 주고받은 기록은 새 폴더의 글과 견주는 데 쓰면 안 된다. 지우지 않고 옆에 치워 둔다. */
    private fun setApart() {
        val to = File(root, "../apart/${stamp()}").canonicalFile
        for (dir in listOf(importBase, notesDir)) if (dir.exists()) { to.mkdirs(); Files.move(dir.toPath(), File(to, dir.name).toPath(), ATOMIC_MOVE) }
    }

    private fun linkFile(type: String, id: String): File { require(isSafeId(id)); return File(notesDir, "$type-$id.json") }
    private fun link(type: String, id: String): Link? = linkFile(type, id).takeIf(File::exists)?.let { file ->
        Link.from(readJson(file) as? JsonObject ?: throw IOException("연동 기록을 읽지 못했어요: ${file.name}"))
    }
    private fun saveLink(type: String, id: String, link: Link, pc: JsonObject?) {
        // 알린 모습이 PC의 글과 같고 기다리는 쪽지도 없으면 따로 적어 둘 것이 없다.
        if (link.notes.isEmpty() && (link.told == null || (pc != null && changes(type, pc, link.told).isEmpty()))) linkFile(type, id).delete()
        else writeJson(linkFile(type, id), link.toJson())
    }

    private fun baseProject(id: String) = readJson(File(importBase, "projects/$id.json")) as? JsonObject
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
            val link = link(type, id) ?: Link(base)
            val changes = changes(type, link.told, mine)
            if (changes.isNotEmpty()) writeJson(linkFile(type, id), link.add(changes, mine, to, clock()).toJson())
        }
        for (file in projectFiles()) readProject(file.nameWithoutExtension)?.let { write(PROJECT, it.json, baseProject(it.id)) }
        for (list in LISTS) {
            val base = baseList(list)
            for (item in readList(list)) if (item.text("id") in base || !list.isBlank(item)) write(list.item, item, base[item.text("id")])
        }
        return links().flatMap { link -> link.notes.filter { it.id !in link.sent } }.sortedBy { it.at }
    }

    private fun links() = notesDir.listFiles { f -> f.name.endsWith(".json") }.orEmpty().mapNotNull { readJson(it) as? JsonObject }.map(Link::from)

    /** PC판이 아직 끝내지 않은 쪽지 전부. 이미 올린 것도 들어 있다. */
    fun openNotes(): List<Note> = links().flatMap { it.notes }.sortedBy { it.at }

    /** PC와 어디까지 주고받았는지. 아직 올리지 못한 글, 올렸지만 PC에 들어가지 않은 글, PC에서 고르기를 기다리는 글의 이름이다. */
    fun standing(): Standing {
        val names = load().let { s -> s.projects.associate { it.id to it.name } + s.materials.associate { it.id to it.name } + s.specs.associate { it.id to it.name } }
        fun names(pick: (Link) -> Boolean) = notesDir.listFiles { f -> f.name.endsWith(".json") }.orEmpty().filter { f -> (readJson(f) as? JsonObject)?.let { pick(Link.from(it)) } == true }
            .mapNotNull { names[it.nameWithoutExtension.substringAfter('-')] }
        return Standing(
            unsent = names { link -> link.notes.any { it.id !in link.sent } },
            waiting = names { link -> link.choosing.isEmpty() && link.notes.isNotEmpty() && link.notes.all { it.id in link.sent } },
            choosing = names { link -> link.choosing.isNotEmpty() },
        )
    }

    /** 이 쪽지들은 올렸다. PC판이 처리했다고 알려 줄 때까지는 핸드폰에도 그대로 둔다. */
    fun markSent(ids: Set<String>) {
        for (file in notesDir.listFiles { f -> f.name.endsWith(".json") }.orEmpty()) {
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
        val copy = readBackup(zip)
        // 이어져 있으면 PC의 지금 글은 드라이브에 있다. 백업은 없는 글을 되살리는 데만 쓴다.
        val phone = copy.phone ?: return receive(copy, fromPc = connection == null)
        // 핸드폰의 백업. 빈 핸드폰이면 연동 기록까지 되살리고, 아니면 없는 글만 더한다.
        val fresh = load().let { it.projects.isEmpty() && it.materials.isEmpty() && it.specs.isEmpty() } && connection == null
        val result = receive(copy, fromPc = false)
        if (fresh) for ((name, bytes) in phone) writeAtomic(File(root, "../$name").canonicalFile, bytes)
        return result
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
        val raw = baseIds.associateWith(::baseProject)
        val lists = listOf(MATERIALS to pc.materials, SPECS to pc.specs)
        val rawLists = lists.associate { (list, _) -> list to if (fromPc) baseList(list) else emptyMap() }
        // 겹치는 글이 하나도 없으면 다른 사람의 글이거나 비어 있는 폴더다. 그것을 보고 핸드폰의 글을 치우지 않는다.
        val pcIds = pc.projects.keys + pc.materials.orEmpty().map { it.text("id") } + pc.specs.orEmpty().map { it.text("id") }
        val mayRemove = (raw.keys + rawLists.values.flatMap { it.keys }).any(pcIds::contains)

        fun linkOf(type: String, id: String, base: JsonObject?) = if (fromPc) link(type, id) ?: Link(base) else Link(null)
        fun handled(link: Link, theirs: JsonObject) = if (link.notes.isEmpty()) pc.handled else pc.handled - link.early(theirs, pc.handled, clock())
        fun Link.chosen() = notes.any { pc.handled[it.id]?.result == Handled.Result.Chosen }

        val trashed = trash().filter { it.kind == TrashKind.Project }.mapTo(HashSet()) { it.id }
        for ((id, theirs) in pc.projects) {
            val mine = readProject(id)
            val link = linkOf(PROJECT, id, raw[id])
            val (base, left) = link.settle(raw[id], handled(link, theirs))
            mergeHistory(id, pc.history[id].orEmpty())
            if (mine == null) {
                // 핸드폰에서 지운 지원서는 PC에서 그 뒤로 고친 경우에만 다시 꺼낸다.
                if (id in trashed && base != null && base.projectContent() == theirs.projectContent()) continue
                writeJson(projectFile(id), theirs)
                backup("project-$id.json", theirs)
                if (fromPc) saveLink(PROJECT, id, left.copy(told = theirs), theirs)
                result.added++
                continue
            }
            val merged = mergeProject(base, link.told, mine.json, theirs, left.takeIf { connected })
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
            if (fromPc) saveLink(PROJECT, id, left.copy(told = merged.told), theirs)
        }
        // PC에서 지웠고 핸드폰에서 손대지 않은 지원서는 핸드폰에서도 휴지통으로 옮긴다.
        if (mayRemove) for (file in projectFiles()) {
            val id = file.nameWithoutExtension
            val seen = raw[id] ?: continue
            if (id in pc.projects || pc.binned?.contains(id) == false) continue
            val (base, left) = linkOf(PROJECT, id, seen).settle(seen, pc.handled)
            if (left.notes.isEmpty() && (connected || readProject(id)?.json?.projectContent() == base?.projectContent())) { deleteProject(id); linkFile(PROJECT, id).delete(); result.removed++ }
        }

        for ((list, theirs) in lists) {
            if (theirs == null) continue
            val base = rawLists.getValue(list)
            val mine = readList(list)
            val mineById = mine.associateBy { it.text("id") }
            val gone = trash().filter { it.kind == list.kind }.mapTo(HashSet()) { it.id }
            val links = mutableListOf<Triple<String, Link, JsonObject>>()
            val fromTheirs = theirs.flatMap { b ->
                val id = b.text("id"); val a = mineById[id]
                if (!isSafeId(id)) return@flatMap listOf(a ?: b)
                val link = linkOf(list.item, id, base[id])
                val (o, left) = link.settle(base[id], handled(link, b))
                if (a == null) {
                    if (id in gone && o != null && o.content() == b.content()) return@flatMap emptyList()
                    links += Triple(id, left.copy(told = b), b); result.added++
                    return@flatMap listOf(b)
                }
                val m = mergeItem(o, link.told, a, b, left.takeIf { connected })
                links += Triple(id, left.copy(told = m.told), b)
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
                left.notes.isEmpty() && (connected || seen?.content() == mineById.getValue(id).content())
            }
            for (id in removed) { deleteItem(list, id); linkFile(list.item, id).delete(); result.removed++ }
            val merged = mine.filter { it.text("id") !in theirIds && it.text("id") !in removed } + fromTheirs
            if (merged != mine) writeList(list, merged)
            if (fromPc) for ((id, link, b) in links) saveLink(list.item, id, link, b)
        }
        if (!fromPc) return result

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
            val left = rawLists.getValue(list).values.filter { it.text("id") !in here && (!mayRemove || waiting(list.item, it.text("id"))) }
            writeJson(File(importBase, list.file), JsonArray(theirs + left))
        }
        return result
    }

    /** 핸드폰의 글 전부를 PC판 전체 백업과 같은 모양의 ZIP으로 묶는다. 연동 기록은 phone 폴더에 따로 넣는다. */
    fun exportBackup(out: OutputStream) = ZipOutputStream(out).use { zip ->
        fun put(name: String, write: (OutputStream) -> Unit) { zip.putNextEntry(ZipEntry(name)); write(zip); zip.closeEntry() }
        fun files(dir: File) = dir.walk().filter { it.isFile && !it.name.endsWith(".tmp") }.sortedBy { it.path }
        for (file in files(root)) put("data/" + file.relativeTo(root).invariantSeparatorsPath) { o -> file.inputStream().use { it.copyTo(o) } }
        put("phone/connection.json") { o -> o.write(connection?.let { obj("folderId" to it.folderId, "device" to it.device) }.let(::json).stringify().toByteArray()) }
        for (dir in listOf(importBase, notesDir)) for (file in files(dir)) put("phone/" + file.relativeTo(root.canonicalFile.parentFile).invariantSeparatorsPath) { o -> file.inputStream().use { it.copyTo(o) } }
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
        private const val SNAPSHOT_GAP = 3 * 60_000L
        private val MATERIALS = ListFile("materials.json", "material", "materials-deleted.jsonl", TrashKind.Material, "title")
        private val SPECS = ListFile("specs.json", "spec", "specs-deleted.jsonl", TrashKind.Spec, "name")
        private val LISTS = listOf(MATERIALS, SPECS)
        private val DAY = DateTimeFormatter.ofPattern("yyyy-MM-dd")
        private val STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH-mm-ss-SSS'Z'").withZone(ZoneOffset.UTC)
        private val TRASH_PROJECT = Regex("^project-([A-Za-z0-9_-]+)-(\\d{4}-\\d\\d-\\d\\dT\\d\\d-\\d\\d-\\d\\d-\\d{3}Z)\\.json$")
    }
}
