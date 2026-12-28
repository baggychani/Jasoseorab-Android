package io.github.baggychani.jasoseorab.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.LocalDate
import java.time.ZoneOffset

class SampleCleanupTest {
    @get:Rule val folder = TemporaryFolder()
    private var day = LocalDate.of(2026, 12, 31)
    private val store by lazy {
        Store(File(folder.root, "data"), { day.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli() },
            ZoneOffset.UTC, { it.startsWith("ex_") })
    }
    private val q = Question.new("지원 동기", Limit()).withId("ex_q").write("예시 문장", 1)
    private val p = Project.new("노을제과", "", "", Limit(), listOf(q)).withId("ex_p")
    private val m = Material.new(1).withId("ex_m").edit("빵 만들기", "예시", listOf("제빵"), 1)
    private val s = Spec.new(SpecKind.Lang, 1).withId("ex_s").edit(mapOf("name" to "언어 시험", "score" to "70"), 1)

    private fun examples(date: LocalDate) = Shelf(
        projects = listOf(p.edit(deadline = date.plusDays(3).toString()), p.withId("ex_sub").edit(status = ProjectStatus.Submitted)),
        materials = listOf(m), specs = listOf(s),
    )

    @Test fun `예시를 넣은 날을 기준으로 손대지 않은 글과 제출 예시만 비운다`() {
        examples(day).projects.forEach { store.save(it) }
        store.save(m)
        store.save(s)
        store.save(p.withId("regular"))
        store.save(p.withId("ex_unrelated"))
        day = day.plusDays(2)
        assertEquals(0, store.clearSamples(::examples))
        assertEquals(setOf("regular", "ex_unrelated"), store.load().projects.map { it.id }.toSet())
        assertTrue(store.load().materials.isEmpty() && store.load().specs.isEmpty() && store.trash().isEmpty())
    }

    @Test fun `본문 그대로여도 메모와 태그와 점수와 모르는 칸은 휴지통으로 보낸다`() {
        val sample = examples(day).projects.first()
        val changed = sample.replace(q.edit(memo = "고쳐 쓸 부분"))
        val submitted = examples(day).projects.last()
        store.save(changed)
        store.save(Project(submitted.json.with("future" to "PC에서 남긴 값")))
        store.save(m.edit(m.title, m.notes, listOf("반죽"), 1))
        store.save(s.edit(mapOf("score" to "95"), 1))
        assertEquals(4, store.clearSamples(::examples))
        store.trash().forEach { store.restore(it) }
        val shelf = store.load()
        assertEquals("고쳐 쓸 부분", shelf.projects.single { it.id == p.id }.questions.single().memo)
        assertEquals("PC에서 남긴 값", shelf.projects.single { it.id == submitted.id }.json.text("future"))
        assertEquals(listOf("반죽"), shelf.materials.single().tags)
        assertEquals("95", shelf.specs.single()["score"])
    }

    @Test fun `지난 글에 별표와 이름만 남기거나 다른 문항 기록이 있어도 되돌릴 수 있다`() {
        examples(day).projects.forEach { store.save(it) }
        val row = store.history(p.id, q.id).single()
        store.editHistory(p.id, q.id, row.id, "첫 문장", true)
        store.keep("ex_sub", "old", "예전에 쓴 글", "manual", "")
        assertEquals(2, store.clearSamples(::examples))
        store.trash().forEach { store.restore(it) }
        assertEquals(row.copy(name = "첫 문장", starred = true), store.history(p.id, q.id).single())
        assertEquals("예전에 쓴 글", store.history("ex_sub", "old").single().content)
    }
}
