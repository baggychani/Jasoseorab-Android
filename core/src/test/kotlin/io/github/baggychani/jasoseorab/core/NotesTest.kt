package io.github.baggychani.jasoseorab.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.ZoneOffset
import kotlin.random.Random

/** 핸드폰과 PC가 쪽지로 글을 주고받는 규칙. 글은 모두 지어낸 것이다. */
class NotesTest {
    @get:Rule val folder = TemporaryFolder()
    private var now = 1_800_000_000_000L
    private lateinit var store: Store
    private val pc = FakePc()

    @Before fun open() { store = Store(File(folder.root, "phone/data"), { now }, ZoneOffset.UTC) { it.startsWith("ex_") } }

    /** 설계대로 쪽지를 합치는 PC판. base가 지금 글과 같을 때만 바꾸고, 다르면 쪽지의 글을 따로 보관한다. */
    private inner class FakePc {
        val projects = LinkedHashMap<String, JsonObject>()
        val materials = LinkedHashMap<String, JsonObject>()
        val lines = mutableListOf<String>()
        val past = mutableSetOf<String>()
        val done = HashSet<String>()
        val asking = LinkedHashMap<String, Pair<Note, List<String>>>()
        val bin = LinkedHashMap<String, JsonObject>()

        private fun log(note: Note, result: String, keep: List<String> = emptyList(), reason: String = "", saved: Long = 0) {
            lines += obj("id" to note.id, "t" to now, "kind" to note.kind, "result" to result, "keep" to keep, "reason" to reason, "saved" to saved).stringify()
        }
        /** PC 화면에서 휴지통에 넣고 꺼내기 */
        fun trash(id: String) { bin[id]?.let { old -> past += titles(old) ?: listOf(old.text("notes")) }; bin[id] = (projects.remove(id) ?: materials.remove(id))!! }
        fun restore(id: String, note: Note? = null) {
            val json = bin.remove(id)!!
            if (json["questions"] == null) materials[id] = json else projects[id] = json
            if (note != null) lines += obj("id" to note.id, "t" to now, "kind" to note.kind, "result" to "applied", "undone" to listOf("trash")).stringify()
        }

        fun question(pid: String, qid: String) = projects[pid]?.objects("questions")?.find { it.text("id") == qid }
        fun write(pid: String, qid: String, text: String) { question(pid, qid)?.let { past += it.text("content"); put(pid, qid, "content" to text) } }
        private fun put(pid: String, qid: String, vararg to: Pair<String, Any?>) { projects[pid] = projects.getValue(pid).let { p -> p.with("questions" to p.objects("questions").map { if (it.text("id") == qid) it.with(*to) else it }) } }

        fun receive(notes: List<Note>) {
            for (n in notes) {
                if (n.id in done) continue
                val after = n.json.text("after")
                if (after.isNotEmpty() && after !in done) continue // 앞 쪽지가 올 때까지 기다린다.
                done += n.id
                when (n.what) { "trash" -> throwAway(n); "restore" -> takeOut(n); "choose" -> pick(n); else -> {
                    val keep = apply(n, choose = false)
                    // 이어서 고친 칸은 마지막 글만 묻는다.
                    for ((id, ask) in asking.toMap()) if (ask.first.target == n.target) settle(id, ask.second.filter { it !in n.after }, "newer")
                    if (keep.isEmpty()) log(n, "applied") else { asking[n.id] = n to keep; log(n, "kept", keep, if (here(n)) "both" else "gone") }
                } }
            }
            // PC에서 이미 같은 글이 되었으면 물을 것이 없다.
            for ((id, ask) in asking.toMap()) ask.first.target.let { (p, q, i) -> if (q.isNotEmpty()) question(p, q) else projects[p] ?: materials[i] }
                ?.let { now -> settle(id, ask.second.filterNot { same(now[it], ask.first.after[it]) }, "same") }
        }
        private val Note.target get() = listOf("projectId", "questionId", "itemId").map(json::text)
        private fun here(n: Note) = n.target.let { (p, q, i) -> if (i.isNotEmpty()) i in materials else if (q.isEmpty()) p in projects else question(p, q) != null }
        private fun settle(id: String, keep: List<String>, use: String) {
            val (n, was) = asking.getValue(id)
            if (keep == was) return
            if (keep.isEmpty()) { asking.remove(id); log(n, "chosen", reason = use) } else { asking[id] = n to keep; log(n, "kept", keep) }
        }
        private fun untouched(a: JsonObject, b: JsonObject): Boolean = (a.keys + b.keys - setOf("updatedAt", "createdAt", "questions", "comments", "status")).all { same(a[it], b[it]) } &&
            a.objects("questions").all { q -> b.objects("questions").find { it.text("id") == q.text("id") }?.let { untouched(q, it) } == true }

        private fun throwAway(n: Note) {
            val (pid, qid, item) = n.target; val id = pid.ifEmpty { item }
            val current = if (qid.isNotEmpty()) question(pid, qid) else projects[id] ?: materials[id]
            fun drop() { for ((k, ask) in asking.toMap()) if (ask.first.target == n.target || (qid.isEmpty() && pid.isNotEmpty() && ask.first.target[0] == pid)) settle(k, emptyList(), "trash") }
            if (current == null) { drop(); return log(n, "applied", saved = projects[pid]?.number("updatedAt") ?: 0) }
            drop()
            if (!untouched(current, n.base as JsonObject)) return log(n, "chosen", reason = "changed")
            if (qid.isEmpty()) trash(id) else { past += current.text("content"); projects[pid] = projects.getValue(pid).let { p -> p.with("updatedAt" to now, "questions" to p.objects("questions").filterNot { it.text("id") == qid }) } }
            log(n, "applied", saved = now)
        }
        private fun takeOut(n: Note) {
            val id = n.target.let { it[0].ifEmpty { it[2] } }
            if (id !in projects && id !in materials) { bin.putIfAbsent(id, n.next as JsonObject); restore(id) }
            log(n, "applied")
        }
        private fun pick(n: Note) {
            val (pid, qid, item) = n.target
            val now = (if (qid.isNotEmpty()) question(pid, qid) else projects[pid] ?: materials[item])
            if (n.usesPhone && !same(now?.get(n.field), n.next)) {
                if (now == null || !same(now[n.field], n.base)) return log(n, "chosen", reason = if (now == null) "gone" else "changed")
                past += now.text(n.field)
                if (qid.isNotEmpty()) put(pid, qid, n.field to n.next) else if (pid.isNotEmpty()) projects[pid] = projects.getValue(pid).with(n.field to n.next) else materials[item] = materials.getValue(item).with(n.field to n.next)
            }
            for ((k, ask) in asking.toMap()) if (ask.first.target == n.target && n.field in ask.second) settle(k, ask.second - n.field, "picked")
            log(n, "applied")
        }

        fun choose(phone: Boolean) {
            for ((n) in asking.values) { if (phone) apply(n, choose = true); log(n, "chosen") }
            asking.clear()
        }

        private fun apply(n: Note, choose: Boolean): List<String> {
            val pid = n.json.text("projectId"); val qid = n.json.text("questionId"); val id = pid.ifEmpty { n.json.text("itemId") }
            val table = if (pid.isEmpty()) materials else projects
            fun fields(target: JsonObject, put: (List<Pair<String, Any?>>) -> Unit): List<String> {
                val base = n.base as JsonObject; val next = n.next as JsonObject
                val (ok, no) = next.keys.partition { val v = target[it] ?: JsonNull; choose || v == base[it] || v == next[it] }
                past += target.text("notes") // PC판은 넣기 전 값을 따로 적어 둔다.
                put(ok.map { it to next[it].takeUnless { v -> v is JsonNull } })
                return no
            }
            return when (n.kind) {
                "question.content" -> {
                    val next = (n.next as JsonPrimitive).content
                    past += next // PC판은 넣지 못한 글도 처리 기록과 수정 기록에 남긴다.
                    val text = (question(pid, qid) ?: return listOf("content")).text("content")
                    if (text == next) return emptyList()
                    if (!choose && json(text) != n.base) return listOf("content")
                    write(pid, qid, next); emptyList()
                }
                "question.update" -> fields(question(pid, qid) ?: return (n.next as JsonObject).keys.toList()) { put(pid, qid, *it.toTypedArray()) }
                "question.create" -> { if (pid in projects && question(pid, qid) == null) projects[pid] = projects.getValue(pid).let { it.with("questions" to it.objects("questions") + (n.next as JsonObject)) }; emptyList() }
                "project.create", "material.create" -> { table.putIfAbsent(id, n.next as JsonObject); emptyList() }
                else -> fields(table[id] ?: return (n.next as JsonObject).keys.toList()) { table[id] = table.getValue(id).with(*it.toTypedArray()) }
            }
        }

        fun copy() = PcCopy(LinkedHashMap(projects), materials.values.toList(), emptyList(), emptyMap(), readHandled(lines), binned = bin.keys.toSet())
    }

