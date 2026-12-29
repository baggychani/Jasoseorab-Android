package io.github.baggychani.jasoseorab.core

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.util.zip.ZipFile

class ArchiveHistoryTest {
    @get:Rule val folder = TemporaryFolder()
    private val root by lazy { File(folder.root, "phone/data") }
    private val pc by lazy { File(folder.root, "PC") }
    private var now = 1_800_000_000_000L
    private val store by lazy { Store(root, { now }) }
    private val q = Question.new("우리 동네", Limit()).write("처음", now)
    private val p = Project.new("구름 가게", "제빵", "2028-01-03", Limit(), listOf(q))
    private val path get() = "history/${p.id}"
    private val marks get() = "$path/marks/${q.id}.json"
    private val rows get() = "$path/${q.id}.jsonl"
    private fun file(name: String, data: String) = File(pc, name).apply { parentFile.mkdirs(); writeText(data) }
    private fun receive(project: Project = p) {
        file("projects/${p.id}.json", project.json.with("updatedAt" to now).stringify())
        store.receive(readFolder(pc))
    }
    private fun mine() = store.load().projects.single()
    private fun past() = store.history(p.id, q.id)
    private fun row(id: String, content: String, t: Long = now) =
        obj("id" to id, "type" to "auto", "t" to t, "content" to content).stringify() + "\n"
    private fun marked(name: String, star: Boolean) = obj("name" to name, "starred" to star)

    @Test fun `보관과 고정은 독립적이며 작성 중이어도 보관하면 마감에서 빠진다`() {
        val old = Project(p.json.with("future" to 8))
        val put = store.save(old.pin(true).archive(now))
        assertTrue(mine().pinned && mine().isArchived)
        assertEquals(2028, put.year)
        assertTrue(remindersOf(listOf(put)).isEmpty())
        assertEquals(1, store.load().search("2028 처음").size)
        val back = store.save(put.archive(null))
        assertFalse(back.isArchived)
        assertEquals(JsonNull, back.json["archivedAt"])
        assertEquals(3, remindersOf(listOf(back)).size)
        assertEquals(8L, back.json.number("future"))
        assertTrue(back.pinned)
    }

    @Test fun `옛 PC가 보관을 못 받아도 직무와 본문은 따로 들어간다`() {
        store.connect("folder-1"); receive()
        store.save(mine().archive(now).edit(role = "포장"))
        val batch = store.writeNotes()
        val archive = batch.single { "archivedAt" in it.after }
        assertEquals(setOf("archivedAt"), archive.after.keys)
        assertEquals("포장", (batch.single { "role" in it.after }.next as JsonObject).text("role"))
        store.save(mine().replace(q.write("새 글", now)))
        val answer = store.writeNotes().single { it.kind == "question.content" }
        assertNotEquals(archive.id, answer.json.text("after"))
        receive()
        assertTrue(mine().isArchived)
        assertEquals("새 글", mine().questions.single().content)
        store.save(mine().archive(null))
        assertEquals(JsonNull, store.writeNotes().last { "archivedAt" in it.after }.after["archivedAt"])
    }

    @Test fun `핸드폰에서 버렸어도 PC에서 보관했다면 보관된 상태로 돌아온다`() {
        store.connect("folder-1"); receive()
        store.deleteProject(p.id)
        val trash = store.writeNotes().single()
        assertEquals("project.trash", trash.kind)
        file("history/phone-notes/2027-01.jsonl", obj("id" to trash.id, "result" to "chosen", "reason" to "changed", "t" to now).stringify())
        receive(p.archive(now))
        assertTrue(mine().isArchived)
        assertTrue(store.writeNotes().isEmpty())
    }

    @Test fun `본문은 한 번만 저장하고 별표와 이름은 핸드폰 백업에서도 이어진다`() {
        store.save(p)
        store.keep(p.id, q.id, "둘", "auto", "")
        store.keep(p.id, q.id, "처음", "auto", "")
        now += 300_000
        store.save(p)
        assertEquals(2, File(root, rows).readLines().size)
        store.editHistory(p.id, q.id, past().first().id, "  시작  ", true)
        assertEquals("시작", past().first().name)
        val backup = File(folder.root, "phone.zip")
        backup.outputStream().use(store::exportBackup)
        ZipFile(backup).use { assertNotNull(it.getEntry("data/$marks")) }
        val other = Store(File(folder.root, "new/data"))
        other.importBackup(backup)
        assertEquals(past(), other.history(p.id, q.id))
        assertTrue(other.history(p.id, q.id).first().starred)
        assertThrows(IllegalArgumentException::class.java) { store.editHistory(p.id, q.id, past().first().id, "가".repeat(101), true) }
    }

