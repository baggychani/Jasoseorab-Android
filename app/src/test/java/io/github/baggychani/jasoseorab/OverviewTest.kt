package io.github.baggychani.jasoseorab

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.text.TextLayoutResult
import io.github.baggychani.jasoseorab.core.Limit
import io.github.baggychani.jasoseorab.core.LimitUnit
import io.github.baggychani.jasoseorab.core.Project
import io.github.baggychani.jasoseorab.core.Question
import io.github.baggychani.jasoseorab.ui.shortDeadline
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h800dp-notnight-xhdpi")
class OverviewTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = rule.activity.application as JasoseorabApp
    private val limit = Limit(LimitUnit.Chars, max = 500)
    private val project = Project.new("2027 상반기 다솜학당재단", "국외 파견 한국어 교원",
        LocalDate.now().plusDays(3).toString() + "T13:00", limit, listOf(
            Question.new("해외 한국어 교육에 지원한 동기를 말씀해 주세요.", limit)
                .write("첫 수업을 마친 날, 한 학습자가 병원에서 아픈 곳을 설명하지 못해 그냥 돌아왔다고 했습니다.\n\n다음 시간에는 교실을 작은 진료실로 꾸몄습니다. 일주일 뒤 그분이 건넨 첫마디는 “선생님, 저 혼자 병원에 다녀왔어요”였습니다.", 1),
            Question.new("학습자 간의 수준 차이를 수업에 어떻게 반영하시겠습니까?", limit)
                .write("같은 동네 지도를 두고 서로 다른 역할을 맡깁니다. 처음 배우는 사람은 지도를 보며 길을 묻고, 익숙한 사람은 공사 중인 길을 피해 가는 방법까지 설명합니다.", 2),
            Question.new("현지에서 기획하고 싶은 문화 활동을 소개해 주세요.", limit),
        )).pin(true)

    private fun tap(label: String) {
        rule.onNode((hasText(label) or hasContentDescription(label)) and hasClickAction()).performClick()
        rule.waitForIdle()
    }

    private fun open(p: Project = project) {
        rule.waitUntil(20_000) { app.desk.ready && app.art.ready }
        rule.waitUntil(5_000) { rule.onAllNodesWithText("구글 계정으로 연동").fetchSemanticsNodes().isNotEmpty() }
        tap("나중에")
        rule.runOnUiThread { app.desk.put(p) }
        rule.waitForIdle()
        tap("지원서")
        tap(p.name)
        rule.onNodeWithContentDescription("지원서 메뉴").assertExists()
    }

    private fun shot(name: String, root: SemanticsMatcher = isRoot()) {
        rule.waitForIdle()
        val file = File("build/screens/$name.png").apply { parentFile!!.mkdirs() }
        file.outputStream().use { rule.onNode(root).captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun `제목이 없는 문항은 질문 원문을 보여 주고 둘 다 없을 때만 번호를 쓴다`() {
        val question = Question.new("", limit, "정원에서 맡았던 일을 적어 주세요.")
        val blank = Question.new("", limit)
        val titled = Question.new("기획 경험", limit, "언제부터 기획했나요?")
        val p = project.withQuestions(listOf(question, blank, titled))
        open(p)
        rule.onNodeWithText(question.prompt).assertIsDisplayed()
        rule.onNodeWithText("1번 문항").assertDoesNotExist()
        rule.onNodeWithText("2번 문항").assertIsDisplayed()
        rule.onNodeWithText(titled.title).assertIsDisplayed()
        rule.onNodeWithText(titled.prompt).assertDoesNotExist()
        assertEquals(p.questions, app.desk.project(p.id)!!.questions)
    }

    @Test fun overview() {
        open()
        // 한 줄에 들어가는 문항은 그대로 두고 더 긴 문항만 줄을 바꾼다.
        val heights = project.questions.map { question ->
            val bounds = rule.onNodeWithText(question.title, useUnmergedTree = true).getUnclippedBoundsInRoot()
            (bounds.bottom - bounds.top).value
        }
        assertTrue(heights[0] in 1f..26f && heights[1] in 35f..50f && heights[2] in 1f..26f)
        rule.onNodeWithText(project.role).assertIsDisplayed()
        rule.onNodeWithText("고정", substring = true).assertDoesNotExist()
        rule.onNodeWithText("D-3").assertDoesNotExist()
        rule.onNodeWithText(shortDeadline(project.deadline)).assertDoesNotExist()
        shot("지원서-본문")
        tap("마감 보기")
        rule.onNodeWithText("D-3").assertIsDisplayed()
        rule.onNodeWithText(shortDeadline(project.deadline)).assertIsDisplayed()
    }

    @Test @Config(qualifiers = "w360dp-h640dp-notnight-xhdpi")
    fun `문항과 답변은 한글 음절 사이에서 줄을 바꾸고 원문과 빈 줄을 유지한다`() {
        val title = "학습자 간의 수준 차이를 수업에 어떻게 반영하시겠습니까?"
        val answer = "학생들의 수준 차이를 수업 내용에 적극적으로 반영하겠습니다.\n\n" +
            "시범 수업에서 활용한 자료의 이름은 LessonPlanner, 기록 번호는 20270119012345입니다."
        val question = Question.new(title, limit).write(answer, 1)
        open(project.withQuestions(listOf(question)))

        // 두 문장 모두 마지막 어절의 일부가 첫 줄에 들어가는 너비다.
        fun layout(text: String, word: String): TextLayoutResult {
            val results = mutableListOf<TextLayoutResult>()
            rule.onNodeWithText(text, useUnmergedTree = true)
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
            val result = results.single()
            assertEquals(text, result.layoutInput.text.text)
            val start = text.indexOf(word)
            assertTrue(result.getLineStart(1) in (start + 1) until (start + word.length))
            return result
        }
        layout(title, "반영하시겠습니까")
        val body = layout(answer, "반영하겠습니다")
        assertEquals(answer.indexOf('\n') + 1, body.getLineStart(2))
        assertEquals(answer.indexOf("시범"), body.getLineStart(3))
        for (token in listOf("LessonPlanner", "20270119012345")) {
            val start = answer.indexOf(token)
            assertEquals(body.getLineForOffset(start), body.getLineForOffset(start + token.lastIndex))
        }
        tap("답변 복사")
        val clipboard = app.getSystemService(android.content.ClipboardManager::class.java)
        assertEquals(answer, clipboard.primaryClip?.getItemAt(0)?.text.toString())
    }

    @Test fun `정각과 분 단위 마감을 구별하고 시간이 없으면 날짜만 적는다`() {
        assertEquals("12월 30일 (수) 13시", shortDeadline("2026-12-30T13:00"))
        assertEquals("12월 30일 (수) 13:30", shortDeadline("2026-12-30T13:30"))
        assertEquals("12월 30일 (수) 0시", shortDeadline("2026-12-30T00:00"))
        assertEquals("12월 30일 (수)", shortDeadline("2026-12-30"))
    }

    @Test fun `본문 복사와 편집은 독립적으로 동작하고 빈 문항도 제자리에서 열린다`() {
        open()
        val questions = project.questions
        rule.onAllNodesWithContentDescription("답변 복사")[0].performTouchInput { click() }
        rule.waitForIdle()
        val clipboard = app.getSystemService(android.content.ClipboardManager::class.java)
        assertEquals(questions.first().content, clipboard.primaryClip?.getItemAt(0)?.text.toString())
        val editor = rule.onNode(hasContentDescription("답변") and hasSetTextAction())
        editor.assertDoesNotExist()
        val targets = listOf(questions[0].content, questions[1].title, questions[2].title)
        targets.forEachIndexed { index, text ->
            // 병합된 행의 중앙 대신 실제 글자가 있는 곳을 누른다.
            val target = rule.onNodeWithText(text, useUnmergedTree = true).assertIsDisplayed()
            target.performTouchInput { click() }
            rule.mainClock.advanceTimeBy(500)
            editor.assertDoesNotExist()
            rule.onNodeWithContentDescription("지원서 메뉴").assertIsDisplayed()

            target.performTouchInput { advanceEventTime(500); doubleClick() }
            rule.waitForIdle()
            rule.onNodeWithText("${index + 1}번").assertIsDisplayed()
            val config = editor.fetchSemanticsNode().config
            assertEquals(questions[index].content, config[SemanticsProperties.InputText].text)
            assertEquals(questions[index].content, config[SemanticsProperties.EditableText].text)
            if (index < targets.lastIndex) {
                rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
                rule.waitForIdle()
            }
        }
    }

    @Test @Config(qualifiers = "w360dp-h640dp-night-xhdpi", fontScale = 1.3f)
    fun `큰 글씨에서도 긴 이름은 한 줄에 두고 마감이 없을 때 시계를 뺀다`() {
        val p = project.edit(name = "2027 상반기 다솜학당재단 해외 한국어 교원 공개 채용", deadline = "")
        open(p)
        rule.onNodeWithContentDescription("마감 보기").assertDoesNotExist()
        val title = rule.onNode(hasText(p.name) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading),
            useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue((title.bottom - title.top).value in 1f..36f)
        shot("지원서-본문-다크")
    }

    @Test fun `저장할 곳을 고르는 동안 화면이 다시 만들어져도 선택한 형식으로 답변을 내보낸다`() {
        open()
        rule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("파일로 내보내기"))
        tap("파일로 내보내기")
        tap("TXT")
        tap("저장")
        val request = shadowOf(rule.activity).nextStartedActivityForResult
        assertEquals(Intent.ACTION_CREATE_DOCUMENT, request.intent.action)
        assertEquals("text/plain", request.intent.type)
        rule.activityRule.scenario.recreate()
        rule.waitForIdle()
        rule.onNodeWithText("TXT").assertIsSelected()
        val file = Uri.parse("content://test/answer.txt")
        val output = ByteArrayOutputStream()
        shadowOf(app.contentResolver).registerOutputStreamSupplier(file) { output }
        rule.runOnUiThread {
            rule.activity.activityResultRegistry.dispatchResult(request.requestCode, Activity.RESULT_OK, Intent().setData(file))
        }
        rule.waitUntil(5_000) { rule.onAllNodes(isDialog()).fetchSemanticsNodes().isEmpty() }
        val text = output.toString("UTF-8")
        assertTrue(text.startsWith(project.name))
        for (q in project.questions) {
            assertTrue(q.title in text)
            if (!q.isEmpty) assertTrue(q.content in text)
        }
    }

    @Test fun `본문 맨 아래에서 파일을 내보낼 때 PDF가 기본이고 TXT로 바꿀 수 있다`() {
        open()
        rule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("파일로 내보내기"))
        tap("파일로 내보내기")
        rule.onNodeWithText("PDF").assertIsSelected()
        tap("TXT")
        rule.onNodeWithText("TXT").assertIsSelected()
        shot("지원서-파일로 내보내기", isDialog())
        tap("취소")
        rule.onNode(isDialog()).assertDoesNotExist()
    }
}