    private val limit = Limit(LimitUnit.Chars, max = 700)
    private fun project(vararg texts: String) = Project.new("구름빵집", "제빵", "", limit, texts.mapIndexed { i, t -> Question.new("문항 ${i + 1}", limit).write(t, now) })
    private fun phone(id: String) = store.load().projects.find { it.id == id }
    private fun Project.text(i: Int = 0) = questions[i].content
    private fun write(id: String, text: String, i: Int = 0) { now += 1_000; phone(id)!!.let { store.save(it.replace(it.questions[i].write(text, now))) } }
    /** 한 번 이어지기: 쪽지를 올리고, PC가 합치고, 핸드폰이 PC의 글을 읽는다. */
    private fun send(): List<Note> { now += 1_000; return store.writeNotes().also { store.markSent(it.mapTo(HashSet(), Note::id)); mail += it } }
    private val mail = mutableListOf<Note>()
    private fun sync() { send(); pc.receive(mail); store.receive(pc.copy()) }

    private fun joined(vararg texts: String): Project {
        val p = project(*texts); pc.projects[p.id] = p.json
        store.connect("folder-1"); store.receive(pc.copy())
        return p
    }

    @Test fun `핸드폰에서 고친 답변은 앞뒤 글을 담은 새 쪽지가 된다`() {
        val p = joined("처음", "둘째")
        assertTrue(send().isEmpty())
        write(p.id, "핸드폰에서 고침")
        val first = send().single()
        assertEquals("question.content", first.kind)
        assertEquals(json("처음") to json("핸드폰에서 고침"), first.base to first.next)
        assertEquals(listOf("Jasoseorab", "folder-1", p.id, p.questions[0].id), listOf("app", "folderId", "projectId", "questionId").map(first.json::text))
        assertTrue(first.fileName.matches(Regex("note-\\d{13}-[0-9a-f]{24}\\.json")))
        assertTrue(send().isEmpty()) // 같은 글로 쪽지를 두 번 만들지 않는다.
        write(p.id, "또 고침")
        val second = send().single()
        assertEquals(first.id, second.json.text("after"))
        assertEquals(json("핸드폰에서 고침"), second.base)
        pc.receive(mail)
        assertEquals("또 고침", pc.question(p.id, p.questions[0].id)!!.text("content"))
    }

