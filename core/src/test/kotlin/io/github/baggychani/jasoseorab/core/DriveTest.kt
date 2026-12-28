package io.github.baggychani.jasoseorab.core

import kotlinx.serialization.json.JsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.ZoneOffset
import io.github.baggychani.jasoseorab.core.DriveTrouble.Why

/** 가짜 드라이브로 PC와 글을 주고받아 본다. 글은 모두 지어낸 것이다. */
class DriveTest {
    @get:Rule val folder = TemporaryFolder()
    private val drive = FakeDrive()
    private var now = 1_760_000_000_000
    private val store by lazy { Store(File(folder.root, "phone/data"), { now }, ZoneOffset.UTC) }
    private val pc by lazy { PcDrive(Drive(drive.token, drive.host), File(folder.root, "cache")) }
    private val limit = Limit(LimitUnit.Chars, max = 700)
    private val bakery = Project.new("구름빵집", "제빵", "", limit, listOf(Question.new("지원 동기", limit).write("PC에서 쓴 답변", 1), Question.new("태운 빵", limit).write("아흔아홉 개", 1)))
    private val q get() = bakery.questions[0].id

    @After fun close() = drive.close()

    private fun marker(id: String = "folder-1") = """{"app":"Jasoseorab","version":1,"id":"$id"}"""
    private fun put(p: Project, at: Long = now) = drive.put("Jasoseorab/projects/${p.id}.json", p.json.with("updatedAt" to at).stringify(2))
    private fun open(name: String = "Jasoseorab") { drive.put("$name/jasoseorab.storage.json", marker()); drive.put("$name/jasoseorab.lock", "{}"); if (name == "Jasoseorab") put(bakery) }
    private fun receive() = store.receive(pc.read(pc.folders().single())!!)
    private fun link() { open(); store.connect("folder-1"); receive() }
    private fun mine() = store.load().projects.single { it.id == bakery.id }
    private fun write(text: String, at: Int = 0) { now += 1000; mine().let { store.save(it.replace(it.questions[at].write(text, now))) } }
    private fun send() { store.writeNotes(); pc.send(store.openNotes()) { store.markSent(setOf(it.id)) } }
    private fun box() = drive.within("Jasoseorab-Phone")
    private fun why(work: () -> Unit) = assertThrows(DriveTrouble::class.java) { work() }.why
    private fun handled(notes: List<Note>, result: String = "applied", at: Long = now) =
        drive.put("Jasoseorab/history/phone-notes/2026-01.jsonl", (drive.at("Jasoseorab/history/phone-notes/2026-01.jsonl")?.text ?: "") + notes.joinToString("") { obj("id" to it.id, "t" to at, "result" to result, "keep" to if (result == "applied") null else listOf("content")).stringify() + "\n" })

    @Test fun `PC의 폴더를 찾아 글을 모두 읽는다`() {
        repeat(20) { drive.put("다른 폴더 $it/메모.txt", "상관없는 파일") }
        drive.put("Jasoseorab-Phone 사본/projects/x.json", "{}")
        open()
        val more = (1..17).map { Project.new("가게 $it", "", "", limit, listOf(Question.new("문항", limit).write("답변 $it", 1))) }.onEach(::put)
        drive.put("Jasoseorab/materials.json", json(listOf(Material.new(1).edit("식빵", "메모", emptyList(), 1).json)).stringify())
        drive.put("Jasoseorab/history/${bakery.id}/$q.jsonl", obj("id" to "h1", "t" to 5, "type" to "auto", "label" to "", "content" to "지난 글").stringify() + "\n")
        drive.put("Jasoseorab/projects/${bakery.id}.json.abc.tmp", "쓰다 만 파일")
        drive.put("Jasoseorab/files/${bakery.id}/증빙.pdf", "큰 파일")
        val found = pc.folders().single()
        assertEquals("folder-1", found.id)
        store.connect(found.id)
        val steps = mutableListOf<Pair<Int, Int>>()
        store.receive(pc.read(found, null) { a, b -> synchronized(steps) { steps += a to b } }!!)
        assertEquals((more + bakery).map { it.name }.toSet(), store.load().projects.map { it.name }.toSet())
        assertEquals("식빵", store.load().materials.single().name)
        assertEquals(listOf("지난 글"), store.history(bakery.id, q).map { it.content })
        assertEquals(0 to 20, steps.first()); assertTrue(20 to 20 in steps)
        assertTrue(store.writeNotes().isEmpty())
        // 바뀐 것이 없으면 다시 받지 않는다.
        drive.requests.clear(); receive()
        assertTrue(drive.requests.toString(), drive.requests.all { it == "GET /drive/v3/files" })
    }

