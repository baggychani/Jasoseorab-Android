package io.github.baggychani.jasoseorab.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class BackupConnectionTest {
    @get:Rule val folder = TemporaryFolder()
    private val now = 1_800_000_000_000L
    private val limit = Limit(LimitUnit.Chars, max = 700)
    private val q = Question.new("지원 동기", limit).write("새벽에 빵을 구웠어요", now)
    private val p = Project.new("달빛빵집", "제빵", "", limit, listOf(q))
    private fun store(name: String) = Store(File(folder.root, "$name/data"), { now })
    private fun backup(store: Store) = folder.newFile().also { it.outputStream().use(store::exportBackup) }
    private fun fromPC() = store("old").apply {
        connect("A")
        val bytes = p.json.stringify().toByteArray()
        receive(readCopy(sequenceOf(Entry("data/projects/${p.id}.json", bytes.size.toLong()) { bytes })))
        assertTrue(writeNotes().isEmpty())
    }

    // 예전 백업은 연결을 끊은 뒤에 마지막 폴더 번호를 남기지 않았다.
    private fun oldBackup(store: Store, connection: String = "null"): File {
        val copy = folder.newFile()
        ZipFile(backup(store)).use { zip ->
            ZipOutputStream(copy.outputStream()).use { out ->
                for (entry in zip.entries().asSequence()) {
                    out.putNextEntry(ZipEntry(entry.name))
                    if (entry.name == "phone/connection.json") out.write(connection.toByteArray())
                    else zip.getInputStream(entry).use { it.copyTo(out) }
                    out.closeEntry()
                }
            }
        }
        return copy
    }

    @Test fun `연결과 쪽지의 폴더가 서로 다른 백업은 글만 되살리고 잘못된 연결은 열지 않는다`() {
        val old = fromPC()
        old.save(p.edit(role = "포장"))
        old.writeNotes()
        val other = store("other")
        other.importBackup(oldBackup(old, """{"folderId":"B","device":"other"}"""))
        assertNull(other.connection)
        assertEquals("포장", other.load().projects.single().role)
        assertTrue(other.openNotes().isEmpty())
        assertTrue(File(folder.root, "other/apart").walk().any { it.name == "project-${p.id}.json" })
    }

    @Test fun `연결을 끊고 옮겨도 같은 폴더라면 전과 같은 기준으로 고친 글만 보낸다`() {
        val old = fromPC()
        old.disconnect()
        old.save(p.replace(q.write("저녁에도 구웠어요", now)))
        val file = backup(old)
        val same = store("same")
        same.importBackup(file)
        assertNull(same.connection)
        same.connect("A")
        val changed = same.writeNotes().single()
        assertEquals("question.content", changed.kind)
        assertEquals(json(q.content), changed.base)

        val other = store("other")
        other.importBackup(file)
        other.connect("B")
        val fresh = other.writeNotes().single()
        assertEquals("project.create", fresh.kind)
        assertEquals("B", fresh.json.text("folderId"))
    }

    @Test fun `예전 백업도 받는 폴더가 같은 쪽지만 이어서 보낸다`() {
        val old = fromPC()
        old.save(p.edit(role = "포장"))
        old.rememberAnswer(p.id, q.id, "A에만 남긴 지난 글", "첫 글")
        val ids = old.writeNotes().map { it.id }.toSet()
        assertEquals(2, ids.size)
        old.disconnect()
        for ((i, file) in listOf(backup(old), oldBackup(old)).withIndex()) {
            val same = store("same$i")
            same.importBackup(file)
            assertNull(same.connection)
            same.connect("A")
            assertEquals(ids, same.writeNotes().map { it.id }.toSet())

            val other = store("other$i")
            other.importBackup(file)
            other.connect("B")
            val fresh = other.writeNotes().single()
            assertEquals("project.create", fresh.kind)
            assertEquals("B", fresh.json.text("folderId"))
            assertTrue(other.openNotes().none { it.id in ids })
            assertTrue(File(folder.root, "other$i/apart").walk().any { it.isFile && "A에만 남긴 지난 글" in it.readText() })
            assertTrue(other.history(p.id, q.id).any { it.name == "첫 글" })
        }
    }

    @Test fun `예전 백업에 어느 폴더인지 알 수 없는 기준만 있으면 다른 PC의 삭제로 오해하지 않는다`() {
        val old = fromPC()
        old.disconnect()
        val other = store("other")
        other.importBackup(oldBackup(old))
        other.connect("B")
        other.receive(readCopy(emptySequence(), setOf(p.id)))
        assertEquals(p.id, other.load().projects.single().id)
        assertEquals("project.create", other.writeNotes().single().kind)
    }

    @Test fun `연동한 적 없는 핸드폰의 이름과 별표는 처음 고른 폴더에 보낸다`() {
        val old = store("old")
        old.save(p)
        old.rememberAnswer(p.id, q.id, q.content, "첫 번째")
        val other = store("other")
        other.importBackup(backup(old))
        other.connect("B")
        val notes = other.writeNotes()
        assertEquals(setOf("project.create", "history.mark"), notes.map { it.kind }.toSet())
        assertTrue(notes.all { it.json.text("folderId") == "B" })
    }

    @Test fun `잠시 연결을 끊은 사이에 PC 백업을 넣어도 빠진 글을 휴지통으로 옮기지 않는다`() {
        val old = fromPC()
        val more = Project.new("별빛빵집", "", "", limit, emptyList())
        fun entry(project: Project): Entry {
            val bytes = project.json.stringify().toByteArray()
            return Entry("data/projects/${project.id}.json", bytes.size.toLong()) { bytes }
        }
        old.receive(readCopy(sequenceOf(entry(p), entry(more))))
        old.disconnect()
        val file = folder.newFile()
        ZipOutputStream(file.outputStream()).use { out ->
            out.putNextEntry(ZipEntry(entry(p).name))
            out.write(entry(p).read())
            out.closeEntry()
        }
        assertEquals(0, old.importBackup(file).removed)
        assertEquals(2, old.load().projects.size)
        assertTrue(old.trash().isEmpty())
        old.connect("A")
        assertTrue(old.writeNotes().isEmpty())
    }

    @Test fun `연동한 적 없는 핸드폰을 옮긴 뒤에도 PC 백업끼리 비교해 고친 글을 받는다`() {
        fun pc(project: Project) = folder.newFile().also { file ->
            ZipOutputStream(file.outputStream()).use { out ->
                out.putNextEntry(ZipEntry("data/projects/${project.id}.json"))
                out.write(project.json.stringify().toByteArray())
                out.closeEntry()
            }
        }
        val old = store("old")
        old.save(p)
        val other = store("new")
        other.importBackup(backup(old))
        other.importBackup(pc(p))
        other.importBackup(pc(p.edit(role = "반죽")))
        assertEquals("반죽", other.load().projects.single().role)
    }

    @Test fun `남은 글이 없어도 끊어 둔 연결이나 휴지통이 있으면 다른 백업의 연동 기록은 넣지 않는다`() {
        val old = fromPC()
        old.save(p.edit(role = "포장"))
        old.writeNotes()
        val file = backup(old)
        val disconnected = store("disconnected")
        disconnected.connect("B")
        disconnected.disconnect()
        val binned = store("binned")
        binned.deleteProject(binned.save(Project.new("별빛빵집", "", "", limit, emptyList())).id)
        for (other in listOf(disconnected, binned)) {
            assertEquals(1, other.importBackup(file).added)
            assertNull(other.connection)
            assertTrue(other.openNotes().isEmpty())
        }
        assertEquals(1, binned.trash().size)
    }

    @Test fun `같은 시각에 연속해서 폴더를 바꿔도 앞선 쪽지를 각각 보관한다`() {
        val old = fromPC()
        old.save(p.edit(role = "포장"))
        for (id in listOf("B", "C")) {
            old.writeNotes()
            old.disconnect()
            old.connect(id)
        }
        assertEquals(2, File(folder.root, "old/apart").listFiles()!!.size)
        assertEquals("C", old.writeNotes().single().json.text("folderId"))
    }
}
