package io.github.baggychani.jasoseorab.core

import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.ZoneOffset
import kotlin.random.Random

/** 핸드폰의 실제 코드와 PC판의 실제 코드를 폴더 하나로 이어 본다. PC판 폴더를 알려 줄 때만 돈다. 글은 모두 지어낸 것이다. */
class PcLoopTest {
    @get:Rule val folder = TemporaryFolder()
    private var now = System.currentTimeMillis()

    private inner class Pc(path: String, val drive: File) : AutoCloseable {
        val root = File(drive, "Jasoseorab"); val box = File(drive, "Jasoseorab-Phone").apply { mkdirs() }
        private val node = ProcessBuilder("node", File("../dev/pc-loop.js").canonicalPath, path, drive.path).redirectError(ProcessBuilder.Redirect.INHERIT).start()
        private val out = node.outputStream.bufferedWriter(); private val answers = node.inputStream.bufferedReader()
        fun ask(vararg what: Pair<String, Any?>): JsonObject {
            out.write(obj(*what).stringify() + "\n"); out.flush()
            val answer = parseJson(answers.readLine() ?: error("PC판이 꺼졌다")) as JsonObject
            check("error" !in answer) { answer.text("error") }
            return answer
        }
        fun project(id: String) = Project(parseJson(File(root, "projects/$id.json").readText()) as JsonObject)
        fun history(pid: String, qid: String) = File(root, "history/$pid/$qid.jsonl").takeIf(File::exists)?.readLines().orEmpty().map { (parseJson(it) as JsonObject).text("content") }
        override fun close() { out.close(); node.waitFor() }
    }

    @Test fun `어떤 순서로 고치고 이어도 PC판의 실제 코드와 글이 같아진다`() = loop(cloud = false)

    /** PC와 핸드폰 사이에 드라이브를 둔다. 파일은 하나씩 뒤죽박죽으로 올라오고 내려간다. */
    @Test fun `드라이브가 파일을 늦게 뒤섞어 옮겨도 글이 같아진다`() = loop(cloud = true)

