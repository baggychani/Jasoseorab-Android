package io.github.baggychani.jasoseorab

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.baggychani.jasoseorab.core.Ask
import io.github.baggychani.jasoseorab.core.ImportResult
import io.github.baggychani.jasoseorab.core.Material
import io.github.baggychani.jasoseorab.core.Note
import io.github.baggychani.jasoseorab.core.PcCopy
import io.github.baggychani.jasoseorab.core.Project
import io.github.baggychani.jasoseorab.core.Question
import io.github.baggychani.jasoseorab.core.Shelf
import io.github.baggychani.jasoseorab.core.Snapshot
import io.github.baggychani.jasoseorab.core.Spec
import io.github.baggychani.jasoseorab.core.Store
import io.github.baggychani.jasoseorab.core.TrashItem
import io.github.baggychani.jasoseorab.core.TrashKind
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.OutputStream

class Toast(val text: String, val undo: (() -> Unit)? = null)

/** 지난 글에서 골라 편집기로 돌려보내는 글 */
class Incoming(val questionId: String, val text: String)

/**
 * 화면과 저장소 사이. 화면의 글은 바로 바뀌고, 손을 멈추면 0.4초 뒤에, 쉬지 않고 쓰면 1초마다 파일로 저장된다.
 * 파일은 언제나 한 줄로 서서 하나씩 쓴다.
 */