    @Test fun `PC가 아직 합치지 않은 동안에도 핸드폰에는 고친 글이 보인다`() {
        val p = joined("처음", "둘째")
        write(p.id, "핸드폰에서 고침"); send()
        pc.write(p.id, p.questions[1].id, "PC에서 고친 둘째")
        store.receive(pc.copy())
        assertEquals(listOf("핸드폰에서 고침", "PC에서 고친 둘째"), phone(p.id)!!.questions.map { it.content })
        sync()
        assertEquals(phone(p.id)!!.questions.map { it.content }, Project(pc.projects.getValue(p.id)).questions.map { it.content })
        assertTrue(send().isEmpty())
    }

    @Test fun `둘 다 고친 답변은 PC의 글을 덮지 않고, 고른 뒤에만 바뀐다`() {
        for (phoneWins in listOf(true, false)) {
            val p = project("처음"); pc.projects[p.id] = p.json; store.connect("folder-1"); store.receive(pc.copy())
            val qid = p.questions[0].id
            write(p.id, "핸드폰의 글"); pc.write(p.id, qid, "PC의 글")
            sync()
            assertEquals("PC의 글", pc.question(p.id, qid)!!.text("content"))
            assertEquals("핸드폰의 글", phone(p.id)!!.text())
            assertTrue("PC의 글" in store.history(p.id, qid).map { it.content })
            repeat(3) { sync() } // 고르기 전에는 몇 번을 이어도 그대로다.
            assertEquals("PC의 글", pc.question(p.id, qid)!!.text("content"))
            assertEquals("핸드폰의 글", phone(p.id)!!.text())
            pc.choose(phoneWins); sync()
            val chosen = if (phoneWins) "핸드폰의 글" else "PC의 글"
            assertEquals(chosen, pc.question(p.id, qid)!!.text("content"))
            assertEquals(chosen, phone(p.id)!!.text())
            assertTrue("핸드폰의 글" in store.history(p.id, qid).map { it.content } + phone(p.id)!!.text())
            assertTrue(send().isEmpty())
        }
    }

    @Test fun `보내 놓고 되돌린 글도 PC에 되돌려진다`() {
        val p = joined("처음")
        write(p.id, "바꿈"); send(); write(p.id, "처음")
        store.receive(pc.copy()) // PC가 아직 쪽지를 보지 못했다.
        sync()
        assertEquals("처음", pc.question(p.id, p.questions[0].id)!!.text("content"))
        assertEquals("처음", phone(p.id)!!.text())
    }

    @Test fun `처리 결과가 늦게 와도 PC에서 그 뒤에 고친 글을 되돌리지 않는다`() {
        val p = joined("처음"); val qid = p.questions[0].id
        write(p.id, "핸드폰의 글"); send(); pc.receive(mail)
        pc.write(p.id, qid, "PC에서 더 고침")
        store.receive(PcCopy(LinkedHashMap(pc.projects), emptyList(), emptyList(), emptyMap()))
        assertTrue(send().isEmpty())
        sync()
        assertEquals("PC에서 더 고침", phone(p.id)!!.text())
        assertEquals("PC에서 더 고침", pc.question(p.id, qid)!!.text("content"))
        assertTrue(send().isEmpty())
    }

    @Test fun `새 지원서와 소재, 바뀐 칸을 쪽지로 보내고 빈 메모와 예시는 보내지 않는다`() {
        val p = joined("처음")
        val made = store.save(project("새 글"))
        store.save(project("예시").withId("ex_1"))
        store.save(Material.new(now))
        val m = Material.new(now).edit("소재", "글", listOf("끈기"), now).also(store::save)
        store.save(phone(p.id)!!.edit(role = "제빵 2팀", deadline = "2027-01-31"))
        val notes = send()
        assertEquals(setOf("project.create", "project.update", "material.create"), notes.map { it.kind }.toSet())
        assertEquals(3, notes.size)
        val update = notes.first { it.kind == "project.update" }
        assertEquals(obj("role" to "제빵", "deadline" to ""), update.base)
        assertEquals(obj("role" to "제빵 2팀", "deadline" to "2027-01-31"), update.next)
        pc.receive(mail); store.receive(pc.copy())
        assertEquals("새 글", Project(pc.projects.getValue(made.id)).text())
        store.save(store.load().materials.first { it.id == m.id }.edit("소재", "더 쓴 글", listOf("끈기"), now))
        val more = send().single()
        assertEquals(setOf("notes", "notesRich"), (more.next as JsonObject).keys)
        sync()
        assertEquals("더 쓴 글", pc.materials.getValue(m.id).text("notes"))
        assertTrue(send().isEmpty())
    }

    // ---------- 버리기와 되돌리기 ----------
    private fun trash(id: String) = store.load().trash.find { it.id == id }
    private fun drop(pid: String, i: Int) { now += 1_000; phone(pid)!!.let { p -> store.drop(pid, p.questions[i].id); store.save(p.withQuestions(p.questions.filterIndexed { at, _ -> at != i })) } }
    private fun titles(p: JsonObject?) = p?.let(::Project)?.questions?.map { it.content }