    private fun loop(cloud: Boolean) {
        val path = System.getProperty("jasoseorab.pc").orEmpty()
        assumeTrue("PC판 폴더를 알려 주지 않았다", path.isNotEmpty())
        var backward = 0
        val skies = mutableListOf<FakeDrive>()
        repeat(30) { seed ->
            val r = Random(seed)
            val drive = File(folder.root, "s$seed").apply { mkdirs() }
            val limit = Limit(LimitUnit.Chars, max = 700)
            val p = Project.new("구름빵집", "제빵", "", limit, listOf("가", "나").map { Question.new("문항 $it", limit).write(it, now) })
            val m = Material.new(now).edit("식빵 백 번", "처음 메모", listOf("끈기"), now)
            File(drive, "Jasoseorab/projects").mkdirs()
            File(drive, "Jasoseorab/projects/${p.id}.json").writeText(p.json.with("updatedAt" to now).stringify(2))
            File(drive, "Jasoseorab/materials.json").writeText(json(listOf(m.json)).stringify(2))
            Pc(path, drive).use { pc ->
                val store = Store(File(drive, "phone/data"), { now }, ZoneOffset.UTC)
                fun mine() = store.load().projects.single { it.id == p.id }
                val sky = if (cloud) FakeDrive().also(skies::add) else null
                val net = sky?.let { PcDrive(Drive(it.token, it.host), File(drive, "cache")) }
                sky?.put("Jasoseorab/jasoseorab.storage.json", """{"app":"Jasoseorab","version":1,"id":"folder-1"}""")
                fun rise(share: Double) { sky?.upload(pc.root, "Jasoseorab") { r.nextDouble() < share } }
                fun receive() { store.receive(net?.read(net.folders().single()) ?: readFolder(pc.root)) }
                val late = mutableListOf<Note>()
                fun send() {
                    if (net == null) { store.writeNotes().let { store.markSent(it.mapTo(HashSet(), Note::id)); late += it }; return }
                    val new = store.writeNotes()
                    net.send(store.openNotes()) { store.markSent(setOf(it.id)) }; late += new
                }
                fun deliver(some: List<Note>) { for (n in some) { File(pc.box, n.fileName).writeText(sky?.at("Jasoseorab-Phone/${n.fileName}")?.text ?: n.json.stringify(2)); late -= n } }
                rise(1.0); store.connect("folder-1"); receive()
                val written = mutableSetOf("가", "나"); val made = mutableListOf<String>(); var n = 0
                repeat(35) {
                    now += r.nextLong(1, 400_000)
                    val i = r.nextInt(2); val qid = p.questions[i].id
                    when (r.nextInt(13)) {
                        0, 1 -> { val t = "핸드폰 ${n++}"; written += t; mine().let { store.save(it.replace(it.questions[i].write(t, now))) }; send() }
                        2, 3 -> { val t = "PC ${n++}"; written += t; pc.ask("do" to "write", "pid" to p.id, "qid" to qid, "text" to t) }
                        4 -> store.load().materials.single { it.id == m.id }.let { store.save(it.edit(it.title, "핸드폰 메모 ${n++}", it.tags + "빵$n", now)) }
                        5 -> pc.ask("do" to "material", "id" to m.id, "notes" to "PC 메모 ${n++}")
                        6 -> { deliver(late.shuffled(r).take(r.nextInt(late.size + 1))); pc.ask("do" to "take") }
                        7 -> {
                            rise(.4)
                            val before = mine().questions.map { it.content }
                            receive()
                            if (cloud) for ((a, b) in before.zip(mine().questions.map { it.content })) if (a != b && a.startsWith("핸드폰") && b.startsWith("핸드폰")) backward++
                        }
                        9 -> { store.save(mine().edit(role = "핸드폰 직무 ${n++}")); send() }
                        10 -> pc.ask("do" to "role", "pid" to p.id, "text" to "PC 직무 ${n++}")
                        11 -> { // 핸드폰에서 새로 쓴 지원서
                            val t = "핸드폰 ${n++}"; written += t
                            val new = Project.new("새 지원서 $n", "", "", limit, listOf(Question.new("문항", limit).write(t, now)))
                            store.save(new); made += new.id; send()
                        }
                        12 -> made.randomOrNull(r)?.let { id -> // 새로 쓴 지원서를 이어서 고친다
                            val t = "핸드폰 ${n++}"; written += t
                            val x = store.load().projects.single { it.id == id }
                            store.save(x.replace(x.questions[0].write(t, now))); send()
                        }
                        8 -> pc.ask("do" to "choose", "use" to if (r.nextBoolean()) "phone" else "now")
                    }
                }
                repeat(4) { send(); deliver(late.toList()); pc.ask("do" to "take"); rise(1.0); receive(); pc.ask("do" to "choose", "use" to if (r.nextBoolean()) "phone" else "now"); rise(1.0); receive() }
                assertEquals("seed $seed", obj("asks" to 0, "unread" to 0), pc.ask("do" to "state")["ok"])
                val ours = store.load().projects.associateBy { it.id }
                assertEquals("seed $seed", File(pc.root, "projects").list().orEmpty().filter { it.endsWith(".json") }.map { it.removeSuffix(".json") }.toSet(), ours.keys)
                assertEquals("seed $seed", made.toSet() + p.id, ours.keys)
                fun Project.seen() = Triple(name, role, questions.map { it.title to it.content })
                for ((id, x) in ours) assertEquals("seed $seed", pc.project(id).seen(), x.seen())
                val list = readFolder(pc.root).materials!!.map(::Material)
                assertEquals("seed $seed", list.map { Triple(it.title, it.notes, it.tags) }, store.load().materials.map { Triple(it.title, it.notes, it.tags) })
                assertTrue("seed $seed", store.writeNotes().isEmpty())
                // PC판의 화면은 저장 전에 지난 글을 남기지만 이 시험은 저장만 하므로, PC에서 곧바로 고쳐 쓴 PC의 글은 따지지 않는다.
                val kept = ours.values.flatMap { x -> x.questions.flatMap { q -> pc.history(x.id, q.id) + store.history(x.id, q.id).map { it.content } + q.content } }
                assertEquals("seed $seed", emptyList<String>(), written.filter { it.startsWith("핸드폰") }.filterNot(kept::contains))
                skies.forEach(FakeDrive::close)
            }
        }
        println("핸드폰의 글이 앞서 쓴 글로 돌아가 보인 횟수: $backward")
    }
}
