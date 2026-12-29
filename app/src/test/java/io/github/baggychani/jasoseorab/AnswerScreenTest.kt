package io.github.baggychani.jasoseorab

import android.content.Context
import android.graphics.Bitmap
import androidx.activity.ComponentDialog
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import io.github.baggychani.jasoseorab.core.Limit
import io.github.baggychani.jasoseorab.core.LimitUnit
import io.github.baggychani.jasoseorab.core.Project
import io.github.baggychani.jasoseorab.core.Question
import io.github.baggychani.jasoseorab.core.Store
import io.github.baggychani.jasoseorab.ui.AnswerSession
import io.github.baggychani.jasoseorab.ui.Page
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xhdpi")
class AnswerScreenTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = rule.activity.application as JasoseorabApp
    private val limit = Limit(LimitUnit.Chars, max = 700)
    private val first = Question.new("함께 일한 경험", limit, "어떤 일을 맡았는지 구체적으로 적어 주세요.").write("시집을 만들었습니다.", 1)
    private val second = Question.new("지원 동기", limit).write("책을 좋아합니다.", 1)
    private val one = Project.new("구름출판사", "편집", "2032-05-02", limit, listOf(first, second))
    // 다른 지원서가 같은 문항 ID를 가지고 있는 경우도 서로의 글을 덮어쓰면 안 된다.
    private val two = Project.new("연필서점", "홍보", "2031-01-01", limit, listOf(first.write("책을 알렸습니다.", 2))).archive(1)

    private fun tap(text: String) {
        rule.onNode((hasText(text) or hasContentDescription(text)) and hasClickAction()).performClick()
        rule.waitForIdle()
    }
    private fun menu(text: String) { tap("답변 메뉴"); tap(text) }
    private fun changeQuestion() = tap("문항 바꾸기")

    private fun button(label: String) = rule.onNode(hasContentDescription(label) and hasClickAction())
    private fun field(label: String) = rule.onNode(hasContentDescription(label) and hasSetTextAction())
    private fun edit(label: String, text: String) {
        field(label).performSemanticsAction(SemanticsActions.RequestFocus) { it() }.performTextReplacement(text)
        rule.waitForIdle()
    }

    private fun resize(qualifiers: String) {
        rule.runOnUiThread { RuntimeEnvironment.setQualifiers(qualifiers) }
        rule.activityRule.scenario.recreate()
        rule.waitForIdle()
    }

    private fun shot(name: String) {
        rule.waitForIdle()
        val file = File("build/screens/편집-$name.png").apply { parentFile!!.mkdirs() }
        val roots = rule.onAllNodes(isRoot())
        // 글을 선택하면 선택 손잡이도 별도의 창으로 뜬다. 가장 큰 창이 편집기다.
        val main = roots.fetchSemanticsNodes().withIndex().maxBy { it.value.size.width * it.value.size.height }.index
        file.outputStream().use { roots[main].captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun session(): AnswerSession {
        val json = app.getSharedPreferences("answers", Context.MODE_PRIVATE).getString("session", null)
        return AnswerSession.read(json) { true }
    }

    private fun saved() = Store(File(app.filesDir, "data")).load().projects.associateBy { it.id }

    @Before fun open() {
        rule.waitUntil(20_000) { app.desk.ready && app.art.ready }
        rule.waitUntil(5_000) { rule.onAllNodesWithText("구글 계정으로 연동").fetchSemanticsNodes().isNotEmpty() }
        tap("나중에")
        rule.runOnUiThread { app.desk.put(one); app.desk.put(two) }
        rule.waitForIdle()
        tap("지원서")
        tap("구름출판사")
        rule.onNode(hasText(first.title) and hasClickAction()).performTouchInput { doubleClick() }
        rule.waitForIdle()
        field("답변").assertExists()
    }

    @Test fun `문항을 찾고 두 지원서에 쓰고 자리를 바꿔도 탭과 본문은 따로 남는다`() {
        menu("나란히 쓰기")
        edit("지원서 또는 문항 찾기", "연필 2031 1번")
        shot("1-문항 찾기")
        button("연필서점 1번 열기").performClick()
        edit("윗칸 답변", "다섯 명이 시집을 엮었습니다.")
        edit("아랫칸 답변", "독서 모임에서 매달 한 권을 소개했습니다.")
        shot("2-두 지원서")
        button("두 문항 자리 바꾸기").performClick()
        rule.waitForIdle()
        assertEquals(listOf(two.id, one.id), session().layout.pair.map { it.pid })
        edit("윗칸 답변", "서점에서 한 달에 한 권을 소개했습니다.")
        button("두 문항 자리 바꾸기").performTouchInput { swipe(center, center + Offset(0f, 105f), 400) }
        rule.waitForIdle()
        assertTrue(session().layout.share > .5f)
        val before = session().layout
        menu("새 탭")
        button("구름출판사 2번 열기").performClick()
        edit("답변", "어릴 때 읽은 책을 다시 만났습니다.")
        shot("3-다른 문항")
        changeQuestion()
        tap("이 지원서의 문항")
        button("2번 문항으로").assertIsSelected()
        tap("문항 목록으로 돌아가기")
        button("구름출판사 2번 탭 닫기").performClick()
        rule.waitForIdle()
        assertEquals(before.pair, session().layout.visible)
        assertEquals(before.share, session().layout.share)
        shot("4-자리 바꾸기")
        rule.activityRule.scenario.recreate()
        rule.waitForIdle()
        field("윗칸 답변").assertExists()
        assertEquals(before.pair, session().layout.visible)
        val result = saved()
        assertEquals("다섯 명이 시집을 엮었습니다.", result.getValue(one.id).questions[0].content)
        assertEquals("어릴 때 읽은 책을 다시 만났습니다.", result.getValue(one.id).questions[1].content)
        assertEquals("서점에서 한 달에 한 권을 소개했습니다.", result.getValue(two.id).questions[0].content)
        assertTrue(result.getValue(two.id).isArchived)
        menu("한 칸으로 쓰기")
        // 홈 바로가기는 보관하지 않은 지원서에서 이어 쓴다.
        changeQuestion()
        tap("구름출판사 1번 탭")
        tap("닫기")
        assertFalse(session().writing)
        tap("닫기")
        rule.onNode(hasText("새 지원서 쓰기") and hasClickAction()).assertExists()
        rule.onNode(hasText("이어서 쓰기")).assertDoesNotExist()
        tap("서랍 닫기")
        tap("이어서 쓰기")
        assertTrue(session().writing)
        assertEquals(Page.Answer(one.id, first.id), session().layout.active)
        assertEquals("다섯 명이 시집을 엮었습니다.", field("답변").fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
    }

    @Test fun `아랫칸에서 쓰다가 윗칸의 문항을 바꾸고 아랫칸의 문항을 다시 선택한다`() {
        val cloudFirst = Page.Answer(one.id, first.id)
        val cloudSecond = Page.Answer(one.id, second.id)
        val pencil = Page.Answer(two.id, first.id)
        changeQuestion()
        button("1번 문항으로").assertIsSelected()
        shot("16-같은 지원서 문항 목록")
        tap("2번 문항으로")
        edit("답변", "책 한 권을 함께 만드는 일이 좋아서입니다.")
        menu("나란히 쓰기")
        tap("연필서점 1번 열기")
        edit("아랫칸 답변", "책방을 찾는 이들과 독서 모임을 꾸렸습니다.")
        button("윗칸 문항").assertIsNotSelected()
        button("아랫칸 문항").assertIsSelected()
        changeQuestion()
        shot("9-1-바꿀 칸 선택")
        button("아랫칸 선택").assertExists()
        tap("윗칸 선택")
        rule.onNode(hasContentDescription("연필서점 1번 열기")).assertIsNotEnabled()
        shot("9-2-윗칸에 넣을 문항 선택")
        tap("구름출판사 1번 열기")
        assertEquals(listOf(cloudFirst, pencil), session().layout.visible)
        assertEquals(cloudFirst, session().layout.active)
        assertEquals(listOf(cloudFirst, cloudSecond, pencil), session().layout.items)
        edit("윗칸 답변", "다섯 명의 시를 모아 책으로 엮었습니다.")
        button("윗칸 문항").assertIsSelected()
        tap("윗칸 문항")
        tap("아랫칸 선택")
        tap("연필서점 1번 열기")
        assertEquals(listOf(cloudFirst, pencil), session().layout.visible)
        assertEquals(pencil, session().layout.active)
        button("아랫칸 문항").assertIsSelected()
        rule.runOnUiThread { app.desk.saveNow() }
        val result = saved()
        assertEquals(listOf("다섯 명의 시를 모아 책으로 엮었습니다.", "책 한 권을 함께 만드는 일이 좋아서입니다."),
            result.getValue(one.id).questions.map { it.content })
        assertEquals("책방을 찾는 이들과 독서 모임을 꾸렸습니다.", result.getValue(two.id).questions.single().content)
    }

    @Test fun `칸을 다시 고르고 문항 바꾸기를 취소하면 두 칸과 쓰던 위치를 유지한다`() {
        menu("나란히 쓰기")
        tap("구름출판사 2번 열기")
        edit("윗칸 답변", "시집의 첫 장을 편집했습니다.")
        field("윗칸 답변").performTextInputSelection(TextRange(4))
        rule.waitForIdle()
        val before = session().layout
        button("윗칸 문항").assertIsSelected()
        tap("아랫칸 문항")
        tap("윗칸 선택")
        rule.onNode(hasContentDescription("구름출판사 2번 열기")).assertIsNotEnabled()
        tap("칸 다시 선택")
        tap("아랫칸 선택")
        rule.onNode(hasContentDescription("구름출판사 1번 열기")).assertIsNotEnabled()
        assertEquals(before, session().layout)
        tap("닫기")
        assertEquals(before, session().layout)
        button("윗칸 문항").assertIsSelected()
        assertEquals(TextRange(4), field("윗칸 답변").fetchSemanticsNode().config[SemanticsProperties.TextSelectionRange])
    }

    @Test fun `목록에서 탭을 끌어 두 칸을 만들고 모든 문항에서 아랫칸을 바꾼 뒤 위아래를 바꾼다`() {
        val cloud = Page.Answer(one.id, first.id)
        val pencil = Page.Answer(two.id, first.id)
        menu("새 탭")
        tap("연필서점 1번 열기")
        changeQuestion()
        button("구름출판사 1번 탭").performTouchInput {
            down(center)
            advanceEventTime(750)
            moveTo(center - Offset(0f, 100f), 40)
            moveTo(center - Offset(0f, 770f), 180)
            up()
        }
        rule.waitForIdle()
        assertEquals(listOf(cloud, pencil), session().layout.visible)
        assertEquals(pencil, session().layout.active)
        menu("모든 문항 보기")
        tap("아랫칸 선택")
        tap("구름출판사 2번 열기")
        assertEquals(listOf(cloud, Page.Answer(one.id, second.id)), session().layout.visible)
        button("아랫칸 문항").assertIsSelected()
        changeQuestion()
        shot("18-위아래 교체")
        tap("위아래 바꾸기")
        assertEquals(listOf(Page.Answer(one.id, second.id), cloud), session().layout.visible)
        button("윗칸 문항").assertIsSelected()
    }

    @Test fun `긴 질문은 두 줄만 보이고 누르면 마지막 문장까지 읽을 수 있다`() {
        val prompt = "여러 사람이 함께 만든 책이나 잡지에서 맡았던 역할과 그 일을 선택한 이유를 설명해 주세요. " +
            "원고를 정리하는 과정에서 다른 사람과 의견이 엇갈렸던 상황을 한 가지 들고, 어떻게 의견을 조율했는지 적어 주세요."
        rule.runOnUiThread { app.desk.put(one.id, first.edit(prompt = prompt)) }
        rule.waitForIdle()
        fun questionLayout(): TextLayoutResult {
            val layouts = mutableListOf<TextLayoutResult>()
            rule.onNode(hasText(prompt)).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            return layouts.single { it.layoutInput.text.text == prompt }
        }
        val preview = questionLayout()
        assertEquals(2, preview.lineCount)
        assertTrue(preview.isLineEllipsized(1))
        shot("14-긴 질문")
        tap(prompt)
        val full = questionLayout()
        assertTrue(full.lineCount > 2)
        assertEquals(prompt.length, full.getLineEnd(full.lineCount - 1, visibleEnd = true))
        shot("15-질문 전체")
        tap("질문 접기")
        assertTrue(questionLayout().isLineEllipsized(1))
        field("답변").assertExists()
    }

    @Test @Config(qualifiers = "w360dp-h640dp-xhdpi", fontScale = 1.3f)
    fun `제목만 긴 문항과 제목이 질문과 같은 문항은 번호 아래에 한 번만 쓴다`() {
        val title = "독서 모임에서 의견이 달랐던 경험이 있다면 본인이 어떤 역할을 맡아 어떻게 해결했는지 말해 주세요."
        for (prompt in listOf("", title)) {
            rule.runOnUiThread { app.desk.put(one.id, first.edit(title = title, prompt = prompt)) }
            rule.waitForIdle()
            val question = rule.onNode(hasText(title)).fetchSemanticsNode().boundsInRoot
            val number = rule.onNode(hasText("1번")).fetchSemanticsNode().boundsInRoot
            assertTrue(question.top >= number.bottom)
            assertTrue(field("답변").fetchSemanticsNode().boundsInRoot.top > question.top)
            tap(title)
            rule.onNode(hasText(title)).assertExists()
            tap("질문 접기")
        }
        shot("17-긴 제목 한 번만")
    }

    @Test fun `맞은편의 제목만 있는 질문을 읽어도 쓰던 칸과 커서는 그대로다`() {
        menu("나란히 쓰기")
        tap("구름출판사 2번 열기")
        val answer = "시집의 교정과 표지 작업을 맡았습니다."
        edit("윗칸 답변", answer)
        field("윗칸 답변").performTextInputSelection(TextRange(3))
        rule.waitForIdle()
        button("윗칸 문항").assertIsSelected()
        tap(second.title)
        rule.onNode(hasText("구름출판사 2번")).assertExists()
        rule.onNode(hasText(second.title)).assertExists()
        tap("질문 접기")
        button("윗칸 문항").assertIsSelected()
        val writing = field("윗칸 답변").fetchSemanticsNode().config
        assertEquals(answer, writing[SemanticsProperties.EditableText].text)
        assertEquals(TextRange(3), writing[SemanticsProperties.TextSelectionRange])
        assertEquals(second.content, field("아랫칸 답변").fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
    }

    @Test fun `긴 질문과 초과 분량을 확인한 뒤에도 쓰던 답변을 그대로 고친다`() {
        val answer = "가나다라마바사 ".repeat(88)
        edit("답변", answer)
        tap("답변 메뉴")
        shot("12-문항 메뉴")
        tap("질문 펼치기")
        rule.onNode(hasText(first.prompt)).assertExists()
        rule.onNode(hasText("4자 넘쳤어요")).assertExists()
        tap("질문 접기")
        field("답변").assertExists()
        rule.runOnUiThread { app.desk.saveNow() }
        assertEquals(answer, saved().getValue(one.id).questions.first().content)
    }

    @Test fun `문항 삭제를 취소하거나 뒤로 가면 쓰던 글과 탭이 그대로 남는다`() {
        val answer = "짧은 시를 모아 한 권으로 엮었습니다."
        edit("답변", answer)
        menu("문항 고치기")
        rule.runOnUiThread { app.desk.saveNow() }
        val before = saved()
        assertEquals(answer, before.getValue(one.id).questions.first().content)
        val layout = session().layout
        for (back in listOf(false, true)) {
            tap("이 문항 삭제")
            rule.onNode(isDialog()).assertExists()
            rule.onNode(hasText("이 문항을 삭제할까요?")).assertExists()
            if (back) {
                rule.runOnUiThread { (ShadowDialog.getLatestDialog() as ComponentDialog).onBackPressedDispatcher.onBackPressed() }
                rule.waitForIdle()
            } else tap("취소")
            rule.onNode(isDialog()).assertDoesNotExist()
            field("공고에 적힌 질문").assertExists()
            assertEquals(layout, session().layout)
            rule.runOnUiThread { app.desk.saveNow() }
            assertEquals(before, saved())
        }
    }

    @Test @Config(qualifiers = "w360dp-h640dp-xhdpi", fontScale = 1.3f)
    fun `같은 지원서의 두 칸에서 쓴 뒤 하나를 삭제해도 남은 탭이 다른 답변을 덮지 않는다`() {
        menu("나란히 쓰기")
        button("구름출판사 2번 열기").performClick()
        edit("윗칸 답변", "둘이서 편집했습니다.")
        edit("아랫칸 답변", "처음 책을 만났습니다.")
        shot("5-좁은 화면")
        menu("문항 고치기")
        tap("이 문항 삭제")
        rule.onNode(isDialog()).assertExists()
        assertEquals(2, app.desk.project(one.id)!!.questions.size)
        tap("삭제")
        field("답변").assertExists()
        assertEquals(listOf(Page.Answer(one.id, first.id)), session().layout.items)
        rule.runOnUiThread { app.desk.saveNow() }
        assertEquals("둘이서 편집했습니다.", saved().getValue(one.id).questions.single().content)
        rule.onNode(hasText("되돌리기") and hasClickAction()).performClick()
        rule.waitForIdle()
        rule.runOnUiThread { app.desk.saveNow() }
        val restored = saved().getValue(one.id).questions
        assertEquals(listOf(first.id, second.id), restored.map { it.id })
        assertEquals(listOf("둘이서 편집했습니다.", "처음 책을 만났습니다."), restored.map { it.content })
    }

    @Test fun `고른 글은 맞은편 커서에 복사하고 원래 글과 양쪽의 되돌리기를 지킨다`() {
        menu("나란히 쓰기")
        button("구름출판사 2번 열기").performClick()
        edit("아랫칸 답변", "머리 끝")
        field("아랫칸 답변").performTextInputSelection(TextRange(3))
        rule.waitForIdle()
        edit("윗칸 답변", "한 권을 다듬었습니다.")
        field("윗칸 답변").performTextInputSelection(TextRange(2, 5))
        rule.waitForIdle()
        shot("8-선택한 글 복사")
        tap("아랫칸에 복사")
        fun checkAnswer(target: String) {
            rule.waitForIdle()
            rule.runOnUiThread { app.desk.saveNow() }
            val rows = saved().getValue(one.id).questions
            assertEquals("한 권을 다듬었습니다.", rows.first().content)
            assertEquals(target, rows[1].content)
        }
        checkAnswer("머리 권을 끝")
        tap("되돌리기")
        checkAnswer("머리 끝")
        tap("다시")
        checkAnswer("머리 권을 끝")
    }

    @Test fun `편집기를 덮고 검색한 글을 옆에 열 때 다른 곳에서 고친 본문과 선택한 자리가 남는다`() {
        field("답변").performSemanticsAction(SemanticsActions.RequestFocus) { it() }
            .performTextInputSelection(TextRange(2, 4))
        rule.waitForIdle()
        tap("닫기")
        val tab = Page.Answer(one.id, first.id)
        assertEquals(2, session().positions.getValue(tab).start)
        assertEquals(4, session().positions.getValue(tab).end)
        tap("닫기")
        tap("서랍 닫기")
        rule.runOnUiThread { app.desk.write(one.id, first.id, "그림책을 만들었습니다.") }
        tap("답변과 소재 찾기")
        edit("기억나는 말을 적어 보세요", "연필서점")
        tap("쓰던 글과 나란히 열기")
        assertEquals(tab, session().layout.active)
        assertTrue(session().layout.split)
        edit("아랫칸 답변", "서점에서 책을 골랐습니다.")
        rule.runOnUiThread { app.desk.saveNow() }
        assertEquals("그림책을 만들었습니다.", saved().getValue(one.id).questions[0].content)
    }

    @Test
    fun `가로로 돌리면 두 칸을 좌우로 쓰고 위치를 바꿀 수 있다`() {
        menu("나란히 쓰기")
        button("구름출판사 2번 열기").performClick()
        rule.waitForIdle()
        resize("w840dp-h411dp-land-xhdpi")
        edit("왼쪽 답변", "첫 책을 만들었습니다.")
        edit("오른쪽 답변", "두 번째 책을 찾았습니다.")
        shot("6-가로로 쓰기")
        changeQuestion()
        button("왼쪽 선택").assertExists()
        button("오른쪽 선택").assertExists()
        shot("6-가로로 바꿀 칸 선택")
        tap("좌우 바꾸기")
        assertEquals(listOf(second.id, first.id), session().layout.visible.map { it.qid })
        button("왼쪽 문항").assertIsSelected()
        edit("오른쪽 답변", "첫 책을 다시 만들었습니다.")
        rule.runOnUiThread { app.desk.saveNow() }
        assertEquals(listOf("첫 책을 다시 만들었습니다.", "두 번째 책을 찾았습니다."),
            saved().getValue(one.id).questions.map { it.content })
    }

    @Test fun `자판 위에 작은 공간만 남아 있어도 두 문항 모두 고칠 수 있다`() {
        menu("나란히 쓰기")
        button("구름출판사 2번 열기").performClick()
        rule.waitForIdle()
        button("두 문항 자리 바꾸기").performTouchInput { swipe(center, center - Offset(0f, 345f), 400) }
        rule.waitForIdle()
        resize("w360dp-h224dp-xhdpi")
        edit("윗칸 답변", "두 번째 시집입니다.")
        edit("아랫칸 답변", "도서관에 책을 기증했습니다.")
        shot("7-자판 위의 작은 두 칸")
        rule.runOnUiThread { app.desk.saveNow() }
        assertEquals(listOf("두 번째 시집입니다.", "도서관에 책을 기증했습니다."),
            saved().getValue(one.id).questions.map { it.content })
        field("아랫칸 답변").performTextInputSelection(TextRange(0, 3))
        rule.waitForIdle()
        tap("윗칸에 복사")
        rule.runOnUiThread { app.desk.saveNow() }
        val both = saved().getValue(one.id).questions
        assertTrue(both[0].content.contains("도서관"))
        assertEquals("도서관에 책을 기증했습니다.", both[1].content)
    }

    @Test fun `긴 답변을 쓰다가 자판 위에 두 칸만 남아도 문항 목록과 답변 메뉴를 열 수 있다`() {
        val poems = """
            다섯 명이 함께 만든 시집에서 저는 원고를 모으고 교정을 맡았습니다. 처음에는 각자 고친 파일을 메일로 보내다 보니 같은 시의 마지막 행이 두 가지로 남았습니다.

            다음 회의부터는 한 부씩 인쇄한 원고에 수정한 곳을 표시하고, 다 함께 소리 내어 읽은 뒤에 최종 원고를 정했습니다. 그렇게 모은 서른 편의 시를 한 권으로 엮었습니다.
        """.trimIndent()
        val bookshop = """
            동네 서점에서 한 달에 한 번 독서 모임을 열었습니다. 모임을 마치고 돌아가는 길에 한 분이 책을 끝까지 읽지 못해 이야기를 꺼내기 어려웠다고 했습니다.

            다음 달부터는 마음에 든 한 문장만 가져오기로 했습니다. 모임에서 나눈 문장들을 작은 책갈피에 옮겨 적고 서점 한쪽에 전시했습니다.
        """.trimIndent()
        menu("나란히 쓰기")
        tap("연필서점 1번 열기")
        edit("윗칸 답변", poems)
        edit("아랫칸 답변", bookshop)
        shot("10-긴 답변 두 편")
        resize("w844dp-h364dp-land-xhdpi")
        shot("13-긴 답변 가로")

        // 실제 자판 대신 자판이 열린 뒤 편집기에 남는 높이로 확인한다.
        resize("w390dp-h270dp-xhdpi")
        button("문항 바꾸기").assertDoesNotExist()
        field("윗칸 답변").assertExists()
        field("아랫칸 답변").assertExists()
        button("아랫칸 문항").assertIsSelected()
        shot("11-자판 위의 긴 답변")
        tap("아랫칸 문항")
        menu("한 칸으로 쓰기")
        field("답변").assertExists()
        assertEquals(listOf(Page.Answer(two.id, first.id)), session().layout.visible)
        val result = saved()
        assertEquals(poems, result.getValue(one.id).questions.first().content)
        assertEquals(bookshop, result.getValue(two.id).questions.single().content)
    }
}