    @Test fun `문항을 더하고 빼면 PC에서도 더해지고 빠진다`() {
        val p = joined("처음", "둘째")
        val q = Question.new("새 문항", limit).write("셋째", now)
        drop(p.id, 0)
        store.save(phone(p.id)!!.let { it.withQuestions(it.questions + q) })
        val notes = send()
        assertEquals(listOf("question.trash", "question.create"), notes.map { it.kind })
        assertEquals("처음", (notes[0].base as JsonObject).text("content"))
        store.receive(pc.copy()) // PC가 아직 빼지 않았다.
        assertEquals(listOf("둘째", "셋째"), phone(p.id)!!.questions.map { it.content })
        sync()
        for (json in listOf(pc.projects[p.id], phone(p.id)!!.json)) assertEquals(listOf("둘째", "셋째"), titles(json))
        assertTrue(send().isEmpty())
        // 알리기 전에 되돌린 문항은 없던 일이 된다.
        val before = phone(p.id)!!
        drop(p.id, 0); store.save(before)
        assertTrue(send().isEmpty())
        // 알린 뒤에 되돌리면 새 문항으로 돌아간다.
        drop(p.id, 0); send(); store.save(before)
        assertEquals(listOf("question.create"), send().map { it.kind })
        sync(); sync()
        for (json in listOf(pc.projects[p.id], phone(p.id)!!.json)) assertEquals(setOf("둘째", "셋째"), titles(json)!!.toSet())
        assertTrue(send().isEmpty())
    }

    @Test fun `핸드폰에서 버린 지원서는 고친 것까지 PC에 알린 뒤 PC에서도 휴지통으로 가고, 되돌리면 돌아온다`() {
        val p = joined("처음"); val other = project("남는 글"); pc.projects[other.id] = other.json; sync()
        write(p.id, "버리기 직전에 고침")
        store.deleteProject(p.id)
        assertEquals(listOf("question.content", "project.trash"), send().map { it.kind })
        store.receive(pc.copy()) // PC가 아직 보지 못했다. 다시 나타나면 안 된다.
        assertEquals(null, phone(p.id))
        val old = LinkedHashMap(pc.projects)
        sync()
        assertEquals("버리기 직전에 고침", titles(pc.bin[p.id])!!.single())
        store.receive(PcCopy(old, emptyList(), emptyList(), emptyMap(), readHandled(pc.lines))) // 처리 결과만 먼저 올라왔다.
        assertEquals(null, phone(p.id))
        repeat(2) { sync() }
        assertEquals(null, phone(p.id))
        assertTrue(send().isEmpty())

        store.restore(trash(p.id)!!)
        write(p.id, "되돌린 뒤에 고침")
        assertEquals(listOf("project.restore", "question.content"), send().map { it.kind })
        val without = pc.copy()
        store.receive(without) // PC가 아직 꺼내지 않았다고 핸드폰에서 도로 치우면 안 된다.
        assertEquals("되돌린 뒤에 고침", phone(p.id)!!.text())
        pc.receive(mail)
        store.receive(PcCopy(without.projects, emptyList(), emptyList(), emptyMap(), readHandled(pc.lines), binned = setOf(p.id)))
        assertEquals("되돌린 뒤에 고침", phone(p.id)!!.text())
        val result = store.receive(pc.copy())
        assertEquals(0, result.conflicts.size)
        assertEquals("되돌린 뒤에 고침", titles(pc.projects[p.id])!!.single())
        assertEquals("되돌린 뒤에 고침", phone(p.id)!!.text())
        assertTrue(send().isEmpty())
        // 그 뒤로는 전처럼 이어진다.
        pc.trash(p.id); sync()
        assertEquals(null, phone(p.id))
    }

    @Test fun `핸드폰이 본 뒤로 PC에서 고친 글은 버려지지 않고 핸드폰으로 돌아온다`() {
        val p = joined("처음", "둘째"); val qid = p.questions[0].id
        pc.write(p.id, qid, "PC에서 고침")
        store.deleteProject(p.id); send(); pc.receive(mail)
        val result = store.receive(pc.copy())
        assertEquals(listOf("구름빵집"), result.returned)
        assertEquals(listOf("PC에서 고침", "둘째"), phone(p.id)!!.questions.map { it.content })
        assertTrue(send().isEmpty())
        assertTrue(store.receive(pc.copy()).returned.isEmpty())

        pc.write(p.id, qid, "PC에서 또 고침")
        drop(p.id, 0); send(); pc.receive(mail)
        assertEquals(listOf("구름빵집 · 문항 1"), store.receive(pc.copy()).returned)
        assertEquals(listOf("PC에서 또 고침", "둘째"), phone(p.id)!!.questions.map { it.content })
        assertTrue(send().isEmpty())
        assertTrue(store.receive(pc.copy()).returned.isEmpty())
    }

    @Test fun `버린다고 하지 않은 글은 파일이 없어지거나 깨져도 PC에 버리라고 하지 않는다`() {
        val p = joined("처음", "둘째"); val m = Material.new(now).edit("소재", "글", emptyList(), now); pc.materials[m.id] = m.json; sync()
        val data = File(folder.root, "phone/data")
        File(data, "projects/${p.id}.json").writeText("{ 깨짐")
        File(data, "backups").deleteRecursively()
        File(data, "materials.json").delete()
        store.load()
        assertTrue(send().isEmpty())
        sync()
        assertEquals(listOf("처음", "둘째"), phone(p.id)!!.questions.map { it.content })
        assertEquals("소재", store.load().materials.single().name)
        // 이어지기 전에 버린 글과 PC가 모르는 글도 알리지 않는다.
        val mine = store.save(project("핸드폰에만 있는 글")); store.deleteProject(mine.id)
        assertTrue(send().isEmpty())
    }

