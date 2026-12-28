package io.github.baggychani.jasoseorab.core

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** 실제 PC 저장소와 핸드폰 저장소 사이에서 파일이 하나씩 늦게 오는 경우도 확인한다. */
class ArchivePcLoopTest {
    @get:Rule val folder = TemporaryFolder()
    private val original = "달빛을 모아 빵을 구웠어요."

    private fun paired(test: Pairing.() -> Unit) {
        val path = System.getProperty("jasoseorab.pc").orEmpty()
        assumeTrue("PC판 폴더를 알려 주지 않았다", path.isNotEmpty())
        FakeDrive().use { cloud ->
            Pairing(path, cloud).use { it.start(); it.test(); it.settled() }
        }
    }

    private inner class Pairing(path: String, private val cloud: FakeDrive) : AutoCloseable {
        private val root = folder.root
        private val node = ProcessBuilder("node", File("../dev/pc-loop.js").canonicalPath, path, root.path)
            .redirectError(ProcessBuilder.Redirect.INHERIT).start()
        private val out = node.outputStream.bufferedWriter()
        private val answers = node.inputStream.bufferedReader()
        private val net = PcDrive(Drive(cloud.token, cloud.host), File(root, "cache"))
        private val data = File(root, "phone/data")
        val store = Store(data)
        lateinit var pid: String
        lateinit var qid: String

        private fun request(body: JsonObject): JsonObject {
            out.write(body.stringify() + "\n")
            out.flush()
            val answer = parseJson(answers.readLine() ?: error("PC판이 꺼졌다")) as JsonObject
            check("error" !in answer) { answer.text("error") }
            return answer
        }
        fun pc(action: String, vararg fields: Pair<String, Any?>) =
            request(obj("do" to action, "pid" to pid, "qid" to qid, *fields)).getValue("ok")

        fun start() {
            val q = Question.new("지원 동기", Limit()).write(original, 1)
            val draft = Project.new("구름빵집", "제빵", "2031-08-24", Limit(), listOf(q))
            val created = Project(request(obj("do" to "create", "project" to draft.json))["ok"] as JsonObject)
            pid = created.id
            qid = created.questions.single().id
            cloud.put("Jasoseorab/jasoseorab.storage.json", """{"app":"Jasoseorab","version":1,"id":"folder-1"}""")
            store.connect("folder-1")
            receive()
            assertEquals(original, mine().question(qid)?.content)
        }

        fun mine() = store.load().projects.single { it.id == pid }
        fun inspect() = pc("inspect") as JsonObject
        fun theirs() = Project(inspect().getValue("project") as JsonObject)
        fun past(body: String = original) = store.history(pid, qid).single { it.content == body }
        fun pcPast(body: String = original) = inspect().objects("history").single { it.text("content") == body }
        fun pcMark(id: String, name: String, star: Boolean) {
            pc("mark", "id" to id, "name" to name, "starred" to star)
        }

        fun receive(pick: (String) -> Boolean = { true }): ImportResult {
            cloud.upload(File(root, "Jasoseorab"), "Jasoseorab", pick)
            return store.receive(checkNotNull(net.read(net.folders().single())))
        }

        fun send(): List<Note> {
            val notes = store.writeNotes()
            net.send(store.openNotes()) { store.markSent(setOf(it.id)) }
            return notes
        }

        /** 드라이브에 올린 파일만 PC에 전한다. PC가 파일을 먼저 본 순서도 따로 고를 수 있다. */
        fun deliver(notes: List<Note>, count: Int = notes.size) {
            val box = File(root, "Jasoseorab-Phone").apply { mkdirs() }
            for (note in notes) {
                val uploaded = checkNotNull(cloud.at("Jasoseorab-Phone/${note.fileName}"))
                File(box, note.fileName).writeBytes(uploaded.bytes)
            }
            assertEquals(json(count), pc("take"))
        }

        fun settled() {
            assertEquals(json(0), pc("take"))
            assertEquals(obj("asks" to 0, "unread" to 0), pc("state"))
            assertTrue(store.writeNotes().isEmpty())
            assertEquals(emptyList<String>(), store.openNotes().map { it.kind })
            assertTrue(store.standing().choosing.isEmpty())
            val raw = inspect().texts("records")
            assertEquals("PC 원본의 중복", raw.distinct(), raw)
            val local = File(data, "history/$pid/$qid.jsonl").readLines().filter(String::isNotBlank)
                .map { (parseJson(it) as JsonObject).text("content") }
            assertEquals("핸드폰 원본의 중복", local.distinct(), local)
        }

        override fun close() { out.close(); node.waitFor(); answers.close() }
    }

