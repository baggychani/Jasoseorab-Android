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

class TrashCopyTest {
    @get:Rule val folder = TemporaryFolder()
    private val now = 1_800_000_000_000L
    private val q = Question.new("지원 동기", Limit()).write("먼저 쓴 글", now)
    private val p = Project.new("따뜻한빵집", "제빵", "", Limit(), listOf(q))
    private val data by lazy { File(folder.root, "new/data") }
    private val store by lazy { Store(data, { now }) }
    private val old by lazy { Store(File(folder.root, "old/data"), { now - 1000 }) }
    private fun bring() {
        val file = folder.newFile()
        file.outputStream().use(old::exportBackup)
        store.importBackup(file)
    }

    @Test fun `번호가 같은 소재와 스펙이 달라지면 휴지통에 보여 주고 사본으로 살린다`() {
        val m = Material.new(now).edit("빵 반죽", "옛날", emptyList(), now)
        val s = Spec.new(SpecKind.Cert, now).edit(mapOf("name" to "달빛 자격증", "grade" to "2급"), now)
        old.save(Material(m.json.with("future" to "확인")))
        old.save(Spec(s.json.with("future" to "확인")))
        old.deleteMaterial(m.id)
        old.deleteSpec(s.id)
        val liveM = m.edit("빵 반죽", "오늘", emptyList(), now)
        val liveS = s.edit(mapOf("name" to "달빛 자격증", "grade" to "1급"), now)
        store.save(liveM)
        store.save(liveS)
        bring()
        val trash = store.trash()
        assertEquals(2, trash.size)
        for (item in trash) assertTrue(store.restore(item))
        for (stale in trash) store.restore(stale)
        val shelf = store.load()
        assertTrue(shelf.trash.isEmpty())
        assertEquals(liveM, shelf.materials.single { it.id == m.id })
        assertEquals(liveS, shelf.specs.single { it.id == s.id })
        val copyM = shelf.materials.single { it.id != m.id }
        val copyS = shelf.specs.single { it.id != s.id }
        assertEquals("옛날", copyM.notes)
        assertEquals("2급", copyS.json.text("grade"))
        for (copy in listOf(copyM.json, copyS.json)) assertEquals("확인", copy.text("future"))
    }

    @Test fun `지원서 사본은 문항별 지난 글과 표시를 보존하고 제출본 번호도 새 지원서에 맞춘다`() {
        old.save(Project(p.edit(status = ProjectStatus.Submitted).json.with("future" to "모르는 칸")))
        val draft = old.rememberAnswer(p.id, q.id, "연습한 문장", "연습")
        old.editHistory(p.id, q.id, draft.id, "연습", true)
        old.deleteProject(p.id)
        val live = store.save(p.replace(q.write("오늘의 글", now)))
        bring()
        val item = store.trash().single()
        val past = store.history(p.id, q.id)
        val previous = File(data, "history/${p.id}/versions").listFiles()!!.single()
        val row = (parseJson(previous.readText()) as JsonObject).with("extra" to 42)
        previous.writeText(row.stringify())
        assertTrue(store.restore(item))
        store.restore(item)
        val shelf = store.load()
        assertTrue(shelf.trash.isEmpty())
        assertEquals(live, shelf.projects.single { it.id == p.id })
        val copy = shelf.projects.single { it.id != p.id }
        assertEquals("먼저 쓴 글", copy.question(q.id)!!.content)
        assertEquals("모르는 칸", copy.json.text("future"))
        assertEquals(ProjectStatus.Submitted, copy.status)
        assertEquals(past, store.history(p.id, q.id))
        assertEquals(past, store.history(copy.id, q.id))
        assertTrue(store.history(copy.id, q.id).any { it.name == "연습" && it.starred })
        assertEquals(row, parseJson(previous.readText()))
        val version = File(data, "history/${copy.id}/versions").listFiles()!!.single()
        val rebuilt = parseJson(version.readText()) as JsonObject
        val project = rebuilt["project"] as JsonObject
        assertEquals(42L, rebuilt.number("extra"))
        assertEquals(copy.id, project.text("id"))
        assertEquals(versionId("submitted", project), version.nameWithoutExtension)
        assertEquals(version.nameWithoutExtension, rebuilt.text("id"))
        val backup = folder.newFile()
        backup.outputStream().use(store::exportBackup)
        val next = Store(File(folder.root, "next/data"))
        assertEquals(2, next.importBackup(backup).restoredVersions)
        assertEquals(past, next.history(copy.id, q.id))
    }

    @Test fun `사본을 만들기 전에 손상된 제출본을 발견하면 서랍과 휴지통 모두 보존한다`() {
        old.save(p.edit(status = ProjectStatus.Submitted))
        old.deleteProject(p.id)
        val live = store.save(p.replace(q.write("새 글", now)))
        bring()
        val item = store.trash().single()
        File(data, "history/${p.id}/versions").listFiles()!!.single().writeText("{")
        assertThrows(IOException::class.java) { store.restore(item) }
        assertEquals(listOf(live), store.load().projects)
        assertEquals(listOf(item), store.trash())
        assertEquals(listOf(p.id), File(data, "history").list()!!.toList())
    }

    @Test fun `시각만 달라진 같은 글은 휴지통에서 다시 사본을 만들지 않는다`() {
        val m = Material.new(now).edit("반죽", "같은 글", emptyList(), now)
        store.save(m)
        val item = store.deleteMaterial(m.id)
        val current = Material(m.json.with("updatedAt" to now + 1000))
        store.save(current)
        assertTrue(store.trash().isEmpty())
        assertFalse(store.restore(item))
        assertEquals(listOf(current), store.load().materials)
    }
}
