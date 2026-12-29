package io.github.baggychani.jasoseorab.core

import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class BackupArchiveTest {
    @get:Rule val folder = TemporaryFolder()
    private val now = 1_800_000_000_000L
    private val q = Question.new("지원 동기", Limit()).write("따뜻한 빵을 만들고 싶어요", now)
    private val p = Project.new("별빛빵집", "제빵", "", Limit(), listOf(q))
    private val material = Material.new(now).edit("반죽", "첫 실습", emptyList(), now)
    private val spec = Spec.new(SpecKind.Cert, now).edit(mapOf("name" to "달빛 제빵 자격증"), now)
    private fun data(name: String) = File(folder.root, "$name/data")
    private fun store(name: String) = Store(data(name), { now })
    private fun backup(store: Store) = folder.newFile().also { it.outputStream().use(store::exportBackup) }
    private fun zip(vararg files: Pair<String, String>) = folder.newFile().also { file ->
        ZipOutputStream(file.outputStream()).use { out ->
            for ((path, text) in files.toList() + ("phone/connection.json" to "null")) {
                out.putNextEntry(ZipEntry(path))
                out.write(text.toByteArray())
                out.closeEntry()
            }
        }
    }
    private fun versions(name: String) = File(data(name), "history/${p.id}/versions")

    @Test fun `마지막 지원서를 버린 뒤 옮겨도 휴지통에서 답변과 수정 기록을 함께 꺼낸다`() {
        val old = store("old")
        val saved = old.save(Project(p.json.with("later" to obj("color" to "파랑"))))
        old.rememberAnswer(p.id, q.id, "지우기 전의 문장", "초안")
        val item = old.deleteProject(p.id)
        val file = backup(old)
        val other = store("new")
        assertEquals(1, other.importBackup(file).restoredTrash)
        assertEquals(listOf(item), other.trash())
        assertTrue(other.load().projects.isEmpty())
        assertEquals(ImportResult(), other.importBackup(file))
        other.restore(other.trash().single())
        assertEquals(saved, other.load().projects.single())
        assertEquals(old.history(p.id, q.id), other.history(p.id, q.id))
        assertEquals(ImportResult(), other.importBackup(file))
        assertTrue(other.trash().isEmpty())
    }

    @Test fun `제출본만 있는 백업도 모르는 칸까지 한 번만 넣고 기존 파일은 덮지 않는다`() {
        val old = store("old")
        old.save(p.edit(status = ProjectStatus.Submitted))
        val version = versions("old").listFiles()!!.single()
        val json = (parseJson(version.readText()) as JsonObject).with("future" to obj("index" to 17))
        val file = zip("data/history/${p.id}/versions/${version.name}" to json.stringify())
        val other = store("new")
        assertEquals(1, other.importBackup(file).restoredVersions)
        val restored = versions("new").listFiles()!!.single()
        assertEquals(json, parseJson(restored.readText()))
        assertEquals(ImportResult(), other.importBackup(file))
        restored.writeText(json.with("label" to "새 핸드폰에서 남긴 이름").stringify())
        val before = restored.readText()
        assertEquals(ImportResult(), other.importBackup(file))
        assertEquals(before, restored.readText())
        val again = store("again")
        assertEquals(1, again.importBackup(backup(other)).restoredVersions)
        assertEquals(parseJson(before), parseJson(versions("again").listFiles()!!.single().readText()))
    }

    @Test fun `연결한 핸드폰을 옮긴 뒤에도 버리기 직전 쓴 답변까지 먼저 알린다`() {
        val old = store("old")
        old.connect("A")
        val bytes = p.json.stringify().toByteArray()
        old.receive(readCopy(sequenceOf(Entry("data/projects/${p.id}.json", bytes.size.toLong()) { bytes })))
        old.save(p.replace(q.write("버리기 직전 쓴 답변", now)))
        old.deleteProject(p.id)
        val other = store("new")
        other.importBackup(backup(old))
        val changes = other.writeNotes()
        assertEquals(listOf("question.content", "project.trash"), changes.map { it.kind })
        assertEquals(json("버리기 직전 쓴 답변"), changes.first().next)
        assertEquals(changes.first().id, changes.last().json.text("after"))
        assertTrue(changes.all { it.folderId == "A" })
    }

    @Test fun `다른 백업에서 더 최근의 휴지통을 넣어도 삭제를 기다리던 원래 글만 알린다`() {
        val old = Store(data("old"), { now + 10_000 })
        old.save(p.replace(q.write("다른 핸드폰에서 버린 글", now)))
        old.deleteProject(p.id)
        old.save(material.edit("반죽", "다른 핸드폰에서 버린 글", emptyList(), now))
        old.deleteMaterial(material.id)
        val file = backup(old)
        for (purged in listOf(false, true)) {
            val name = "new-$purged"
            val local = store(name)
            local.connect("A")
            val project = p.json.stringify().toByteArray()
            val list = json(listOf(material.json)).stringify().toByteArray()
            local.receive(readCopy(sequenceOf(Entry("data/projects/${p.id}.json", project.size.toLong()) { project },
                Entry("data/materials.json", list.size.toLong()) { list })))
            local.disconnect()
            local.save(p.replace(q.write("이 핸드폰에서 고친 답변", now)))
            local.save(material.edit("반죽", "이 핸드폰에서 고친 소재", emptyList(), now))
            val items = listOf(local.deleteProject(p.id), local.deleteMaterial(material.id))
            if (purged) items.forEach(local::purge)
            local.importBackup(file)
            val reopened = store(name)
            reopened.connect("A")
            val notes = reopened.writeNotes()
            assertTrue(notes.none { "다른 핸드폰" in it.json.stringify() })
            assertEquals(2, notes.count { it.kind.endsWith(".trash") })
            if (purged) assertEquals(2, notes.size) else {
                assertEquals(json("이 핸드폰에서 고친 답변"), notes.single { it.kind == "question.content" }.next)
                assertTrue("이 핸드폰에서 고친 소재" in notes.single { it.kind == "material.update" }.next.stringify())
            }
        }
    }

    @Test fun `휴지통에 같은 시각과 번호로 다른 글이 있어도 양쪽을 각각 한 번만 남긴다`() {
        fun fill(s: Store, text: String) {
            s.save(p.edit(role = text))
            s.deleteProject(p.id)
            s.save(Material(material.json.with("future" to text)))
            s.deleteMaterial(material.id)
            s.save(Spec(spec.json.with("future" to text)))
            s.deleteSpec(spec.id)
        }
        val old = store("old")
        fill(old, "옛날")
        val other = store("new")
        fill(other, "오늘")
        val file = backup(old)
        assertEquals(3, other.importBackup(file).restoredTrash)
        assertEquals(ImportResult(), other.importBackup(file))
        val items = other.trash()
        assertEquals(6, items.size)
        assertEquals(6, items.map { it.kind to it.key }.distinct().size)
        assertEquals(old.trash().map { it.json }.toSet(), items.filter { "옛날" in it.json.stringify() }.map { it.json }.toSet())
        assertEquals(3, items.count { "오늘" in it.json.stringify() })
    }

    @Test fun `소재와 스펙만 버린 백업을 넣어도 서랍의 글과 휴지통 줄의 추가 정보가 남는다`() {
        val row = obj("t" to 0L, "material" to material.json, "future" to listOf(1, 2))
        val file = zip("data/trash/materials-deleted.jsonl" to row.stringify(),
            "data/trash/specs-deleted.jsonl" to obj("t" to now, "spec" to spec.json).stringify())
        val other = store("new")
        val kept = other.save(p)
        assertEquals(2, other.importBackup(file).restoredTrash)
        assertEquals(ImportResult(), other.importBackup(file))
        assertEquals(row, parseJson(File(data("new"), "trash/materials-deleted.jsonl").readText()))
        for (item in other.trash()) other.restore(item)
        assertEquals(listOf(kept), other.load().projects)
        assertEquals(listOf(material), other.load().materials)
        assertEquals(listOf(spec), other.load().specs)
    }

    @Test fun `백업에서 기존 지원서를 버리지 않고 휴지통에 있던 글만 보관한다`() {
        val old = store("old")
        old.save(p)
        old.deleteProject(p.id)
        val other = store("new")
        val kept = other.save(p.edit(role = "새 일"))
        val file = backup(old)
        other.importBackup(file)
        other.importBackup(file)
        assertEquals(kept, other.load().projects.single())
        assertEquals("제빵", other.trash().single().json.text("role"))
        assertTrue(other.openNotes().isEmpty())
    }

    @Test fun `번호가 다른 휴지통이나 제출본은 현재 글을 바꾸기 전에 거절하고 바깥 경로는 쓰지 않는다`() {
        val other = store("new")
        val live = "data/projects/${p.id}.json" to p.json.stringify()
        val trash = "data/trash/project-${p.id}-2026-01-01T00-00-00-000Z.json"
        val version = "data/history/${p.id}/versions/review.json"
        for (broken in listOf(trash to p.json.with("id" to "other").stringify(),
            trash to p.json.with("id" to "../outside").stringify(),
            version to obj("id" to "review", "project" to p.json.with("id" to "other")).stringify(),
            "data/trash/materials-deleted.jsonl" to """{"t":1,"material":{"id":"../outside"}}""")) {
            assertThrows(IOException::class.java) { other.importBackup(zip(live, broken)) }
            assertEquals(Shelf(), other.load())
        }
        other.importBackup(zip(live, "data/trash/../../outside.json" to "위험", "data/history/../versions/outside.json" to "위험"))
        assertFalse(File(folder.root, "new").walk().any { it.name == "outside.json" })
    }
}