    @Test fun `옛 이름의 폴더도 찾고 식별 정보가 없는 폴더는 지나친다`() {
        drive.put("Jasoseorab/projects/x.json", "{}")
        assertTrue(pc.folders().isEmpty())
        drive.put("자소서데이터/jasoseol.storage.json", """{"app":"Jasoseol","version":1,"id":"old-1"}""")
        assertEquals(listOf("old-1"), pc.folders().map { it.id })
    }

    @Test fun `별표만 달라져도 다시 받고 겹친 파일은 덮지 않는다`() {
        open()
        val dir = "Jasoseorab/history/${bakery.id}"
        drive.put("$dir/$q.jsonl", obj("id" to "h1", "t" to 3, "content" to "반죽").stringify())
        val path = "$dir/marks/$q.json"
        drive.put(path, """{"h1":{"name":"첫날","starred":false}}""")
        val first = pc.read(pc.folders().single())!!
        store.receive(first)
        assertEquals("첫날", store.history(bakery.id, q).single().name)
        drive.put(path, """{"h1":{"name":"두 번째","starred":true}}""")
        store.receive(pc.read(pc.folders().single(), first.mark)!!)
        assertTrue(store.history(bakery.id, q).single().starred)
        drive.twin(path, "{}")
        assertEquals(Why.Unsettled, why(::receive))
    }

    @Test fun `겹쳐 있거나 읽을 수 없으면 합치지 않는다`() {
        link(); write("핸드폰에서 고친 답변")
        val twin = drive.twin("Jasoseorab/projects/${bakery.id}.json", bakery.edit(name = "겹친 빵집").json.stringify())
        assertEquals(Why.Unsettled, why(::receive))
        drive.files.remove(twin.id)
        val mark = drive.twin("Jasoseorab/jasoseorab.storage.json", marker("folder-2"))
        assertEquals(Why.Unsettled, why(::receive))
        drive.files.remove(mark.id)
        drive.put("Jasoseorab/projects/broken.json", "{ 쓰다 만")
        assertThrows(java.io.IOException::class.java) { receive() }
        assertEquals("핸드폰에서 고친 답변", mine().questions[0].content)
        assertEquals("구름빵집", mine().name)
    }

    @Test fun `받다가 끊기면 아무것도 합치지 않고 다음에 이어서 받는다`() {
        open(); (1..9).forEach { put(Project.new("가게 $it", "", "", limit, emptyList())) }
        store.connect("folder-1")
        var left = 4
        drive.refuse = { _, path -> if (path != "/drive/v3/files" && synchronized(this) { left-- } <= 0) 404 to "notFound" else null }
        assertEquals(Why.Unsettled, why(::receive))
        assertTrue(store.load().projects.isEmpty())
        drive.refuse = null; drive.requests.clear(); receive()
        assertEquals(10, store.load().projects.size)
        assertTrue(drive.requests.count { it != "GET /drive/v3/files" } <= 8)
    }