    @Test fun `휴지통에서 완전히 지운 소재도 PC에서는 휴지통에만 들어가고, PC에서 되살리면 핸드폰에도 돌아온다`() {
        joined("처음"); val m = Material.new(now).edit("소재", "글", emptyList(), now); pc.materials[m.id] = m.json; sync()
        store.deleteMaterial(m.id); store.purge(trash(m.id)!!)
        val note = send().single()
        assertEquals("material.trash", note.kind)
        assertEquals("글", (note.base as JsonObject).text("notes"))
        repeat(2) { sync() }
        assertTrue(m.id in pc.bin && store.load().materials.isEmpty())
        now += 1_000; pc.restore(m.id, note); sync()
        assertEquals("글", store.load().materials.single().notes)
        assertTrue(send().isEmpty())

        // 휴지통에 둔 채로 PC에서 되살려도 같다.
        store.deleteMaterial(m.id); val again = send().single(); sync()
        now += 1_000; pc.restore(m.id, again); sync()
        assertEquals(listOf("글"), store.load().materials.map { it.notes })
        assertEquals(null, trash(m.id))
    }

    @Test fun `PC에서 버려 핸드폰에서도 치운 글을 핸드폰에서 되돌리면 PC에도 돌아간다`() {
        val p = joined("처음"); val m = Material.new(now).edit("소재", "글", emptyList(), now); pc.materials[m.id] = m.json
        val other = project("남는 글"); pc.projects[other.id] = other.json; sync()
        pc.trash(p.id); pc.trash(m.id); sync()
        assertEquals(null, phone(p.id)); assertTrue(store.load().materials.isEmpty())
        assertTrue(send().isEmpty())
        store.restore(trash(p.id)!!); store.restore(trash(m.id)!!)
        assertEquals(setOf("project.restore", "material.restore"), send().map { it.kind }.toSet())
        repeat(2) { sync() }
        assertEquals("처음", titles(pc.projects[p.id])!!.single())
        assertEquals("처음", phone(p.id)!!.text())
        assertEquals("글", store.load().materials.single().notes)
        assertTrue(m.id in pc.materials && send().isEmpty())
        // PC에서 버렸다가 PC에서 되살려도 돌아온다.
        pc.trash(p.id); sync(); assertEquals(null, phone(p.id))
        pc.restore(p.id); sync(); assertEquals("처음", phone(p.id)!!.text())
        assertTrue(send().isEmpty())
    }

    // ---------- 핸드폰에서 고르기 ----------
    private fun asks() = store.standing().choosing

    @Test fun `겹친 답변은 PC가 꺼져 있어도 핸드폰에서 두 글을 보고 고를 수 있다`() {
        for (seen in listOf(true, false)) for (phoneWins in listOf(true, false)) {
            val p = project("처음"); pc.projects[p.id] = p.json; store.connect("folder-1"); store.receive(pc.copy())
            val qid = p.questions[0].id
            write(p.id, "핸드폰의 글"); pc.write(p.id, qid, "PC의 글")
            if (seen) sync() else { send(); store.receive(pc.copy()) }
            val ask = asks().single()
            assertEquals(listOf("구름빵집", "문항 1", "content"), listOf(ask.name, ask.question, ask.field))
            assertEquals(json("PC의 글") to json("핸드폰의 글"), ask.pc to ask.phone)
            assertTrue(store.choose(ask, phoneWins))
            assertTrue(asks().isEmpty())
            val chosen = if (phoneWins) "핸드폰의 글" else "PC의 글"
            assertEquals(chosen, phone(p.id)!!.text())
            store.receive(pc.copy()) // PC가 아직 모른다. 고른 글이 흔들리면 안 된다.
            assertEquals(chosen, phone(p.id)!!.text())
            assertTrue(asks().isEmpty())
            repeat(2) { sync() }
            assertEquals(chosen, titles(pc.projects[p.id])!!.single())
            assertEquals(chosen, phone(p.id)!!.text())
            assertTrue(pc.asking.isEmpty() && asks().isEmpty() && send().isEmpty())
            assertTrue((store.history(p.id, qid).map { it.content } + phone(p.id)!!.text()).containsAll(listOf("핸드폰의 글")))
            assertTrue("PC의 글" in pc.past + titles(pc.projects[p.id])!!)
        }
    }

    @Test fun `고르고 나서 더 쓴 글도 이어지고, 그 사이 PC 글이 바뀌었으면 다시 묻는다`() {
        val p = joined("처음"); val qid = p.questions[0].id
        write(p.id, "핸드폰의 글"); pc.write(p.id, qid, "PC의 글"); sync()
        val old = asks().single()
        assertTrue(store.choose(old, true)); write(p.id, "고르고 더 쓴 글")
        assertTrue(asks().isEmpty())
        sync(); sync()
        assertEquals("고르고 더 쓴 글", titles(pc.projects[p.id])!!.single())
        assertTrue(asks().isEmpty() && send().isEmpty())
        assertTrue(!store.choose(old, false)) // 지나간 화면에서 눌러도 아무 일도 없다.

        write(p.id, "핸드폰 2"); pc.write(p.id, qid, "PC 2"); sync()
        val ask = asks().single()
        pc.write(p.id, qid, "PC 3")
        assertTrue(store.choose(ask, true))
        sync(); sync()
        assertEquals("PC 3", titles(pc.projects[p.id])!!.single())
        assertEquals(json("PC 3") to json("핸드폰 2"), asks().single().let { it.pc to it.phone })
        assertTrue(store.choose(asks().single(), false))
        write(p.id, "PC 3에 이어 쓴 글")
        repeat(2) { sync() }
        assertEquals("PC 3에 이어 쓴 글", titles(pc.projects[p.id])!!.single())
        assertTrue(pc.asking.isEmpty() && asks().isEmpty() && send().isEmpty())
    }

