package io.github.baggychani.jasoseorab

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.baggychani.jasoseorab.core.ImportResult
import io.github.baggychani.jasoseorab.core.Material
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.OutputStream

class Toast(val text: String, val undo: (() -> Unit)? = null)

/** 지난 글에서 골라 편집기로 돌려보내는 글 */
class Incoming(val questionId: String, val text: String)

/**
 * 화면과 저장소 사이. 화면의 글은 바로 바뀌고, 0.4초 뒤에 파일로 저장된다.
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

    suspend fun open() {
        val loaded = runCatching { withContext(disk) { store.load() } }
        failed = loaded.isFailure
        shelf = loaded.getOrNull() ?: return
        ready = true
        if (shelf.broken.isNotEmpty()) toast = Toast("읽지 못한 글을 백업에서 되돌렸어요")
    }

    // ---------- 저장 ----------
    private fun later(key: String, write: () -> Unit) {
        waiting.remove(key); waiting[key] = write
        timer?.cancel()
        timer = scope.launch { delay(400); flush() }
    }

    private suspend fun flush() {
        if (waiting.isEmpty()) return
        val batch = waiting.toMap()
        waiting.clear()
        val failed = withContext(disk) { batch.filter { (_, write) -> runCatching(write).isFailure } }
        for ((key, write) in failed) if (key !in waiting) waiting[key] = write
        trouble = failed.isNotEmpty()
        if (trouble) { timer?.cancel(); timer = scope.launch { delay(3000); flush() } }
    }

    fun saveNow() {
        timer?.cancel()
        val batch = waiting.toMap()
        if (batch.isEmpty()) return
        waiting.clear()
        val failed = runBlocking { withTimeoutOrNull(3000) { withContext(disk) { batch.filter { (_, write) -> runCatching(write).isFailure } } } } ?: batch
        waiting.putAll(failed)
        trouble = failed.isNotEmpty()
        if (trouble) timer = scope.launch { delay(3000); flush() }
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
        later("project/${project.id}") { store.save(project) }
    }

    fun put(pid: String, question: Question) { project(pid)?.let { put(it.replace(question)) } }
    fun write(pid: String, qid: String, text: String) { project(pid)?.question(qid)?.let { put(pid, it.write(text, System.currentTimeMillis())) } }

    fun removeQuestion(pid: String, qid: String) {
        val p = project(pid) ?: return
        val at = p.questions.indexOfFirst { it.id == qid }.takeIf { it >= 0 } ?: return
        val gone = p.questions[at]
        put(p.withQuestions(p.questions.filterNot { it.id == qid }))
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

    // ---------- 가져오기, 백업, 예시 ----------
    suspend fun importBackup(file: File): Result<ImportResult> {
        timer?.cancel()
        flush()
        val result = runCatching { withContext(disk) { store.importBackup(file) } }
        runCatching { reload() }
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