    @Test fun `받는 사이에 PC에서 고쳤으면 다음에 다시 받는다`() {
        link()
        put(bakery.edit(role = "제과"))
        drive.onRead = { it.bytes = put(bakery.edit(role = "포장")).bytes }
        assertEquals(Why.Unsettled, why(::receive))
        assertEquals("제빵", mine().role)
        drive.onRead = null; receive()
        assertEquals("포장", mine().role)
    }

    @Test fun `고친 글은 옆의 폴더에 새 파일로만 올린다`() {
        link(); val before = drive.within("Jasoseorab/projects").map { it.text }
        write("핸드폰에서 고친 답변"); send(); write("한 번 더 고친 답변"); send()
        assertEquals(listOf("핸드폰에서 고친 답변", "한 번 더 고친 답변"), box().map { Note(parseJson(it.text) as JsonObject).next }.map { (it as kotlinx.serialization.json.JsonPrimitive).content })
        assertEquals(before, drive.within("Jasoseorab/projects").map { it.text })
        assertEquals(setOf("jasoseorab.storage.json", "jasoseorab.lock", "projects"), drive.within("Jasoseorab").map { it.name }.toSet())
        assertEquals("root", drive.at("Jasoseorab-Phone")!!.parent)
        assertTrue(drive.requests.all { it.startsWith("GET ") || it.startsWith("POST ") })
        assertTrue(store.writeNotes().isEmpty())
        send() // 다시 올려도 늘지 않는다.
        assertEquals(2, box().size)
    }

    @Test fun `올린 뒤에 답을 듣지 못해도 두 번 올리지 않고 사라진 글은 다시 올린다`() {
        link(); write("핸드폰에서 고친 답변"); store.writeNotes()
        pc.send(store.openNotes()) { } // 올렸지만 올렸다고 적기 전에 앱이 꺼졌다.
        assertEquals(1, store.writeNotes().size)
        send(); assertEquals(1, box().size); assertTrue(store.writeNotes().isEmpty())
        drive.at("Jasoseorab-Phone")!!.let { it.trashed = true }
        send(); assertEquals(1, box().size)
    }

    @Test fun `올리다가 끊기면 못 올린 글만 다음에 올린다`() {
        link(); write("하나"); store.writeNotes(); write("둘", 1); store.writeNotes(); write("셋"); store.writeNotes()
        var left = 1
        drive.refuse = { how, path -> if (how == "POST" && path.startsWith("/upload") && left-- <= 0) 503 to "backendError" else null }
        assertEquals(Why.Busy, why(::send))
        assertEquals(1, box().size); assertEquals(2, store.writeNotes().size)
        drive.refuse = null; send()
        assertEquals(3, box().size); assertEquals(3, box().map { it.name }.toSet().size)
    }

    @Test fun `PC에서 버린 것이 확실할 때만 핸드폰에서도 치운다`() {
        val other = Project.new("다른 가게", "", "", limit, emptyList()); open(); put(other); store.connect("folder-1"); receive()
        val path = "Jasoseorab/projects/${bakery.id}.json"; val text = drive.at(path)!!.text
        drive.remove(path); receive() // 파일을 바꿔 끼우는 사이에 잠깐 보이지 않는다.
        assertEquals(2, store.load().projects.size); assertTrue(store.load().trash.isEmpty()); assertTrue(store.writeNotes().isEmpty())
        drive.put(path, text); assertEquals(0, receive().added)
        drive.remove(path); drive.put("Jasoseorab/trash/project-${bakery.id}-2026-01-01T00-00-00-000Z.json", text); receive()
        assertEquals(listOf("다른 가게"), store.load().projects.map { it.name })
        assertEquals(listOf("구름빵집"), store.load().trash.map { it.name })
    }

