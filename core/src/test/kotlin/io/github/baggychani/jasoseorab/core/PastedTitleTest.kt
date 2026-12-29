package io.github.baggychani.jasoseorab.core

import org.junit.Assert.assertEquals
import org.junit.Test

class PastedTitleTest {
    private fun question(text: String, base: Limit = Limit(LimitUnit.Chars, max = 700)) =
        parseQuestions("1. $text").single().asApplicationQuestion(base)

    @Test fun `문항에는 질문만 남기고 분량은 별도로 저장한다`() {
        val title = "함께 만든 독서 모임을 소개해 주세요."
        val original = "$title (500자 이내)"
        val raw = parseQuestions(original).single()
        for (base in listOf(Limit(LimitUnit.Chars, max = 500), Limit(LimitUnit.None, max = 0), Limit())) {
            val q = raw.asApplicationQuestion(base)
            assertEquals(title, q.title)
            assertEquals(Limit(LimitUnit.Chars, max = 500), Limit.from(q.limitJson))
        }
        assertEquals(original, raw.title)
    }

    @Test fun `다른 괄호와 문장 부호는 유지하고 적용한 조건만 뺀다`() {
        val title = "어떻게 해결했나요? (본인 역할 포함)"
        for (note in listOf("(500자 이내)", "[최대 500자]", "（５００자 이하）", "500자 이내", "(500자)")) {
            val q = question("$title $note")
            assertEquals(note, title, q.title)
            assertEquals(500, Limit.from(q.limitJson).max)
        }
        assertEquals("지원 동기", question("지원 동기(700자 이내)").title)
        assertEquals("목표", question("[500자 이내] 목표").title)
        assertEquals("성장 과정", question("성장 과정 최대 1,500자").title)
        assertEquals("지원 동기", question("지원 동기 (최소 200자 최대 800자)").title)
        assertEquals("활동 소개", question("활동 소개 (500자 이내) (공백 제외)").title)
        assertEquals("경험을 적어 주세요.", question("경험을 적어 주세요 (500자 이내).").title)
    }

    @Test fun `바이트와 공백 조건과 범위를 보존한다`() {
        val bytes = question("활동 소개 (1,500 Bytes 이내)", Limit(enc = "euckr"))
        assertEquals("활동 소개", bytes.title)
        assertEquals(Limit(max = 1500, enc = "euckr"), Limit.from(bytes.limitJson))
        val range = question("입사 후 포부 [300~500자, 공백 제외]")
        assertEquals("입사 후 포부", range.title)
        assertEquals(Limit(LimitUnit.CharsNoSpace, min = 300, max = 500), Limit.from(range.limitJson))
        val min = question("자기소개 (500자 이상)")
        assertEquals("자기소개", min.title)
        assertEquals(Limit(LimitUnit.Chars, min = 500, max = 0), Limit.from(min.limitJson))
    }

    @Test fun `최소와 최대에 조사까지 붙은 분량만 제목과 질문에서 뺀다`() {
        val title = "지원 동기"
        val range = Limit(LimitUnit.Chars, min = 300, max = 500)
        for (note in listOf("최소 300자 이상, 최대 500자 이하", "300자 이상 500자 이내", "최소 300자 · 500자까지")) {
            val q = question("$title ($note)")
            assertEquals(title, q.title)
            assertEquals(range, Limit.from(q.limitJson))
        }
        val details = question("$title\n지원 계기를 소개해 주세요.\n최소 300자 이상, 최대 500자 이내, 공백 제외")
        assertEquals("지원 계기를 소개해 주세요.", details.prompt)
        assertEquals(range.copy(unit = LimitUnit.CharsNoSpace), Limit.from(details.limitJson))
        val bytes = question("$title (최소 300바이트 이상 / 최대 1,500바이트 이내)")
        assertEquals(title, bytes.title)
        assertEquals(Limit(min = 300, max = 1500), Limit.from(bytes.limitJson))
        for (note in listOf("최소 300자 이상, 최대 500자 이하, 동기 포함", "최소 300자 이상, 최대 500바이트 이하",
            "300자 이상 또는 500자 이하", "최소 300자 이상, 최대 200자 이하", "300자 이상, 500자 이상")) {
            val original = "$title ($note)"
            assertEquals(original, question(original).title)
        }
    }

    @Test fun `상세 설명에 따로 적힌 분량을 옮겨도 나머지 줄은 남는다`() {
        val q = question("지원 동기\n첫 경험을 소개해 주세요.\n최대 620자\n마지막에 배운 점도 적어 주세요.")
        assertEquals("지원 동기", q.title)
        assertEquals("첫 경험을 소개해 주세요.\n마지막에 배운 점도 적어 주세요.", q.prompt)
        assertEquals(620, Limit.from(q.limitJson).max)
    }

    @Test fun `기존 지원서에 문항을 더해도 원래 답변은 그대로 두고 새 분량만 분리한다`() {
        val base = Limit(LimitUnit.Bytes, max = 1500, enc = "euckr")
        val first = Question.new("활동 소개 (원문)", base).write("매달 독서 모임을 열었습니다.", 1)
        val project = Project.new("푸른서점", "기획", "", base, listOf(first))
        val additions = parseQuestions("1. 지원 동기 (500자 이내)\n이유를 적어 주세요.\n2. 활동 계획")
            .map { it.asApplicationQuestion(project.defaultLimit) }
        val updated = project.withQuestions(project.questions + additions)
        assertEquals(first, updated.questions[0])
        assertEquals("지원 동기", updated.questions[1].title)
        assertEquals("이유를 적어 주세요.", updated.questions[1].prompt)
        assertEquals(LimitUnit.Chars, updated.limitOf(updated.questions[1]).unit)
        assertEquals(500, updated.limitOf(updated.questions[1]).max)
        assertEquals(base, updated.limitOf(updated.questions[2]))
    }

    @Test fun `숫자를 포함한 문장이나 모호한 조건은 지우지 않는다`() {
        for (title in listOf("500자 이내로 설명해 주세요.", "지원 동기 (예시 500자)", "주요 경험 (3가지)",
            "활동 (500자 이내, 역할도 명시)", "활동 (1자)", "(500자 이내)", "활동 (500자 이내", "과제 (500자) 예시",
            "역할을 500자 이내로 기술", "활동 (500자 또는 700자)", "목표 (500자 이상 1,000바이트 이내)")) {
            assertEquals(title, title, question(title).title)
        }
        val conflict = question("지원 동기 (500자 이내)\n최대 600자")
        assertEquals("지원 동기 (500자 이내)", conflict.title)
        assertEquals(600, Limit.from(conflict.limitJson).max)
    }
}
