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
        val asking = LinkedHashMap<String, Note>()

        private fun log(note: Note, result: String, keep: List<String> = emptyList()) { lines += obj("id" to note.id, "t" to now, "kind" to note.kind, "result" to result, "keep" to keep).stringify() }

        fun question(pid: String, qid: String) = projects[pid]?.objects("questions")?.find { it.text("id") == qid }
        fun write(pid: String, qid: String, text: String) { question(pid, qid)?.let { past += it.text("content"); put(pid, qid, "content" to text) } }
        private fun put(pid: String, qid: String, vararg to: Pair<String, Any?>) { projects[pid] = projects.getValue(pid).let { p -> p.with("questions" to p.objects("questions").map { if (it.text("id") == qid) it.with(*to) else it }) } }

        fun receive(notes: List<Note>) {
            for (n in notes) {
                if (n.id in done) continue
                val after = n.json.text("after")
                if (after.isNotEmpty() && after !in done) continue // 앞 쪽지가 올 때까지 기다린다.
                done += n.id
                val keep = apply(n, choose = false)
                if (keep.isEmpty()) log(n, "applied") else { asking[n.id] = n; log(n, "kept", keep) }
            }
        }

        fun choose(phone: Boolean) {
            for (n in asking.values) { if (phone) apply(n, choose = true); log(n, "chosen") }
            asking.clear()
        }

        private fun apply(n: Note, choose: Boolean): List<String> {
            val pid = n.json.text("projectId"); val qid = n.json.text("questionId"); val id = pid.ifEmpty { n.json.text("itemId") }
            val table = if (pid.isEmpty()) materials else projects
            fun fields(target: JsonObject, put: (List<Pair<String, Any?>>) -> Unit): List<String> {
                val base = n.base as JsonObject; val next = n.next as JsonObject
                val (ok, no) = next.keys.partition { val v = target[it] ?: JsonNull; choose || v == base[it] || v == next[it] }
                put(ok.map { it to next[it].takeUnless { v -> v is JsonNull } })
                return no
            }
            return when (n.kind) {
                "question.content" -> {
                    val q = question(pid, qid) ?: return listOf("content")
                    val text = q.text("content"); val next = (n.next as JsonPrimitive).content
                    if (text == next) return emptyList()
                    past += next
                    if (!choose && json(text) != n.base) return listOf("content")
                    write(pid, qid, next); emptyList()
                }
                "question.update" -> fields(question(pid, qid) ?: return (n.next as JsonObject).keys.toList()) { put(pid, qid, *it.toTypedArray()) }
                "question.create" -> { if (pid in projects && question(pid, qid) == null) projects[pid] = projects.getValue(pid).let { it.with("questions" to it.objects("questions") + (n.next as JsonObject)) }; emptyList() }
                "project.create", "material.create" -> { table.putIfAbsent(id, n.next as JsonObject); emptyList() }
                else -> fields(table[id] ?: return (n.next as JsonObject).keys.toList()) { table[id] = table.getValue(id).with(*it.toTypedArray()) }
            }
        }

        fun copy() = PcCopy(LinkedHashMap(projects), materials.values.toList(), emptyList(), emptyMap(), readHandled(lines))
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

    @Test fun `문항을 더하면 보내고, 핸드폰에서 지운 것은 보내지 않는다`() {
        val p = joined("처음", "둘째")
        val q = Question.new("새 문항", limit).write("셋째", now)
        store.save(phone(p.id)!!.let { it.withQuestions(it.questions.drop(1) + q) })
        assertEquals(listOf("question.create"), send().map { it.kind })
        sync()
        assertEquals(listOf("처음", "둘째", "셋째"), Project(pc.projects.getValue(p.id)).questions.map { it.content })
        assertEquals(listOf("둘째", "셋째"), phone(p.id)!!.questions.map { it.content })
        store.deleteProject(p.id)
        assertTrue(send().isEmpty())
        sync()
        assertTrue(p.id in pc.projects)
        assertEquals(null, phone(p.id))
    }

    @Test fun `기다리는 쪽지가 있는 글은 PC에서 지워도 핸드폰에서 치우지 않는다`() {
        val a = joined("처음"); val b = project("남는 글"); pc.projects[b.id] = b.json; sync()
        write(a.id, "핸드폰에서 고침"); send()
        pc.projects.remove(a.id); sync()
        assertEquals("핸드폰에서 고침", phone(a.id)!!.text())
        pc.projects.remove(b.id); val c = project("새 글"); pc.projects[c.id] = c.json; sync()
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

        write(p.id, "핸드폰에서 고침"); pc.projects.remove(p.id)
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
