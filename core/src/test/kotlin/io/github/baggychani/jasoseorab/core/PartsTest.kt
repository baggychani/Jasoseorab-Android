package io.github.baggychani.jasoseorab.core

import org.junit.Assert.assertEquals
import org.junit.Test

class PartsTest {
    @Test fun `사진이 든 글을 나눴다가 이어도 한 글자도 달라지지 않는다`() {
        for (text in listOf("", "글만", "글\n[[사진: 빵.png|60%]]\n\n뒤", "[[사진: 빵.png]]", "[[사진: a.jpg]]\n[[파일: 공고 [1].pdf]]\n", "\n[[사진: 빵.png]]\n", "말 속의 [[사진: 빵.png]] 글자"))
            assertEquals(text, textOf(partsOf(text)))
        assertEquals(listOf(Part.Words("앞"), Part.Embed("[[사진: 빵.png|60%]]", "빵.png", true, 60), Part.Words("", spare = true)), partsOf("앞\n[[사진: 빵.png|60%]]"))
    }

    @Test fun `쓰는 중인 지원서만 3일 전, 하루 전, 당일에 알린다`() {
        fun p(deadline: String) = Project.new("구름빵집", "", deadline, Limit(LimitUnit.Chars, max = 700), emptyList())
        assertEquals(listOf("2026-12-28T09:00", "2026-12-30T09:00", "2026-12-31T09:00"), remindersOf(listOf(p("2026-12-31"))).map { "${it.at}" })
        assertEquals("2026-12-31T07:00", "${remindersOf(listOf(p("2026-12-31T10:00"))).last().at}")
        assertEquals(listOf(3, 1), remindersOf(listOf(p("2026-12-31T00:00"))).map { it.daysLeft })
        assertEquals(0, remindersOf(listOf(p(""), p("2026-12-31").edit(status = ProjectStatus.Submitted))).size)
    }
}