class Desk(
    private val store: Store,
    private val scope: CoroutineScope,
    private val disk: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(1),
) {
    var shelf by mutableStateOf(Shelf()); private set
    var ready by mutableStateOf(false); private set
    var failed by mutableStateOf(false); private set
    /** 저장하지 못한 글이 있다. 될 때까지 다시 해 본다. */
    var trouble by mutableStateOf(false); private set
    var toast by mutableStateOf<Toast?>(null)
    var incoming by mutableStateOf<Incoming?>(null)

    private val waiting = LinkedHashMap<String, () -> Unit>()
    private var timer: Job? = null
    /** 늦어도 이때까지는 저장한다. */
    private var due: Long? = null
    private val saving = Mutex()

    suspend fun open() {
        val loaded = runCatching { withContext(disk) { store.load() } }
        failed = loaded.isFailure
        shelf = loaded.getOrNull() ?: return
        ready = true
        if (shelf.broken.isNotEmpty()) toast = Toast("읽지 못한 글을 백업에서 되돌렸어요")
    }

    // ---------- 저장 ----------
    /** hold: 글이 줄어드는 중이다. 다 지울 때까지 기다려야 저장소가 많이 지운 것을 알아보고 지우기 전의 글을 남긴다. */
    private fun later(key: String, hold: Boolean = false, write: () -> Unit) {
        waiting.remove(key); waiting[key] = write
        val now = System.nanoTime() / 1_000_000
        val limit = due ?: (now + 1000).also { due = it }
        timer?.cancel()
        timer = scope.launch { delay(if (hold) 400 else (limit - now).coerceIn(0, 400)); flush() }
    }

    private fun write(batch: Map<String, () -> Unit>) = batch.filterValues { runCatching(it).isSuccess }

    /** 파일에 다 쓴 뒤에야 기다리는 글에서 뺀다. 그 사이에 더 고쳤으면 고친 글은 계속 기다린다. */
    private fun settle(batch: Map<String, () -> Unit>, done: Map<String, () -> Unit>) {
        for ((key, write) in done) if (waiting[key] === write) waiting.remove(key)
        trouble = done.size < batch.size
        if (trouble) { timer?.cancel(); timer = scope.launch { delay(3000); flush() } }
    }

    /** 한 번 시작한 저장은 끝까지 한다. */
    private suspend fun flush() = withContext(NonCancellable) {
        saving.withLock {
            due = null
            val batch = waiting.toMap()
            if (batch.isNotEmpty()) settle(batch, withContext(disk) { write(batch) })
        }
    }

    fun saveNow() {
        timer?.cancel()
        due = null
        val batch = waiting.toMap()
        if (batch.isNotEmpty()) settle(batch, runBlocking { withTimeoutOrNull(3000) { withContext(disk) { write(batch) } } }.orEmpty())
    }

    /** 기다리던 글을 먼저 저장하고 나서 할 일을 한다. 순서가 바뀌면 지운 글이 되살아날 수 있다. */
    private fun act(failure: String, work: suspend () -> Unit) = scope.launch {
        timer?.cancel()
        flush()
        runCatching { work() }.onFailure { toast = Toast(failure); runCatching { reload() } }
    }

    /** 읽는 사이에 새로 쓴 글이 있으면 그것까지 저장하고 다시 읽는다. */
    private suspend fun reload() {
        repeat(5) {
            flush()
            val loaded = withContext(disk) { store.load() }
            if (waiting.isEmpty()) { shelf = loaded; return }
        }
    }

    // ---------- 지원서 ----------
    fun project(id: String) = shelf.projects.find { it.id == id }

    fun put(project: Project) {
        val old = project(project.id)
        if (old?.json == project.json) return
        shelf = shelf.copy(projects = if (old == null) listOf(project) + shelf.projects else shelf.projects.map { if (it.id == project.id) project else it })
        val shrinks = project.questions.any { q -> q.content.length < (old?.question(q.id)?.content?.length ?: 0) }
        later("project/${project.id}", shrinks) { store.save(project) }
    }

    fun put(pid: String, question: Question) { project(pid)?.let { put(it.replace(question)) } }
    fun write(pid: String, qid: String, text: String) { project(pid)?.question(qid)?.let { put(pid, it.write(text, System.currentTimeMillis())) } }

    fun removeQuestion(pid: String, qid: String) {
        val p = project(pid) ?: return
        val at = p.questions.indexOfFirst { it.id == qid }.takeIf { it >= 0 } ?: return
        val gone = p.questions[at]
        put(p.withQuestions(p.questions.filterNot { it.id == qid }))
        later("drop/$pid/$qid") { store.drop(pid, qid) } // PC에서도 빼도록 적어 둔다.
        toast = Toast("문항을 뺐어요") {
            project(pid)?.let { now -> if (now.question(qid) == null) put(now.withQuestions(now.questions.toMutableList().apply { add(at.coerceAtMost(size), gone) })) }
        }
    }

    suspend fun history(pid: String, qid: String): List<Snapshot> { flush(); return withContext(disk) { store.history(pid, qid).asReversed() } }

    /** 지난 글을 편집기로 가져온다. 지금 글을 먼저 지난 글로 남기고, 바로 이어서 저장한다. */
    fun bringBack(pid: String, qid: String, text: String) {
        val now = project(pid)?.question(qid)?.content ?: return
        if (now.isNotBlank()) later("keep/$pid/$qid/${System.nanoTime()}") { store.keep(pid, qid, now, "guard", "지난 글로 바꾸기 직전") }
        write(pid, qid, text)
        incoming = Incoming(qid, text)
    }

    // ---------- 소재와 스펙 ----------
    fun put(material: Material) {
        val list = shelf.materials
        if (list.any { it == material }) return
        shelf = shelf.copy(materials = if (list.none { it.id == material.id }) listOf(material) + list else list.map { if (it.id == material.id) material else it })
        later("material/${material.id}") { store.save(material) }
    }

    fun put(spec: Spec) {
        val list = shelf.specs
        if (list.any { it == spec }) return
        shelf = shelf.copy(specs = if (list.none { it.id == spec.id }) listOf(spec) + list else list.map { if (it.id == spec.id) spec else it })
        later("spec/${spec.id}") { store.save(spec) }
    }

    /** 쓰다 말고 다 지운 종이는 흔적 없이 치운다. */
    fun tidy(material: Material) {
        if (!material.isBlank || shelf.materials.none { it.id == material.id }) return
        waiting.remove("material/${material.id}")
        shelf = shelf.copy(materials = shelf.materials.filterNot { it.id == material.id })
        act("저장하지 못했어요") { withContext(disk) { store.discard(material) } }
    }

    fun tidy(spec: Spec) {
        if (!spec.isBlank || shelf.specs.none { it.id == spec.id }) return
        waiting.remove("spec/${spec.id}")
        shelf = shelf.copy(specs = shelf.specs.filterNot { it.id == spec.id })
        act("저장하지 못했어요") { withContext(disk) { store.discard(spec) } }
    }

    // ---------- 휴지통 ----------
    fun toss(kind: TrashKind, id: String) = act("버리지 못했어요") {
        val item = withContext(disk) {
            when (kind) {
                TrashKind.Project -> store.deleteProject(id)
                TrashKind.Material -> store.deleteMaterial(id)
                TrashKind.Spec -> store.deleteSpec(id)
            }
        }
        reload()
        toast = Toast("휴지통에 버렸어요") { restore(item, quiet = true) }
    }

    fun restore(item: TrashItem, quiet: Boolean = false) = act("꺼내지 못했어요") {
        withContext(disk) { store.restore(item) }
        reload()
        if (!quiet) toast = Toast("서랍에 돌려놓았어요")
    }

    fun purge(item: TrashItem) = act("지우지 못했어요") { withContext(disk) { store.purge(item) }; reload() }

    // ---------- PC와 주고받기 ----------
    /** PC의 글을 넣는 중. 그동안에는 화면을 누를 수 없다. 옛 글을 펼쳐 고치면 방금 넣은 글을 덮게 된다. */
    var receiving by mutableStateOf(false); private set

    suspend fun connection() = withContext(disk) { store.connection }
    suspend fun connect(folderId: String) = withContext(disk) { store.connect(folderId) }
    suspend fun disconnect() = withContext(disk) { store.disconnect() }
    suspend fun standing() = withContext(disk) { store.standing() }

    /** PC와 핸드폰에서 다르게 고친 글 가운데 하나를 고른다. 보여 준 뒤에 글이 바뀌었으면 고르지 않는다. */
    suspend fun choose(ask: Ask, phone: Boolean) {
        flush()
        val done = runCatching { withContext(NonCancellable + disk) { store.choose(ask, phone) } }.getOrDefault(false)
        runCatching { reload() }
        toast = Toast(if (done) "고른 글로 맞췄어요" else "그사이에 글이 바뀌었어요. 다시 봐 주세요")
    }

    /** 쓰던 글을 모두 저장하고 PC의 글을 넣는다. 고치는 종이가 펼쳐져 있으면 넣지 않고 null을 돌려준다. */
    suspend fun receive(copy: PcCopy, editing: () -> Boolean): ImportResult? {
        flush()
        if (editing() || waiting.isNotEmpty() || receiving) return null
        receiving = true
        try { return withContext(NonCancellable + disk) { store.receive(copy) } } finally { withContext(NonCancellable) { runCatching { reload() }; receiving = false } }
    }

    /** 고친 글을 PC에 전할 글로 적어 두고, PC가 아직 받지 않은 것을 모두 돌려준다. */
    suspend fun notes(): List<Note> { flush(); return withContext(NonCancellable + disk) { store.writeNotes(); store.openNotes() } }
    suspend fun markSent(ids: Set<String>) = withContext(NonCancellable + disk) { store.markSent(ids) }

    // ---------- 백업과 예시 ----------
    suspend fun importBackup(file: File): Result<ImportResult> {
        timer?.cancel()
        flush()
        receiving = true
        val result = runCatching { withContext(disk) { store.importBackup(file) } }
        runCatching { reload() }
        receiving = false
        return result
    }

    suspend fun exportBackup(open: () -> OutputStream?): Boolean {
        flush()
        return runCatching { withContext(disk) { store.exportBackup(open() ?: error("파일을 열 수 없음")) } }.isSuccess
    }

    val hasSamples get() = shelf.projects.any { Samples.owns(it.id) } || shelf.materials.any { Samples.owns(it.id) } || shelf.specs.any { Samples.owns(it.id) }

    fun addSamples() {
        val s = Samples.make()
        s.projects.forEach { if (project(it.id) == null) put(it) }
        s.materials.asReversed().forEach { m -> if (shelf.materials.none { it.id == m.id }) put(m) }
        s.specs.asReversed().forEach { c -> if (shelf.specs.none { it.id == c.id }) put(c) }
    }

    /** 손대지 않은 예시는 바로 지우고, 고쳐 쓴 예시는 휴지통에 둔다. */
    fun clearSamples() = act("예시를 치우지 못했어요") {
        val fresh = Samples.make()
        withContext(disk) {
            for (p in shelf.projects) if (Samples.owns(p.id)) store.deleteProject(p.id).let { item ->
                if (fresh.projects.find { it.id == p.id }?.questions?.map { it.content } == p.questions.map { it.content }) store.purge(item)
            }
            for (m in shelf.materials) if (Samples.owns(m.id)) store.deleteMaterial(m.id).let { item -> if (fresh.materials.any { it.id == m.id && it.notes == m.notes }) store.purge(item) }
            for (c in shelf.specs) if (Samples.owns(c.id)) store.deleteSpec(c.id).let { item -> if (fresh.specs.any { it.id == c.id && it["name"] == c["name"] && it.notes == c.notes }) store.purge(item) }
        }
        reload()
        toast = Toast("예시를 치웠어요")
    }
}
