package io.github.baggychani.jasoseorab.core

import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DeadlineTest {
    private fun application(due: String) = Project.new("다정문고", "책방 기획", due, Limit(), emptyList())

    @Test fun `홈은 마감 시각이 지난 건을 빼고 날짜만 정한 건을 같은 날 맨 뒤에 둔다`() {
        val morning = application("2027-01-02T09:00")
        val evening = application("2027-01-02T18:00")
        val anytime = application("2027-01-02")
        val tomorrow = application("2027-01-03T07:00")
        val projects = listOf(anytime, tomorrow, morning, evening, application(""), application("2027-01-02T11:00").archive(1),
            application("2027-01-02T12:00").edit(status = ProjectStatus.Hold))
        fun next(time: String) = Deadline.next(projects, LocalDateTime.parse(time))
        assertEquals(morning, next("2027-01-02T08:59"))
        assertEquals(evening, next("2027-01-02T09:00"))
        assertEquals(anytime, next("2027-01-02T18:00"))
        assertEquals(tomorrow, next("2027-01-03T00:00"))
        assertNull(next("2027-01-03T07:00"))
    }

    @Test fun `표시하는 알림은 마감과 현재 시각 사이에 남은 실제 예약과 같다`() {
        val now = LocalDateTime.parse("2027-01-02T09:00")
        for (end in listOf("2027-01-05T07:00", "2027-01-05T07:01", "2027-01-03", "2027-01-02T18:00", "")) {
            val expected = remindersOf(listOf(application(end))).filter { it.at > now }.map { it.daysLeft }
            assertEquals(expected, Deadline.upcomingReminderDays(end, now))
        }
        assertEquals(listOf(1), Deadline.upcomingReminderDays("2027-01-05T07:00", now))
        assertEquals(listOf(1, 0), Deadline.upcomingReminderDays("2027-01-05T07:01", now))
        assertEquals(listOf(0), Deadline.upcomingReminderDays("2027-01-03", now))
    }
}