    @Test fun `처리 결과가 글보다 먼저 올라와도 핸드폰의 글이 옛 글로 돌아가지 않는다`() {
        link(); write("첫 번째로 고친 답변"); send(); write("두 번째로 고친 답변"); send()

        now += 60_000; handled(store.openNotes()); receive()
        assertEquals("두 번째로 고친 답변", mine().questions[0].content)
        put(bakery.replace(bakery.questions[0].write("첫 번째로 고친 답변", now)), now - 5); receive() // PC가 하나씩 넣은 중간 모습
        assertEquals("두 번째로 고친 답변", mine().questions[0].content)
        assertTrue(store.writeNotes().isEmpty())
        put(bakery.replace(bakery.questions[0].write("두 번째로 고친 답변", now)), now - 1); receive()
        assertEquals("두 번째로 고친 답변", mine().questions[0].content)
        assertTrue(store.openNotes().isEmpty())
        // 그 뒤에 PC에서 옛 글로 되돌리면 핸드폰도 따라간다.
        put(bakery, now + 10_000); receive()
        assertEquals("PC에서 쓴 답변", mine().questions[0].content)
        assertTrue("두 번째로 고친 답변" in store.history(bakery.id, q).map { it.content })
    }

    @Test fun `어디까지 주고받았는지 알려 준다`() {
        link(); write("핸드폰에서 고친 답변"); store.writeNotes()
        assertEquals(listOf("구름빵집"), store.standing().unsent)
        send(); store.standing().let { assertTrue(it.unsent.isEmpty()); assertEquals(listOf("구름빵집"), it.waiting) }
        assertFalse(pc.read(pc.folders().single())!!.takesNotes)
        put(bakery.replace(bakery.questions[0].write("PC에서도 고친 답변", now))); handled(store.openNotes(), result = "kept"); receive()
        store.standing().let { assertTrue(it.waiting.isEmpty()); assertEquals(listOf("구름빵집"), it.choosing.map { it.name }) }
        assertEquals("핸드폰에서 고친 답변", mine().questions[0].content)
        assertTrue(pc.read(pc.folders().single())!!.takesNotes)
    }

    @Test fun `그만 이었다가 다시 이어도 고친 글을 잃지 않는다`() {
        link(); store.disconnect(); assertNull(store.connection)
        write("끊긴 동안 쓴 답변"); assertTrue(store.writeNotes().isEmpty())
        store.connect("folder-1"); receive(); send()
        assertEquals("PC에서 쓴 답변", (Note(parseJson(box().single().text) as JsonObject).base as kotlinx.serialization.json.JsonPrimitive).content)
        assertEquals("끊긴 동안 쓴 답변", mine().questions[0].content)
        // 다른 폴더와 이으면 앞 폴더의 기록과 섞이지 않는다.
        store.disconnect(); store.connect("folder-2"); store.receive(readCopy(emptySequence(), emptySet()))
        val fresh = store.writeNotes().single()
        assertEquals("project.create", fresh.kind); assertEquals("folder-2", fresh.json.text("folderId"))
        assertEquals("끊긴 동안 쓴 답변", mine().questions[0].content)
        assertTrue(File(folder.root, "phone/apart").walk().any { it.name == "${bakery.id}.json" })
    }

    @Test fun `거절당한 까닭을 구별한다`() {
        open()
        fun told(code: Int, why: String) { drive.refuse = { _, _ -> code to why } }
        told(403, "accessNotConfigured"); assertEquals(Why.ApiOff, why { pc.folders() })
        told(403, "insufficientPermissions"); assertEquals(Why.Permission, why { pc.folders() })
        told(403, "storageQuotaExceeded"); assertEquals(Why.Full, why { pc.folders() })
        told(401, "authError"); assertEquals(Why.Login, why { pc.folders() })
        // 잠깐 바쁜 것은 스스로 다시 해 본다.
        var busy = 1; drive.refuse = { _, _ -> if (busy-- > 0) 503 to "backendError" else null }
        assertEquals(1, pc.folders().size)
        assertEquals("kongi@example.com", Drive(drive.token, drive.host).owner())
        drive.close(); assertEquals(Why.Offline, why { pc.folders() })
    }
}