    @Test fun `예전 중복의 최초 번호와 마지막 시각에 별표가 붙고 모르는 칸도 남는다`() {
        file(rows, row("one", "둘", 1) + row("two", "셋", 2) + row("three", "둘", 3))
        file(marks, obj("one" to marked("붙인 이름", true).with("extra" to 42), "later" to marked("나중", false)).stringify())
        receive()
        assertEquals(listOf("셋", "둘"), past().map { it.content })
        val s = past().last()
        assertEquals("one", s.id)
        assertEquals(3L, s.at)
        assertTrue(s.starred)
        store.editHistory(p.id, q.id, s.id, "", false)
        val saved = parseJson(File(root, marks).readText()) as JsonObject
        assertEquals(42L, (saved["one"] as JsonObject).number("extra"))
        assertEquals(marked("나중", false), saved["later"])
        assertEquals("", past().last().name)
    }

    @Test fun `먼저 온 처리 결과와 뒤늦은 별표 파일을 구분하고 서로 다른 번호를 본문으로 연결한다`() {
        store.connect("folder-1"); receive()
        store.keep(p.id, q.id, "한 글", "auto", "")
        val localId = past().single().id
        file(rows, row("pc1", "한 글", now + 2))
        file(marks, obj("pc1" to marked("첫 글", false)).stringify())
        receive()
        assertEquals("첫 글", past().single().name)
        store.editHistory(p.id, q.id, past().single().id, "다듬은 글", true)
        val note = store.writeNotes().single()
        assertEquals("history.mark", note.kind)
        assertEquals("한 글", note.json.text("content"))
        assertEquals(marked("첫 글", false), note.base)
        assertEquals(marked("다듬은 글", true), note.next)
        store.markSent(setOf(note.id))
        assertTrue(Store(root).writeNotes().isEmpty())
        file("history/phone-notes/2027-01.jsonl", obj("id" to note.id, "result" to "applied", "t" to now,
            "mark" to marked("다듬은 글", true).with("id" to "pc1")).stringify())
        receive()
        assertEquals("다듬은 글", past().single().name)
        file(marks, obj("pc1" to marked("다듬은 글", true)).stringify())
        receive()
        assertTrue(store.openNotes().isEmpty())
        file(marks, obj("pc1" to marked("PC에서 수정", false)).stringify())
        receive()
        assertEquals("PC에서 수정", past().single().name)
        assertFalse(past().single().starred)
        assertTrue(File(root, rows).readText().contains(localId))
    }

    @Test fun `표시 파일을 읽을 수 없을 때 지원서를 부분 반영하지 않는다`() {
        store.connect("folder-1"); receive()
        file(marks, "{")
        assertThrows(IOException::class.java) { receive(p.edit(name = "받지 않을 이름")) }
        assertEquals(p.name, mine().name)
    }

    @Test fun `과거 수동 저장의 이름을 이미 핸드폰에 있는 본문에도 보여 준다`() {
        store.connect("folder-1"); receive()
        store.keep(p.id, q.id, "초안", "auto", "")
        file(rows, obj("id" to "s1", "type" to "manual", "label" to "첫 번째", "content" to "초안").stringify())
        receive()
        assertEquals("첫 번째", past().single().name)
        file(marks, obj("s1" to marked("", true)).stringify())
        receive()
        assertEquals("", past().single().name)
        assertTrue(past().single().starred)
    }

    @Test fun `연동 전에 버렸던 글은 꺼내기 전에 보내지 않고 완전히 지우면 전송할 글도 지운다`() {
        store.save(p)
        store.rememberAnswer(p.id, q.id, q.content, "잊지 말기")
        val trashed = store.deleteProject(p.id)
        store.connect("folder-1")
        assertTrue(store.writeNotes().isEmpty())
        assertTrue(store.openNotes().isEmpty())
        store.purge(trashed)
        assertFalse(File(root, "../notes/marks/${p.id}.json").exists())
        assertTrue(store.writeNotes().isEmpty())
    }

    @Test fun `추가한 두 문항의 첫 표시는 각각 그 문항을 먼저 만든 뒤에 들어간다`() {
        store.connect("folder-1"); receive()
        val more = listOf("반죽", "굽기").map { Question.new(it, Limit()).write("내가 한 일 $it", now) }
        store.save(mine().withQuestions(listOf(q) + more))
        for (question in more) store.rememberAnswer(p.id, question.id, question.content, question.title)
        val notes = store.writeNotes()
        for (question in more) {
            val first = notes.single { it.question == question.id && it.kind == "question.create" }
            val next = notes.single { it.question == question.id && it.kind == "history.mark" }
            assertEquals(first.id, next.json.text("after"))
            assertEquals("folder-1", next.json.text("folderId"))
        }
    }

