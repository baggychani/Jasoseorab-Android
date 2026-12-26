package io.github.baggychani.jasoseorab.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.time.ZoneOffset
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class StoreTest {
    @get:Rule val folder = TemporaryFolder()
    private var now = 1_800_000_000_000L
    private lateinit var root: File
    private lateinit var store: Store

    @Before fun open() { root = File(folder.root, "data"); store = Store(root, { now }, ZoneOffset.UTC) }

    private val limit = Limit(LimitUnit.Chars, max = 700)
    private fun project(content: String = "처음 쓴 글") = Project.new("구름빵집", "제빵", "", limit, listOf(Question.new("동기", limit).write(content, now), Question.new("포부", limit)))
    private fun Project.write(text: String, i: Int = 0) = replace(questions[i].write(text, now))
    private fun texts(p: Project) = store.history(p.id, p.questions[0].id).map { it.content }
    private fun fresh() = Store(root, { now }, ZoneOffset.UTC).load()

    @Test fun `저장한 글은 다시 열어도 그대로다`() {
        val p = store.save(project())
        val m = Material.new(now).edit("제목", "본문\n둘째 줄", listOf("끈기"), now).also(store::save)
        val s = Spec.new(SpecKind.Lang, now).edit(mapOf("name" to "고양이어", "score" to "3급"), now).also(store::save)
        val shelf = fresh()
        assertEquals(listOf(p), shelf.projects)
        assertEquals(listOf(m), shelf.materials)
        assertEquals(listOf(s), shelf.specs)
        assertTrue(root.walk().none { it.name.endsWith(".tmp") })
    }

    @Test fun `3분마다, 그리고 많이 지우기 직전에 지난 글을 남긴다`() {
        val long = "가".repeat(200)
        var p = store.save(project("하나"))
        now += 60_000; p = store.save(p.write("하나 둘"))
        assertEquals(listOf("하나"), texts(p))
        now += 180_000; p = store.save(p.write(long))
        assertEquals(listOf("하나", long), texts(p))
        now += 1_000; p = store.save(p.write(long + "나"))
        now += 1_000; p = store.save(p.write("다 지움"))
        assertEquals(listOf("하나", long, long + "나"), texts(p))
        assertEquals("guard", store.history(p.id, p.questions[0].id).last().type)
    }

    @Test fun `짧은 답변도 다 지우기 전의 글을 남긴다`() {
        var p = store.save(project("구"))
        now += 5_000; p = store.save(p.write("구름을 빵으로 굽고 싶습니다."))
        now += 5_000; store.save(p.write(""))
        assertTrue("구름을 빵으로 굽고 싶습니다." in texts(p))
    }

    @Test fun `핸드폰이 모르는 진행 상태와 분량 기준은 다른 칸을 고쳐도 그대로다`() {
        val p = Project(project().json.with("status" to "interview", "defaultLimit" to obj("unit" to "pages", "max" to 3)))
        val edited = p.edit(name = "구름빵집 본점")
        assertEquals("구름빵집 본점", edited.name)
        assertEquals(p.json["status"], edited.json["status"])
        assertEquals(p.json["defaultLimit"], edited.json["defaultLimit"])
        assertEquals("submitted", p.edit(status = ProjectStatus.Submitted).json.text("status"))
    }

    @Test fun `글을 통째로 다른 글로 바꿔도 앞의 글을 남긴다`() {
        val before = "가나다라".repeat(30)
        val p = store.save(project("짧은 글")); now += 1_000
        val q = store.save(p.write(before)); now += 1_000
        store.save(q.write("전혀 다른 글".repeat(80)))
        assertEquals(before, texts(p).last())
    }

    @Test fun `지운 문항의 글은 지난 글에 남는다`() {
        val p = store.save(project("문항과 함께 지울 글"))
        now += 1_000
        store.save(p.write("조금 고친 글").let { store.save(it).withQuestions(it.questions.drop(1)) })
        assertEquals("조금 고친 글", texts(p).last())
    }

    @Test fun `지운 것은 휴지통에서 되돌릴 수 있다`() {
        val p = store.save(project())
        val m = Material.new(now).edit("소재", "", emptyList(), now).also(store::save)
        now += 5
        val a = store.deleteProject(p.id); now += 5
        val b = store.deleteMaterial(m.id)
        assertEquals(listOf(b, a), fresh().trash)
        assertTrue(fresh().projects.isEmpty() && fresh().materials.isEmpty())
        store.restore(a); store.restore(b)
        assertEquals(listOf(p), fresh().projects)
        assertEquals(listOf(m), fresh().materials)
        assertTrue(fresh().trash.isEmpty())
        store.purge(store.deleteMaterial(m.id)); store.purge(store.deleteProject(p.id))
        assertEquals(Shelf(), fresh())
    }

    @Test fun `빈 메모는 흔적 없이 치우고 쓴 메모는 치우지 않는다`() {
        val blank = Material.new(now).also(store::save)
        store.discard(blank)
        assertEquals(Shelf(), fresh())
        val written = blank.edit("", "글", emptyList(), now).also(store::save)
        store.discard(written)
        assertEquals(listOf(written), fresh().materials)
    }

    @Test fun `깨진 파일은 원본을 남기고 백업으로 되돌린다`() {
        val p = store.save(project())
        store.save(Material.new(now).edit("소재", "", emptyList(), now))
        File(root, "projects/${p.id}.json").writeText("{\"id\": \"")
        File(root, "materials.json").writeText("")
        val shelf = fresh()
        assertEquals(listOf(p), shelf.projects)
        assertEquals("소재", shelf.materials.single().name)
        assertEquals(2, shelf.broken.size)
        assertEquals("{\"id\": \"", File(root, "trash").listFiles()!!.first { "broken-${p.id}" in it.name }.readText())
        assertTrue(fresh().broken.isEmpty())
    }

    @Test fun `쓰다 끊긴 지난 글 뒤에도 다음 글이 온전하다`() {
        val p = store.save(project("하나"))
        val file = File(root, "history/${p.id}/${p.questions[0].id}.jsonl")
        file.appendText("{\"id\":\"끊")
        val again = Store(root, { now }, ZoneOffset.UTC)
        again.keep(p.id, p.questions[0].id, "둘", "manual", "")
        assertEquals(listOf("하나", "둘"), again.history(p.id, p.questions[0].id).map { it.content })
    }

    // ---------- PC 백업 합치기 ----------
    private fun zip(projects: List<Project> = emptyList(), materials: List<Material> = emptyList(), specs: List<Spec> = emptyList()): File {
        val file = folder.newFile()
        ZipOutputStream(file.outputStream()).use { z ->
            fun put(name: String, text: String) { z.putNextEntry(ZipEntry(name)); z.write(text.toByteArray()); z.closeEntry() }
            put("복구안내.txt", "안내")
            for (p in projects) put("data/projects/${p.id}.json", p.json.stringify(2))
            put("data/materials.json", json(materials.map { it.json }).stringify(2))
            put("data/specs.json", json(specs.map { it.json }).stringify(2))
        }
        return file
    }

    @Test fun `PC판이 만든 백업을 그대로 가져온다`() {
        val file = folder.newFile().apply { writeBytes(StoreTest::class.java.getResource("/pc/backup.zip")!!.readBytes()) }
        val result = store.importBackup(file)
        assertEquals(4, result.added)
        val shelf = fresh()
        val p = shelf.projects.single()
        assertEquals("달빛제과", p.name)
        assertTrue(store.history(p.id, p.questions[0].id).isNotEmpty())
        assertEquals(listOf("식빵 백 번 굽기", "동아리 축제"), shelf.materials.map { it.name })
        assertEquals("고양이어 능력시험", shelf.specs.single().name)
        assertEquals(ImportResult(), store.importBackup(file)) // 두 번 가져와도 늘어나지 않는다.
        assertEquals(shelf, fresh())
    }

    @Test fun `핸드폰 백업으로 새 핸드폰에 그대로 옮긴다`() {
        val p = store.save(project()); now += 200_000; store.save(p.write("고친 글"))
        store.save(Material.new(now).edit("소재", "글", emptyList(), now))
        val file = folder.newFile().also { store.exportBackup(it.outputStream()) }
        val other = Store(File(folder.root, "other/data"), { now }, ZoneOffset.UTC)
        assertEquals(2, other.importBackup(file).added)
        assertEquals(fresh().copy(trash = emptyList()), other.load())
        assertEquals(store.history(p.id, p.questions[0].id), other.history(p.id, p.questions[0].id))
    }

    @Test fun `서로 다른 문항을 고쳤으면 둘 다 살린다`() {
        val p = project()
        store.importBackup(zip(listOf(p)))
        now += 1_000; store.save(p.write("핸드폰에서 고친 글"))
        val result = store.importBackup(zip(listOf(p.write("PC에서 쓴 글", 1).edit(role = "제빵 2팀"))))
        assertEquals(1, result.updated)
        assertTrue(result.conflicts.isEmpty())
        val merged = fresh().projects.single()
        assertEquals(listOf("핸드폰에서 고친 글", "PC에서 쓴 글"), merged.questions.map { it.content })
        assertEquals("제빵 2팀", merged.role)
    }

    @Test fun `같은 문항을 둘 다 고쳤으면 핸드폰의 글을 두고 PC의 글은 지난 글에 넣는다`() {
        val p = project()
        store.importBackup(zip(listOf(p)))
        now += 1_000; store.save(p.write("핸드폰에서 고친 글"))
        val result = store.importBackup(zip(listOf(p.write("PC에서 고친 글"))))
        assertEquals(listOf(Conflict("구름빵집", "동기")), result.conflicts)
        assertEquals("핸드폰에서 고친 글", fresh().projects.single().questions[0].content)
        assertTrue("PC에서 고친 글" in texts(p))
        // 같은 백업을 다시 가져와도 또 묻지 않는다.
        assertTrue(store.importBackup(zip(listOf(p.write("PC에서 고친 글")))).conflicts.isEmpty())
        assertEquals("핸드폰에서 고친 글", fresh().projects.single().questions[0].content)
    }

    @Test fun `한쪽에서 지운 것은 다른 쪽에서 고치지 않은 때만 지운다`() {
        val a = project("에이"); val b = project("비"); val c = project("씨")
        store.importBackup(zip(listOf(a, b, c)))
        now += 1_000
        store.save(b.write("핸드폰에서 고친 비")); store.deleteProject(c.id)
        val mine = store.save(project("핸드폰에서만 쓴 글"))
        val result = store.importBackup(zip(listOf(c)))
        assertEquals(1, result.removed)
        val shelf = fresh()
        assertEquals(setOf(b.id, mine.id), shelf.projects.map { it.id }.toSet())
        assertEquals(setOf(a.id, c.id), shelf.trash.map { it.id }.toSet())
    }

    @Test fun `소재를 둘 다 고쳤으면 두 장으로 남긴다`() {
        val m = Material.new(1).edit("바다", "처음", listOf("끈기"), 1)
        store.importBackup(zip(materials = listOf(m)))
        store.save(m.edit("바다", "핸드폰 글", listOf("끈기"), 2))
        val result = store.importBackup(zip(materials = listOf(m.edit("바다", "PC 글", listOf("끈기", "여름"), 3))))
        assertEquals(1, result.conflicts.size)
        val all = fresh().materials
        assertEquals(setOf("핸드폰 글", "PC 글"), all.map { it.notes }.toSet())
        assertEquals(2, all.map { it.id }.toSet().size)
        assertEquals(listOf("끈기", "여름"), all.first { it.id == m.id }.tags)
    }

    @Test fun `백업이 아니거나 깨진 파일이면 아무것도 바꾸지 않는다`() {
        store.save(project())
        val before = fresh()
        val text = folder.newFile().apply { writeText("백업 아님") }
        assertThrows(IOException::class.java) { store.importBackup(text) }
        val empty = folder.newFile()
        ZipOutputStream(empty.outputStream()).use { it.putNextEntry(ZipEntry("사진.txt")); it.closeEntry() }
        assertThrows(IOException::class.java) { store.importBackup(empty) }
        val damaged = folder.newFile()
        ZipOutputStream(damaged.outputStream()).use {
            it.putNextEntry(ZipEntry("data/projects/abc.json")); it.write(project().json.stringify().toByteArray()); it.closeEntry()
        }
        assertThrows(IOException::class.java) { store.importBackup(damaged) }
        assertEquals(before, fresh())
    }

    // ---------- 찾기 ----------
    @Test fun `모든 서랍에서 찾는다`() {
        val p = project("새벽마다 반죽을 지켜보며 끈기를 배웠습니다.")
        val shelf = Shelf(listOf(p), listOf(Material.new(1).edit("끈기 있는 반죽", "", emptyList(), 1)), listOf(Spec.new(SpecKind.Cert, 1).edit(mapOf("name" to "제빵기능사"), 1)))
        assertEquals(listOf(HitKind.Answer, HitKind.Material), shelf.search("반죽 끈기").map { it.kind })
        assertEquals("제빵기능사", shelf.search("자격증 제빵").single().title)
        assertTrue(shelf.search("  ").isEmpty())
        assertNull(shelf.search("없는 말").firstOrNull())
    }
}