    @Test fun `지원서와 소재의 칸도 하나씩 고르고, 고르지 않은 핸드폰 글은 휴지통에 남는다`() {
        val p = joined("처음"); val m = Material.new(now).edit("소재", "글", emptyList(), now); pc.materials[m.id] = m.json; sync()
        store.save(phone(p.id)!!.edit(role = "핸드폰 직무", deadline = "2027-01-31")); store.save(m.edit("핸드폰 제목", "핸드폰 메모", emptyList(), now))
        pc.projects[p.id] = pc.projects.getValue(p.id).with("role" to "PC 직무"); pc.materials[m.id] = m.json.with("title" to "PC 제목", "notes" to "PC 메모")
        sync()
        assertEquals(listOf("role", "title", "notes"), asks().map { it.field })
        assertEquals("2027-01-31", pc.projects.getValue(p.id).text("deadline"))
        assertTrue(store.choose(asks()[0], false))
        assertTrue(store.choose(asks().first { it.field == "notes" }, true))
        assertTrue(store.choose(asks().single(), false))
        repeat(2) { sync() }
        assertEquals("PC 직무", phone(p.id)!!.role)
        for (json in listOf(pc.materials.getValue(m.id), store.load().materials.single().json)) assertEquals("PC 제목" to "핸드폰 메모", json.text("title") to json.text("notes"))
        assertTrue(store.load().trash.any { Material(it.json).title.startsWith("핸드폰 제목") })
        assertTrue(pc.asking.isEmpty() && asks().isEmpty() && send().isEmpty())
    }

    @Test fun `PC에서 지운 글을 핸드폰에서 고쳤으면 핸드폰에서 살리거나 버릴 수 있다`() {
        for (keep in listOf(true, false)) for (whole in listOf(true, false)) {
            val p = project("처음", "둘째"); pc.projects[p.id] = p.json; store.connect("folder-1"); store.receive(pc.copy())
            val qid = p.questions[1].id
            write(p.id, "핸드폰에서 고친 둘째", 1)
            if (whole) pc.trash(p.id) else pc.projects[p.id] = pc.projects.getValue(p.id).let { it.with("questions" to it.objects("questions").filterNot { q -> q.text("id") == qid }) }
            val other = project("남는 글"); pc.projects[other.id] = other.json
            repeat(2) { sync() }
            val ask = asks().single()
            assertEquals(Ask.Reason.Gone, ask.reason)
            assertEquals(json("핸드폰에서 고친 둘째"), ask.phone)
            assertTrue(store.choose(ask, keep))
            assertTrue(asks().isEmpty())
            repeat(3) { sync() }
            val want = if (keep) listOf("처음", "핸드폰에서 고친 둘째") else if (whole) null else listOf("처음")
            assertEquals("$keep $whole", want, phone(p.id)?.questions?.map { it.content })
            assertEquals("$keep $whole", want, titles(pc.projects[p.id]))
            assertTrue("$keep $whole", pc.asking.isEmpty() && asks().isEmpty() && send().isEmpty())
            assertTrue("핸드폰에서 고친 둘째" in store.history(p.id, qid).map { it.content } + trash(p.id)?.let { titles(it.json) }.orEmpty() + want.orEmpty())
        }
    }

    @Test fun `기다리는 쪽지가 있는 글은 PC에서 지워도 핸드폰에서 치우지 않는다`() {
        val a = joined("처음"); val b = project("남는 글"); pc.projects[b.id] = b.json; sync()
        write(a.id, "핸드폰에서 고침"); send()
        pc.trash(a.id); sync()
        assertEquals("핸드폰에서 고침", phone(a.id)!!.text())
        pc.trash(b.id); val c = project("새 글"); pc.projects[c.id] = c.json; sync()
        assertEquals("남는 글", (phone(b.id) ?: store.load().trash.map { Project(it.json) }.single { it.id == b.id }).text())
    }

    @Test fun `PC에서 지운 글을 핸드폰에서 고쳤으면, PC에서 지우기로 고른 뒤에만 핸드폰에서도 치운다`() {
        val p = joined("처음", "둘째"); val other = project("남는 글"); pc.projects[other.id] = other.json; sync()
        val q = p.questions[1].id
        write(p.id, "핸드폰에서 고친 둘째", 1)
        pc.projects[p.id] = pc.projects.getValue(p.id).let { it.with("questions" to it.objects("questions").filterNot { x -> x.text("id") == q }) }
        repeat(2) { sync() }
        assertEquals(listOf("처음", "핸드폰에서 고친 둘째"), phone(p.id)!!.questions.map { it.content })
        pc.choose(phone = false); sync()
        assertEquals(listOf("처음"), phone(p.id)!!.questions.map { it.content })
        assertTrue("핸드폰에서 고친 둘째" in store.history(p.id, q).map { it.content })

        write(p.id, "핸드폰에서 고침"); pc.trash(p.id)
        repeat(2) { sync() }
        assertEquals("핸드폰에서 고침", phone(p.id)!!.text())
        pc.choose(phone = false); sync()
        assertEquals(null, phone(p.id))
        assertEquals("핸드폰에서 고침", store.load().trash.map { Project(it.json) }.single { it.id == p.id }.text())
        assertTrue(send().isEmpty())
    }

    @Test fun `빈 폴더나 다른 사람의 폴더를 읽어도 핸드폰의 글을 치우지 않는다`() {
        val p = joined("처음")
        store.receive(PcCopy(emptyMap(), emptyList(), emptyList(), emptyMap()))
        val other = project("남의 글")
        store.receive(PcCopy(mapOf(other.id to other.json), emptyList(), emptyList(), emptyMap()))
        assertEquals("처음", phone(p.id)!!.text())
        store.receive(pc.copy())
        assertTrue(send().isEmpty())
    }