    @Test fun `보관과 고정은 양쪽으로 오가고 다른 쪽에서 바꾼 본문과 섞이지 않는다`() = paired {
        val at = 1_800_000_000_000L
        store.save(mine().pin(true).archive(at))
        val batch = send()
        assertEquals(2, batch.size)
        pc("write", "text" to "PC에서 글을 이었어요.")
        deliver(batch)
        receive()
        for (p in listOf(mine(), theirs())) {
            assertTrue(p.pinned)
            assertEquals(at, p.archivedAt)
            assertEquals("PC에서 글을 이었어요.", p.question(qid)?.content)
        }
        store.save(mine().archive(null))
        deliver(send())
        receive()
        assertEquals(JsonNull, theirs().json["archivedAt"])
        assertTrue(theirs().pinned)
        pc("place", "pinned" to false, "archivedAt" to at + 10)
        receive()
        assertFalse(mine().pinned)
        assertEquals(at + 10, mine().archivedAt)
        store.save(mine().replace(mine().questions.single().write("핸드폰에서 고쳤어요.", at + 20)))
        pc("place", "pinned" to true, "archivedAt" to null)
        deliver(send())
        receive()
        for (p in listOf(mine(), theirs())) {
            assertTrue(p.pinned)
            assertFalse(p.isArchived)
            assertEquals("핸드폰에서 고쳤어요.", p.question(qid)?.content)
        }
    }

    @Test fun `다른 폴더의 같은 번호를 만나도 직무와 답변을 각각 골라 두 글을 지킨다`() = paired {
        store.disconnect()
        store.connect("copied-folder")
        store.disconnect()
        store.save(mine().edit(role = "포장").replace(mine().questions.first().write("새로 쓴 지원 동기", 7)))
        store.connect("folder-1")
        val notes = send()
        assertEquals("project.create", notes.single().kind)
        deliver(notes)
        receive()
        assertTrue(store.writeNotes().isEmpty())
        assertTrue(store.openNotes().all { it.id == notes.single().id })
        receive()
        assertEquals("포장", mine().role)
        assertEquals("새로 쓴 지원 동기", mine().question(qid)?.content)
        assertEquals(original, theirs().question(qid)?.content)
        val asks = store.standing().choosing.associateBy { it.field }
        assertEquals(setOf("role", "content"), asks.keys)
        assertEquals(qid, asks.getValue("content").questionId)
        assertTrue(store.choose(asks.getValue("content"), true))
        assertTrue(store.choose(asks.getValue("role"), false))
        val answers = send()
        assertEquals(setOf("project.choose", "question.choose"), answers.map { it.kind }.toSet())
        deliver(answers.reversed())
        receive()
        assertEquals("제빵", mine().role)
        assertEquals("새로 쓴 지원 동기", theirs().question(qid)?.content)
        assertEquals(original, past(original).content)
    }

    @Test fun `새로 연결한 폴더의 휴지통에 같은 번호가 있으면 두 글을 보존하고 꺼낼 때 비교한다`() = paired {
        store.disconnect()
        store.connect("copied-folder")
        store.disconnect()
        store.save(mine().replace(mine().questions.first().write("다른 폴더에 쓴 글", 8)))
        pc("bin", "id" to pid)
        store.connect("folder-1")
        deliver(send())
        receive()
        assertTrue(store.load().projects.isEmpty())
        assertTrue(store.openNotes().isEmpty())
        val kept = store.trash().single()
        assertEquals("다른 폴더에 쓴 글", Project(kept.json).question(qid)?.content)
        store.restore(kept)
        val back = send()
        assertEquals(listOf("project.restore", "project.create"), back.map { it.kind })
        deliver(back)
        receive()
        val ask = store.standing().choosing.single { it.field == "content" }
        assertEquals(json(original), ask.pc)
        assertTrue(store.choose(ask, true))
        deliver(send())
        receive()
        assertEquals("다른 폴더에 쓴 글", theirs().question(qid)?.content)
        assertEquals(original, past(original).content)
    }

    @Test fun `늦게 온 휴지통 쪽지보다 PC의 보관과 보관 해제를 지킨다`() = paired {
        for (at in listOf(1_800_000_000_000L, null)) {
            store.deleteProject(pid)
            val trash = send().single()
            assertEquals("project.trash", trash.kind)
            pc("place", "archivedAt" to at)
            deliver(listOf(trash))
            assertFalse(inspect().flag("trashed"))
            assertEquals(listOf("구름빵집"), receive().returned)
            assertEquals(at, mine().archivedAt)
            assertEquals(at, theirs().archivedAt)
            assertEquals(original, mine().question(qid)?.content)
        }
    }

