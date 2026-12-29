package io.github.baggychani.jasoseorab.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ProjectTrashRestoreTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun `제목 없는 문항을 지웠다가 되돌리면 질문 원문과 답변과 분량이 제자리에 남는다`() {
        val data = folder.newFolder("data")
        val store = Store(data)
        val first = Question.new("", Limit(LimitUnit.CharsNoSpace, max = 500), "맡은 일을 적어 주세요.")
            .write("동네 책방에서 전시를 열었습니다.", 1)
        val second = Question.new("지원 동기", Limit()).write("책을 좋아합니다.", 2)
        val p = store.save(Project.new("다정문고", "기획", "", Limit(), listOf(first, second)))
        store.save(p.withQuestions(listOf(second)))
        store.drop(p.id, first.id)
        val after = store.load().projects.single()
        assertEquals(listOf(second), after.questions)
        assertTrue(store.history(p.id, first.id).any { it.content == first.content })
        store.save(after.withQuestions(listOf(first) + after.questions))
        assertEquals(p.questions, Store(data).load().projects.single().questions)
    }

    @Test fun `버린 지원서를 다시 열어 복원하면 모든 문항의 분량과 답변과 지난 글이 남는다`() {
        val data = folder.newFolder("data")
        val now = 1_800_000_000_000L
        val store = Store(data, { now })
        val first = Question.new("지원 동기", Limit(LimitUnit.Chars, max = 500)).write("책을 좋아합니다.", now)
        val second = Question.new("함께한 일", Limit(max = 1500)).write("작은 서가를 만들었습니다.\n매주 새 책을 골랐습니다.", now)
        val project = store.save(Project.new("구름도서관", "사서", "", Limit(), listOf(first, second)))
        store.rememberAnswer(project.id, first.id, "도서관을 좋아합니다.", "첫 초안")
        val history = store.history(project.id, first.id)

        store.deleteProject(project.id)
        val reopened = Store(data)
        val shelf = reopened.load()
        assertTrue(shelf.projects.isEmpty())
        val item = shelf.trash.single()
        assertEquals(project.id, item.id)
        reopened.restore(item)

        val restored = Store(data)
        val result = restored.load()
        assertTrue(result.trash.isEmpty())
        assertEquals(listOf(project), result.projects)
        assertEquals(history, restored.history(project.id, first.id))
    }
}
