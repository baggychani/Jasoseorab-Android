package io.github.baggychani.jasoseorab.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

/** PC판의 실제 코드가 만든 자료(dev/pc-fixture.js)와 같은 결과를 내는지 본다. */
class PcFormatTest {
    private fun resource(name: String) = javaClass.getResource("/pc/$name")!!.readText()

    @Test fun `글자 수와 바이트를 PC판과 똑같이 센다`() {
        for (row in parseJson(resource("measure.json")) as JsonArray) {
            row as JsonObject
            val text = row.text("text")
            fun check(key: String, limit: Limit) = assertEquals("$key: $text", row.number(key).toInt(), limit.measure(text))
            check("chars", Limit(LimitUnit.Chars))
            check("charsNoSpace", Limit(LimitUnit.CharsNoSpace))
            check("utf8", Limit(LimitUnit.Bytes, enc = "utf8", nl = 1))
            check("utf8nl2", Limit(LimitUnit.Bytes, enc = "utf8", nl = 2))
            check("euckr", Limit(LimitUnit.Bytes, enc = "euckr", nl = 1))
            check("euckrnl2", Limit(LimitUnit.Bytes, enc = "euckr", nl = 2))
        }
    }

    @Test fun `붙여 넣은 문항을 PC판과 똑같이 나눈다`() {
        for (row in parseJson(resource("questions.json")) as JsonArray) {
            row as JsonObject
            val mine = parseQuestions(row.text("text")).map { obj("title" to it.title, "prompt" to it.prompt, "limit" to parseLimit(it.title + "\n" + it.prompt, Limit()).toJson()) }
            assertEquals(row.objects("questions"), mine)
        }
    }

    @Test fun `PC판이 쓴 파일을 읽고 다시 쓰면 한 글자도 다르지 않다`() {
        val text = resource("project.json")
        assertEquals(text, parseJson(text).stringify(2))
    }

    @Test fun `폰에서 답변을 고쳐도 모르는 칸은 그대로다`() {
        val p = Project(parseJson(resource("project.json")) as JsonObject)
        val q = p.questions[0]
        val next = p.replace(q.write("가장 " + q.content, 99))
        assertEquals(p.json.with("questions" to null), next.json.with("questions" to null))
        val comment = next.questions[0].json.objects("comments").single()
        assertEquals(3, comment.number("start"))
        assertEquals("달을 닮은 빵", comment.text("quote"))
        assertEquals(p.questions[1].json, next.questions[1].json)
    }

    @Test fun `다 지우면 초안으로 돌아간다`() {
        val q = Question.new("문항", Limit()).write("글", 1).edit(status = QuestionStatus.Done)
        assertEquals(QuestionStatus.Done, q.write("글 더", 2).status)
        assertEquals(QuestionStatus.Draft, q.write("  ", 2).status)
        assertTrue(q.write("", 2).hasWritten)
        assertFalse(Question.new("문항", Limit()).hasWritten)
    }

    @Test fun `글 속의 첨삭 자리를 옮긴다`() {
        fun move(before: String, after: String, start: Int, quote: String) =
            moveComments(listOf(obj("id" to "c", "start" to start, "quote" to quote)), before, after).single().let { it.number("start").toInt() to it.text("quote") }
        assertEquals(4 to "빵", move("나는 빵이 좋다", "나는요 빵이 좋다", 3, "빵"))
        assertEquals(3 to "빵", move("나는 빵이 좋다", "나는 빵이 정말 좋다", 3, "빵"))
        assertEquals(0 to "달을 꼭 닮은", move("달을 닮은 빵", "달을 꼭 닮은 빵", 0, "달을 닮은"))
        assertEquals(-1, move("달을 닮은 빵", "해", 0, "달을 닮은").first)
    }

    @Test fun `마감까지 남은 날`() {
        val today = LocalDate.of(2026, 12, 25)
        assertEquals("D-DAY", Deadline.label(Deadline.daysLeft("2026-12-25T18:00", today)!!))
        assertEquals("D-7", Deadline.label(Deadline.daysLeft("2027-01-01", today)!!))
        assertEquals("D+1", Deadline.label(Deadline.daysLeft("2026-12-24", today)!!))
        assertEquals("1월 1일 금요일", Deadline.describe("2027-01-01"))
        assertEquals("12월 25일 금요일 18:00", Deadline.describe("2026-12-25T18:00"))
        assertTrue(Deadline.isValid(""))
        assertTrue(Deadline.isValid("2027-02-28T09:30"))
        assertFalse(Deadline.isValid("2027-02-30"))
        assertFalse(Deadline.isValid("2027-02-28T9:3"))
    }

    @Test fun `분량을 한 줄로 보여 준다`() {
        assertEquals("3 / 700자", Limit(LimitUnit.Chars, max = 700).progress("가나다"))
        assertEquals("9 / 1,000바이트", Limit().progress("가나다"))
        assertEquals("3자", Limit(LimitUnit.None).progress("가나다"))
        assertTrue(Limit(LimitUnit.Chars, max = 2).isOver("가나다"))
        assertFalse(Limit(LimitUnit.Chars, max = 0).isOver("가나다"))
    }

    /** 폰이 쓴 파일을 남겨 둔다. dev/pc-check.js가 PC판의 코드로 읽어 본다. */
    @Test fun `PC판이 읽어 볼 파일 만들기`() {
        val out = File("build/pc-check").apply { deleteRecursively() }
        val store = Store(File(out, "data"))
        val q = Question.new("지원 동기", Limit(LimitUnit.Chars, max = 700)).write("구름을 \"빵\"으로 굽고 싶어요. ☁️\n\t그래서요.", 5)
        val p = store.save(Project.new("구름빵집", "제빵", "2027-01-31", Limit(), listOf(q, Question.new("둘째", Limit(LimitUnit.None))))
            .edit(status = ProjectStatus.Submitted, url = "https://example.com/a?b=1"))
        val old = Material.new(1).edit("버릴 소재", "내용", emptyList(), 1)
        store.save(old); store.save(Material.new(2).edit("", "남길 소재", listOf("끈기"), 2)); store.deleteMaterial(old.id)
        store.save(Spec.new(SpecKind.Cert, 3).edit(mapOf("name" to "구름 관찰사 2급"), 3))
        File(out, "export.jasoseo").writeText(JasoseoFile.write(p))
    }
}