    @Test fun `문항을 빼기 직전에 저장한 글은 이전 글과 함께 남는다`() {
        store.save(p)
        store.keep(p.id, q.id, "방금 고친 글", "guard", "문항 삭제 전 보관")
        store.save(p.withQuestions(emptyList()))
        assertEquals(setOf(q.content, "방금 고친 글"), past().map { it.content }.toSet())
    }

    @Test fun `다른 폴더로 보내기로 한 표시의 주소를 고쳐 쓰지 않는다`() {
        store.connect("folder-1"); receive()
        store.rememberAnswer(p.id, q.id, "보내지 않을 초안", "남겨 둔 표시")
        val queue = File(root, "../notes/marks/${p.id}.json")
        queue.writeText(queue.readText().replace("folder-1", "folder-2"))
        assertThrows(IOException::class.java) { store.writeNotes() }
        assertEquals("folder-2", store.openNotes().single().folderId)
    }

    @Test fun `이전 PC가 같은 번호의 소재를 이미 받았다고 해도 원래 글을 남겨 둔다`() {
        val here = Material.new(now).edit("반죽", "핸드폰 메모", emptyList(), now)
        val there = here.edit("반죽", "PC에서 쓴 메모", emptyList(), now + 500)
        store.save(here)
        store.connect("folder-1")
        val note = store.writeNotes().single()
        file("materials.json", json(listOf(there.json)).stringify())
        file("history/phone-notes/2027-01.jsonl", obj("id" to note.id, "result" to "applied", "existed" to true, "t" to now).stringify())
        receive()
        receive()
        assertEquals("PC에서 쓴 메모", store.load().materials.single().json.text("notes"))
        assertEquals("핸드폰 메모", store.trash().single().json.text("notes"))
    }

    @Test fun `제출한 지원서에 새 문항을 추가했다가 보류되면 제출을 풀기 전에 다시 보내지 않는다`() {
        store.connect("folder-1")
        val submitted = p.edit(status = ProjectStatus.Submitted)
        receive(submitted)
        val other = Question.new("새 목표", Limit()).write("새로 쓴 글", now)
        store.save(mine().withQuestions(listOf(q, other)))
        val sent = store.writeNotes().single()
        store.markSent(setOf(sent.id))
        file("history/phone-notes/2027-01.jsonl", obj("id" to sent.id, "result" to "kept",
            "t" to now, "reason" to "gone", "keep" to listOf("title", "content")).stringify())
        receive(submitted)
        val ask = store.standing().choosing.single()
        assertTrue(ask.locked)
        assertFalse(store.choose(ask, true))
        assertTrue(store.writeNotes().isEmpty())
        assertEquals("새로 쓴 글", mine().question(other.id)?.content)
        receive(p)
        val unlocked = store.standing().choosing.single()
        assertFalse(unlocked.locked)
        assertTrue(store.choose(unlocked, true))
        assertEquals("question.create", store.writeNotes().single().kind)
    }

    @Test fun `새 연결에서 사라진 소재는 PC가 휴지통을 확인한 뒤에만 치운다`() {
        val here = Material.new(now).edit("반죽", "남겨 둔 글", emptyList(), now)
        store.save(here)
        store.connect("folder-1")
        val note = store.writeNotes().single()
        file("materials.json", "[]")
        val response = obj("id" to note.id, "result" to "applied", "existed" to true, "t" to now)
        val journal = file("history/phone-notes/2027-01.jsonl", response.stringify())
        receive()
        assertEquals("남겨 둔 글", store.load().materials.single().json.text("notes"))
        journal.writeText(response.with("reason" to "gone").stringify())
        receive()
        assertTrue(store.load().materials.isEmpty())
        assertEquals("남겨 둔 글", store.trash().single().json.text("notes"))
        assertTrue(store.openNotes().isEmpty())
    }

    @Test fun `같은 번호가 다른 본문을 가리킬 때 원래 본문의 이름과 별표를 보존한다`() {
        store.connect("folder-1"); receive()
        store.keep(p.id, q.id, "내가 쓴 첫 글", "auto", "")
        val original = past().single()
        File(root, marks).apply { parentFile.mkdirs(); writeText(obj(original.id to marked("내 이름", true)).stringify()) }
        file(rows, row(original.id, "다른 글", now - 5000))
        file(marks, obj(original.id to marked("PC 이름", false)).stringify())
        receive()
        receive()
        val both = past().associateBy { it.content }
        assertEquals(2, both.size)
        assertEquals(original.id, both.getValue(original.content).id)
        assertEquals("내 이름", both.getValue(original.content).name)
        assertTrue(both.getValue(original.content).starred)
        assertEquals("PC 이름", both.getValue("다른 글").name)
        assertFalse(both.getValue("다른 글").starred)
    }
}
