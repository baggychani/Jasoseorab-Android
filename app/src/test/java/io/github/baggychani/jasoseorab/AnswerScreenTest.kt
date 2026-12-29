package io.github.baggychani.jasoseorab

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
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
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xhdpi")
class AnswerScreenTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = rule.activity.application as JasoseorabApp
    private val limit = Limit(LimitUnit.Chars, max = 700)
    private val first = Question.new("함께 일한 경험", limit).write("시집을 만들었습니다.", 1)
    private val second = Question.new("지원 동기", limit).write("책을 좋아합니다.", 1)
    private val one = Project.new("구름출판사", "편집", "2032-05-02", limit, listOf(first, second))
    // 다른 지원서가 같은 문항 ID를 가지고 있는 경우도 서로의 글을 덮어쓰면 안 된다.
    private val two = Project.new("연필서점", "홍보", "2031-01-01", limit, listOf(first.write("책을 알렸습니다.", 2))).archive(1)

    private fun tap(text: String) {
        rule.onNode((hasText(text) or hasContentDescription(text)) and hasClickAction()).performClick()
        rule.waitForIdle()
    }
    private fun menu(text: String) { tap("답변 메뉴"); tap(text) }

    private fun button(label: String) = rule.onNode(hasContentDescription(label) and hasClickAction())
    private fun field(label: String) = rule.onNode(hasContentDescription(label) and hasSetTextAction())
    private fun edit(label: String, text: String) {
        field(label).performSemanticsAction(SemanticsActions.RequestFocus) { it() }.performTextReplacement(text)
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
        tap(first.title)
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
        tap("새 탭")
        button("구름출판사 2번 열기").performClick()
        edit("답변", "어릴 때 읽은 책을 다시 만났습니다.")
        shot("3-다른 문항")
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
        tap("닫기")
        assertFalse(session().writing)
        tap("닫기")
        tap("이어서 쓰기")
        assertTrue(session().writing)
        field("답변").assertExists()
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
        field("답변").assertExists()
        assertEquals(listOf(Page.Answer(one.id, first.id)), session().layout.items)
        rule.runOnUiThread { app.desk.saveNow() }
        assertEquals("둘이서 편집했습니다.", saved().getValue(one.id).questions.single().content)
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
        rule.runOnUiThread { RuntimeEnvironment.setQualifiers("w840dp-h411dp-land-xhdpi") }
        rule.activityRule.scenario.recreate()
        rule.waitForIdle()
        edit("왼쪽 답변", "첫 책을 만들었습니다.")
        edit("오른쪽 답변", "두 번째 책을 찾았습니다.")
        shot("6-가로로 쓰기")
        button("두 문항 자리 바꾸기").performClick()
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
        rule.runOnUiThread { RuntimeEnvironment.setQualifiers("w360dp-h224dp-xhdpi") }
        rule.activityRule.scenario.recreate()
        rule.waitForIdle()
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
}