    @Test fun `보관 시각과 답변이 양쪽에서 달라져도 답변만 고르고 나머지는 보존한다`() = paired {
        val at = 1_800_000_000_000L
        val phone = "핸드폰 쪽 글"
        val computer = "PC 쪽 글"
        store.save(mine().archive(at).replace(mine().questions.single().write(phone, at)))
        val notes = send()
        pc("place", "archivedAt" to at + 1)
        pc("write", "text" to computer)
        deliver(notes)
        receive()
        assertEquals(at + 1, mine().archivedAt)
        assertEquals("content", store.standing().choosing.single().field)
        assertEquals(computer, theirs().question(qid)?.content)
        assertEquals(phone, mine().question(qid)?.content)
        pc("choose", "use" to "now")
        receive()
        assertEquals(computer, mine().question(qid)?.content)
        assertEquals(at + 1, theirs().archivedAt)
        assertEquals(phone, pcPast(phone).text("content"))
        assertEquals(phone, past(phone).content)
    }

    @Test fun `각자 저장해서 번호가 다른 같은 글은 한 번만 남고 같은 이름과 별표를 쓴다`() = paired {
        val body = "직접 반죽한\n작은 식빵"
        val here = store.rememberAnswer(pid, qid, body, "")
        pc("record", "content" to body, "name" to "")
        val there = pcPast(body).text("id")
        assertNotEquals(there, here.id)
        pcMark(there, "첫 반죽", true)
        receive()
        assertEquals("첫 반죽", past(body).name)
        assertTrue(past(body).starred)
        assertEquals(here.id, past(body).id)
        store.editHistory(pid, qid, here.id, "두 번째 반죽", false)
        val note = send().single()
        assertEquals("history.mark", note.kind)
        deliver(listOf(note))
        assertEquals("두 번째 반죽", pcPast(body).text("name"))
        assertFalse(pcPast(body).flag("starred"))
        assertEquals(there, pcPast(body).text("id"))
        // 처리 결과부터 오고, 바뀐 이름과 별표 파일은 늦게 도착한다.
        receive { it.startsWith("history/phone-notes/") }
        assertEquals("두 번째 반죽", past(body).name)
        assertFalse(past(body).starred)
        receive()
        assertTrue(store.openNotes().isEmpty())
        pcMark(there, "PC에서 다시 다듬은 이름", true)
        receive()
        assertEquals("PC에서 다시 다듬은 이름", past(body).name)
        assertTrue(past(body).starred)
        assertEquals(original, theirs().question(qid)?.content)
    }

    @Test fun `핸드폰에만 있던 지난 글을 이름과 별표와 함께 순서가 바뀌어도 한 번만 보낸다`() = paired {
        val body = "첫 문장에 공백 두 칸  \n둘째 문장"
        val row = store.rememberAnswer(pid, qid, body, "다른 시작")
        store.editHistory(pid, qid, row.id, row.name, true)
        val notes = send()
        assertEquals(listOf("history.mark", "history.mark"), notes.map { it.kind })
        deliver(notes.takeLast(1), count = 0)
        deliver(notes.take(1), count = 2)
        deliver(notes, count = 0)
        receive()
        assertEquals("다른 시작", pcPast(body).text("name"))
        assertTrue(pcPast(body).flag("starred"))
        assertEquals(row.id, store.rememberAnswer(pid, qid, body, "").id)
        assertTrue(past(body).starred)
        assertEquals(original, theirs().question(qid)?.content)
    }

    @Test fun `같은 이름을 두 곳에서 고치면 PC 이름을 지키고 핸드폰 별표는 받아들인다`() = paired {
        val id = past().id
        store.editHistory(pid, qid, id, "핸드폰 이름", true)
        val notes = send()
        pcMark(id, "먼저 고친 PC 이름", false)
        deliver(notes)
        receive { it.startsWith("history/phone-notes/") }
        assertEquals("먼저 고친 PC 이름", past().name)
        assertTrue(past().starred)
        receive()
        assertEquals("먼저 고친 PC 이름", pcPast().text("name"))
        assertTrue(pcPast().flag("starred"))
        assertEquals("먼저 고친 PC 이름", past().name)
        assertTrue(past().starred)
    }

    @Test fun `핸드폰의 표시를 처리한 뒤 PC가 한 번 더 고쳤으면 새 표시를 따른다`() = paired {
        val id = past().id
        store.editHistory(pid, qid, id, "모바일 초안", true)
        deliver(send())
        assertEquals("모바일 초안", pcPast().text("name"))
        // 처리 당시의 표시 파일은 한 번도 드라이브에 올라가지 않았다.
        pcMark(id, "마지막 초안", false)
        receive()
        assertEquals("마지막 초안", past().name)
        assertFalse(past().starred)
    }

    @Test fun `PC에서 표시를 처음 값으로 되돌려도 예전 파일과 구분한다`() = paired {
        val id = past().id
        pcMark(id, "처음", false)
        receive()
        store.editHistory(pid, qid, id, "두 번째", true)
        deliver(send())
        receive { it.startsWith("history/phone-notes/") }
        assertEquals("두 번째", past().name)
        pcMark(id, "처음", false)
        receive()
        assertEquals("처음", past().name)
        assertFalse(past().starred)
    }
}