    @Test fun `핸드폰 백업으로 새 핸드폰에 옮기면 기다리던 쪽지도 이어진다`() {
        val p = joined("처음"); write(p.id, "핸드폰에서 고침"); val notes = send()
        val file = folder.newFile().also { store.exportBackup(it.outputStream()) }
        store = Store(File(folder.root, "new/data"), { now }, ZoneOffset.UTC)
        store.importBackup(file)
        assertTrue(send().isEmpty())
        assertEquals("folder-1", store.connection!!.folderId)
        pc.receive(notes); store.receive(pc.copy())
        assertEquals("핸드폰에서 고침", phone(p.id)!!.text())
        write(p.id, "새 핸드폰에서 또 고침")
        assertEquals(json("핸드폰에서 고침"), send().single().base)
    }

    @Test fun `어떤 순서로 고치고 이어도 쓴 글은 어딘가에 남는다`() {
        repeat(150) { seed ->
            val r = Random(seed)
            store = Store(File(folder.root, "r$seed/data"), { now }, ZoneOffset.UTC)
            val pc = FakePc(); val mail = mutableListOf<Note>()
            val p = project("가", "나"); pc.projects[p.id] = p.json
            val m = Material.new(now).edit("소재", "메모", emptyList(), now); pc.materials[m.id] = m.json
            store.connect("folder-1"); store.receive(pc.copy())
            val written = mutableSetOf("가", "나")
            var n = 0; var arrived = 0
            fun send() { store.writeNotes().let { store.markSent(it.mapTo(HashSet(), Note::id)); mail += it } }
            repeat(30) {
                now += r.nextLong(1, 400_000)
                val i = r.nextInt(2); val qid = p.questions[i].id
                when (r.nextInt(8)) {
                    0, 1 -> { val t = "핸드폰 ${n++}"; written += t; phone(p.id)!!.let { store.save(it.replace(it.questions[i].write(t, now))) } }
                    2 -> { val t = "PC ${n++}"; written += t; pc.write(p.id, qid, t) }
                    3 -> send()
                    4 -> { arrived = r.nextInt(arrived, mail.size + 1); pc.receive(mail.take(arrived).shuffled(r)) } // 늦게, 뒤섞여 온다.
                    5 -> store.receive(pc.copy())
                    6 -> store.receive(PcCopy(LinkedHashMap(pc.projects), pc.materials.values.toList(), emptyList(), emptyMap())) // 결과 파일만 아직 안 왔다.
                    7 -> pc.choose(r.nextBoolean())
                }
            }
            // 모두 이어지고 다 고르고 나면 양쪽이 같다.
            repeat(4) { send(); repeat(mail.size) { pc.receive(mail) }; store.receive(pc.copy()); pc.choose(r.nextBoolean()); store.receive(pc.copy()) }
            val mine = phone(p.id)!!
            assertEquals("seed $seed", Project(pc.projects.getValue(p.id)).questions.map { it.content }, mine.questions.map { it.content })
            assertTrue("seed $seed", store.writeNotes().isEmpty())
            val kept = pc.past + mine.questions.map { it.content } + mine.questions.flatMap { q -> store.history(p.id, q.id).map { it.content } }
            // 핸드폰에서 3분 안에 이어 고친 글은 한 덩어리로 보므로, 핸드폰에서 PC로 가거나 화면에서 밀려난 글만 따진다.
            val shown = mail.filter { it.kind == "question.content" }.map { (it.next as JsonPrimitive).content }
            assertEquals("핸드폰에서 쓰지 않은 글을 PC에 보내면 안 된다. seed $seed", emptyList<String>(), shown.filterNot { it.startsWith("핸드폰") })
            assertEquals("seed $seed", emptyList<String>(), (written.filter { it.startsWith("PC") } + shown).filterNot(kept::contains))
        }
    }

