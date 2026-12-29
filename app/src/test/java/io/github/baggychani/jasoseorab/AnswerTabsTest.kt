package io.github.baggychani.jasoseorab

import io.github.baggychani.jasoseorab.core.Limit
import io.github.baggychani.jasoseorab.core.Project
import io.github.baggychani.jasoseorab.core.Question
import io.github.baggychani.jasoseorab.ui.AnswerLayout
import io.github.baggychani.jasoseorab.ui.AnswerPosition
import io.github.baggychani.jasoseorab.ui.AnswerSession
import io.github.baggychani.jasoseorab.ui.Page
import io.github.baggychani.jasoseorab.ui.matchingAnswers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AnswerTabsTest {
    private val a = Page.Answer("one", "q1")
    private val b = Page.Answer("one", "q2")
    private val c = Page.Answer("two", "q1")
    private val d = Page.Answer("two", "q2")

    @Test fun `같은 지원서의 두 문항을 나란히 두고 다른 지원서를 오가도 보던 두 칸은 그대로다`() {
        val both = AnswerLayout().open(a).open(b, beside = true)
        assertEquals(listOf(a, b), both.visible)
        assertEquals(a, both.active)
        val next = both.open(c)
        assertEquals(listOf(c), next.visible)
        assertEquals(listOf(a, b), next.open(b).visible)
        val replaced = next.open(b).open(d, beside = true)
        assertEquals(listOf(d, b), replaced.visible)
        assertEquals(listOf(a, b, c, d), replaced.items)
        assertEquals(b, replaced.active)
        assertEquals(listOf(b, d), replaced.drop(d, 1).visible)
        assertEquals(listOf(a, b), replaced.drop(a, 0).visible)
        assertEquals(listOf(d, c), replaced.drop(c, 1).visible)
        assertEquals(d, replaced.remove(b).active)
        assertFalse(replaced.remove(b).split)
        assertTrue(both.remove(a).remove(b).items.isEmpty())
        assertEquals(AnswerLayout(), both.remove(a).remove(b))
    }

    @Test fun `접어 둔 두 칸은 목록에서 다시 펴고 쓰던 쪽만 교체해도 크기와 탭 순서가 남는다`() {
        val both = AnswerLayout().open(a).open(b, beside = true).resize(.6f)
        val single = both.open(c)
        assertEquals(listOf(c), single.visible)
        val restored = single.select(a)
        assertEquals(listOf(a, b), restored.visible)
        assertEquals(restored, restored.select(a))
        val left = restored.select(c)
        assertEquals(restored.copy(pair = listOf(c, b), active = c), left)
        val right = left.select(b).select(a)
        assertEquals(restored.copy(pair = listOf(c, a), active = a), right)
    }

    @Test fun `두 칸 중 고른 칸만 교체하며 같은 문항을 양쪽에 배치하지 않는다`() {
        val both = AnswerLayout().open(a).open(b, beside = true).resize(.63f)
        val bottom = both.select(c, replace = b)
        assertEquals(listOf(a, c), bottom.visible)
        assertEquals(c, bottom.active)
        assertEquals(listOf(a, b, c), bottom.items)
        assertEquals(.63f, bottom.share)
        val top = bottom.select(b, replace = a)
        assertEquals(listOf(b, c), top.visible)
        assertEquals(b, top.active)
        assertEquals(top.items, bottom.items)
        assertEquals(top, top.select(c, replace = b))
        assertEquals(top, top.select(d, replace = a))
        assertEquals(top.copy(active = c), top.select(c, replace = c))
    }

    @Test fun `꺼진 뒤에는 본문 없이 문항별 선택과 스크롤을 복원하고 사라진 문항만 뺀다`() {
        val layout = AnswerLayout().open(a).open(b).open(c).open(a, beside = true).resize(.65f)
        val saved = AnswerSession(layout, mapOf(a to AnswerPosition(1, 5, 53), c to AnswerPosition(7, 3, 24)), true)
        val text = saved.encode()
        assertEquals(saved, AnswerSession.read(text) { true })
        val missing = AnswerSession.read(text) { it != b }
        assertEquals(listOf(a, c), missing.layout.items)
        assertEquals(listOf(c, a), missing.layout.visible)
        assertEquals(saved.positions, missing.positions)
        val one = AnswerSession.read(text) { it != c }
        assertEquals(a, one.layout.active)
        assertFalse(one.layout.split)
        assertEquals(AnswerSession(), AnswerSession.read(text) { false })
        assertEquals(AnswerSession(), AnswerSession.read("{") { true })
        assertEquals(AnswerSession(), AnswerSession.read("""{"version":2}""") { true })
        assertEquals(.3f, layout.resize(-100f).share)
        assertEquals(.7f, layout.resize(1.5f).share)
        assertEquals(.5f, layout.resize(Float.NaN).share)
    }

    @Test fun `문항 번호는 본문의 번호와 구분하고 지원 연도나 질문과 답변으로도 찾는다`() {
        val questions = List(11) { i -> Question.new("지원 동기", Limit(), "질문 원문").write("${i + 1}번째 연습입니다. 1번을 읽었습니다.", 1) }
        val first = Project.new("달빛 서점", "편집", "2032-02-10", Limit(), questions)
        val second = Project.new("달빛 서점", "판매", "2033-02-10", Limit(), questions).archive(1)
        val all = listOf(first, second)
        assertEquals(listOf(Page.Answer(first.id, questions.first().id)), all.matchingAnswers("달빛 2032 1번"))
        assertEquals(listOf(Page.Answer(second.id, questions.last().id)), all.matchingAnswers("연습 판매 11번 원문"))
        assertEquals(22, all.matchingAnswers("달빛 동기").size)
        assertTrue(all.matchingAnswers("책방 11번").isEmpty())
    }
}
