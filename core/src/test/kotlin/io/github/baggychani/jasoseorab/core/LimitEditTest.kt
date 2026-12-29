package io.github.baggychani.jasoseorab.core

import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LimitEditTest {
    @get:Rule val folder = TemporaryFolder()
    private val base = Limit(LimitUnit.Bytes, min = 100, max = 1500, enc = "euckr", nl = 2)
    private val extra = obj("option" to "keep")

    @Test fun `기본 분량을 바꿔 저장해도 기존 문항이 물려받은 기준과 답변은 그대로다`() {
        fun question(raw: JsonObject?): Question {
            val q = Question.new("지역 행사", base).write("독서 모임을 열었습니다.", 1)
            return Question(q.json.with("limit" to raw, "pcField" to extra))
        }
        val complete = question(base.toJson().with("pc" to extra))
        val missing = question(null)
        val partial = question(obj("max" to 800, "pc" to extra))
        val unknown = question(base.toJson().with("unit" to "pages"))
        val project = Project.new("구름서점", "기획", "", base, listOf(complete, missing, partial, unknown))
        val next = Limit(LimitUnit.CharsNoSpace, max = 600)
        Store(folder.root).save(project.edit(limit = next))
        val saved = Store(folder.root).load().projects.single()
        assertEquals(next, saved.defaultLimit)
        assertEquals(complete, saved.questions[0])
        assertEquals(unknown, saved.questions[3])
        assertEquals(base, saved.limitOf(saved.questions[1]))
        assertEquals(base.copy(max = 800), saved.limitOf(saved.questions[2]))
        assertEquals(extra, saved.questions[2].limitJson?.get("pc"))
        for ((old, current) in project.questions.zip(saved.questions)) {
            assertEquals(old.json - "limit", current.json - "limit")
        }
    }

    @Test fun `최댓값을 고쳐도 PC가 넣은 분량 부가 정보와 낯선 단위를 지우지 않는다`() {
        val raw = base.toJson().with("pc" to extra, "unit" to "pages")
        val question = Question(Question.new("목표", base).json.with("limit" to raw))
        val project = Project(Project.new("달빛서점", "", "", base, listOf(question)).json.with("defaultLimit" to raw))
        val next = base.copy(max = 900)
        assertEquals(raw.with("max" to 900), project.edit(limit = next).json["defaultLimit"])
        assertEquals(raw.with("max" to 900), question.edit(limit = next).limitJson)
        assertEquals(raw.with("unit" to "chars"), question.edit(limit = base.copy(unit = LimitUnit.Chars)).limitJson)
        val inherited = base.copy(unit = LimitUnit.Chars)
        assertEquals(raw.with("max" to 700), question.edit(limit = inherited.copy(max = 700), previousLimit = inherited).limitJson)
    }

    @Test fun `완전한 문항과 핸드폰이 읽지 못하는 항목은 기본값을 바꿔도 다시 쓰지 않는다`() {
        val question = Question.new("다짐", base)
        val raw = Project.new("숲 서점", "", "", base, listOf(question)).json
        val project = Project(raw.with("questions" to listOf(question.json, "pc-only")))
        val edited = project.edit(limit = base.copy(max = 900))
        assertEquals(project.json["questions"], edited.json["questions"])
    }
}