    @Test fun `버리고 되돌리고 고르기를 어떤 순서로 섞어도 글이 사라지지 않고, 끝에는 양쪽이 같다`() {
        for (seed in (System.getenv("SEEDS") ?: "0-120").split("-").let { (a, b) -> a.toInt()..b.toInt() }) {
            val r = Random(seed)
            store = Store(File(folder.root, "t$seed/data"), { now }, ZoneOffset.UTC)
            val pc = FakePc(); val mail = mutableListOf<Note>()
            val p = project("가", "나"); pc.projects[p.id] = p.json
            val other = project("남는 글"); pc.projects[other.id] = other.json
            val m = Material.new(now).edit("소재", "메모", emptyList(), now); pc.materials[m.id] = m.json
            store.connect("folder-1"); store.receive(pc.copy())
            val ops = mutableListOf<String>()
            val written = mutableSetOf<String>(); val seen = mutableSetOf<String>()
            var n = 0; var arrived = 0
            fun send() { store.writeNotes().let { store.markSent(it.mapTo(HashSet(), Note::id)); mail += it } }
            fun mine() = store.load().materials.find { it.id == m.id }
            fun look() { // PC와 핸드폰, 두 휴지통과 지난 글 어디에든 있는 글
                seen += pc.past; for (json in pc.projects.values + pc.bin.values) seen += titles(json)!!
                for (json in pc.materials.values + pc.bin.values) seen += json.text("notes")
                val shelf = store.load()
                for (x in shelf.projects) seen += x.questions.map { it.content }
                for (x in shelf.trash) { seen += titles(x.json)!!; seen += x.json.text("notes") }
                for (q in p.questions) seen += store.history(p.id, q.id).map { it.content }
                seen += shelf.materials.map { it.notes }
            }
            repeat(40) {
                now += r.nextLong(1, 400_000)
                val i = r.nextInt(2); val qid = p.questions[i].id
                val live = phone(p.id)
                val op = r.nextInt(16)
                val said = { "$op phone=${phone(p.id)?.questions?.map { it.content }} pc=${titles(pc.projects[p.id])}" }
                when (op) {
                    0, 1 -> live?.question(qid)?.let { q -> val t = "핸드폰 ${n++}"; store.save(live.replace(q.write(t, now))) }
                    2 -> pc.question(p.id, qid)?.let { val t = "PC ${n++}"; written += t; pc.write(p.id, qid, t); pc.projects[p.id] = pc.projects.getValue(p.id).with("updatedAt" to now) }
                    3, 4 -> send()
                    5, 6 -> { arrived = r.nextInt(arrived, mail.size + 1); pc.receive(mail.take(arrived).shuffled(r)) }
                    7, 8 -> store.receive(pc.copy())
                    9 -> if (live != null) store.deleteProject(p.id) else trash(p.id)?.let(store::restore)
                    10 -> if (live != null && live.questions.size > 1) { store.drop(p.id, live.questions[0].id); store.save(live.withQuestions(live.questions.drop(1))) }
                    11 -> store.standing().choosing.randomOrNull(r)?.let { store.choose(it, r.nextBoolean()) }
                    12 -> mine()?.let { store.save(it.edit("소재", "핸드폰 메모 ${n++}", emptyList(), now)) }
                    13 -> if (mine() != null) store.deleteMaterial(m.id) else trash(m.id)?.let(store::restore)
                    14 -> pc.materials[m.id]?.let { val t = "PC 메모 ${n++}"; written += t; pc.past += it.text("notes"); pc.materials[m.id] = it.with("notes" to t, "updatedAt" to now) }
                    15 -> if (p.id in pc.projects) pc.trash(p.id) else if (p.id in pc.bin) pc.restore(p.id, mail.lastOrNull { it.kind == "project.trash" && it.id in pc.done })
                }
                ops += said()
            }
            repeat(6) { send(); repeat(mail.size) { pc.receive(mail) }; now += if (it == 2) 90_000_000 else 1_000; store.receive(pc.copy()); store.standing().choosing.firstOrNull()?.let { store.choose(it, r.nextBoolean()) } }
            while (store.standing().choosing.isNotEmpty()) { store.choose(store.standing().choosing[0], true); send(); repeat(mail.size) { pc.receive(mail) }; now += 1_000; store.receive(pc.copy()) }
            look()
            val story = "seed $seed \n${ops.joinToString("\n")}\n${mail.joinToString("\n") { it.kind + it.id.take(4) + " " + it.question.take(3) + it.json["base"].toString().take(30) + " → " + it.json["next"].toString().take(30) + it.json["use"] }}\n${pc.lines.joinToString("\n")}"
            assertEquals(story, titles(pc.projects[p.id])?.sorted(), phone(p.id)?.questions?.map { it.content }?.sorted())
            assertEquals(story, pc.materials[m.id]?.text("notes"), mine()?.notes)
            assertTrue(story, pc.asking.isEmpty())
            assertTrue("seed $seed", store.writeNotes().isEmpty())
            assertEquals(story, emptyList<String>(), (written + mail.filter { it.kind == "question.content" }.map { (it.next as JsonPrimitive).content }).filterNot(seen::contains))
        }
    }

    @Test fun `PC판이 시험해 볼 쪽지 만들기`() {
        val p = joined("동네 도서관에서 어린이 낭독 모임을 도왔습니다.", "")
        write(p.id, "동네 도서관에서 여섯 달 동안 어린이 낭독 모임을 도왔습니다."); send()
        write(p.id, "빵 굽는 법을 글로 옮기는 사람이 되고 싶습니다.", 1)
        store.save(phone(p.id)!!.edit(role = "제빵 기록", deadline = "2027-01-31T18:00"))
        val made = store.save(project("달을 닮은 쿠키를 구웠습니다."))
        val m = Material.new(now).edit("식빵 백 번", "아흔아홉 번 태웠다.", listOf("끈기"), now).also(store::save)
        val s = Spec.new(SpecKind.Lang, now).edit(mapOf("name" to "고양이어 능력시험", "score" to "3급"), now).also(store::save)
        send(); now += 1_000
        store.save(m.edit("식빵 백 번", "아흔아홉 번 태우고 한 번 구웠다.", listOf("끈기", "빵"), now))
        store.save(s.edit(mapOf("score" to "2급"), now))
        store.save(phone(p.id)!!.let { it.withQuestions(it.questions + Question.new("새 문항", limit).write("새로 쓴 답변", now)) })
        send()
        val out = File("build/notes-sample").apply { deleteRecursively(); mkdirs() }
        File(out, "data/projects").mkdirs()
        File(out, "data/projects/${p.id}.json").writeText(p.json.stringify(2))
        File(out, "Jasoseorab-Phone").mkdirs()
        for (n in mail) File(out, "Jasoseorab-Phone/${n.fileName}").writeText(n.json.stringify(2))
        // 다 합친 뒤에 PC에 있어야 할 모습
        val shelf = store.load()
        File(out, "expected.json").writeText(obj("projects" to shelf.projects.filter { it.id == p.id || it.id == made.id }.map { it.json },
            "materials" to JsonArray(shelf.materials.map { it.json }), "specs" to JsonArray(shelf.specs.map { it.json })).stringify(2))
        assertEquals(setOf("question.content", "question.create", "project.update", "project.create", "material.create", "material.update", "spec.create", "spec.update"), mail.map { it.kind }.toSet())
    }
}
