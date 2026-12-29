package io.github.baggychani.jasoseorab

import android.graphics.Bitmap
import android.graphics.Insets
import android.view.WindowInsets
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import io.github.baggychani.jasoseorab.core.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h740dp-notnight-xhdpi")
class EditLimitTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = rule.activity.application as JasoseorabApp
    private val initial = Limit(LimitUnit.Chars, max = 700, nl = 2)
    private val first = Question.new("기획을 맡은 경험", initial,
        "직접 기획하고 진행한 활동과 그 과정에서 맡은 역할을 구체적으로 소개해 주세요.").write("마을 책방에서 작은 전시회를 열었습니다.", 1)
    private val other = Question.new("지원 동기", initial.copy(max = 500)).write("책과 사람을 잇고 싶습니다.", 2)
    private val project = Project.new("다정문고", "독서 문화 기획", "", initial, listOf(first, other))
    private val units = listOf("바이트", "공백 포함 글자 수", "공백 제외 글자 수", "제한 없음")
    private val options = listOf("한글 3바이트", "한글 2바이트", "분량 기준으로 돌아가기")

    @Before fun start() {
        rule.waitUntil(20_000) { app.desk.ready && app.art.ready }
        rule.waitUntil(5_000) { rule.onAllNodesWithText("구글 계정으로 연동").fetchSemanticsNodes().isNotEmpty() }
        tap("나중에")
    }

    private fun button(label: String) = rule.onNode((hasText(label) or hasContentDescription(label)) and hasClickAction())
    private fun field(label: String) = rule.onNode(hasContentDescription(label) and hasSetTextAction())
    private fun tap(label: String) { button(label).performClick(); rule.waitForIdle() }
    private fun back() {
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
    }
    private fun stored(): Project {
        rule.waitForIdle()
        rule.runOnUiThread { app.desk.saveNow() }
        return Store(File(app.filesDir, "data")).load().projects.single()
    }
    private fun shot(label: String) {
        rule.waitForIdle()
        val roots = rule.onAllNodes(isRoot())
        val main = roots.fetchSemanticsNodes().indices.maxBy { roots[it].fetchSemanticsNode().size.height }
        val file = File("build/screens/기준-$label.png").apply { parentFile!!.mkdirs() }
        file.outputStream().use { roots[main].captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    private fun open(info: Boolean, p: Project = project) {
        rule.runOnUiThread { app.desk.put(p) }
        rule.waitForIdle()
        tap("지원서")
        if (p.isArchived) tap("보관함 1")
        tap(p.name)
        if (info) {
            tap("지원서 메뉴")
            tap("정보 고치기")
        } else {
            rule.onNode(hasText(p.questions.first().title) and hasClickAction()).performTouchInput { doubleClick() }
            rule.waitForIdle()
            tap("답변 메뉴")
            tap("문항 고치기")
        }
    }
    private fun row(labels: List<String>, selected: String): Float {
        val bounds = labels.map { button(it).assertIsDisplayed().fetchSemanticsNode().boundsInRoot }
        assertTrue(bounds.zipWithNext().all { (a, b) -> a.right <= b.left && kotlin.math.abs(a.center.y - b.center.y) < 1f })
        button(selected).assertIsSelected()
        return bounds.first().center.y
    }
    private fun keyboard(shown: Boolean) {
        rule.runOnIdle {
            val window = rule.activity.window.decorView
            val ime = WindowInsets.Type.ime()
            window.dispatchApplyWindowInsets(WindowInsets.Builder(window.rootWindowInsets)
                .setInsets(ime, Insets.of(0, 0, 0, if (shown) 500 else 0))
                .setVisible(ime, shown).build())
        }
        rule.waitForIdle()
    }

    private fun checkForm(info: Boolean, name: String) {
        open(info)
        shot(name)
        button("저장").assertDoesNotExist()
        button("취소").assertDoesNotExist()
        val y = row(units, units[1])
        tap(units[0])
        units.forEach { button(it).assertDoesNotExist() }
        assertEquals(y, row(options, options[0]), 1f)
        tap(options[1])
        shot("$name-바이트")
        tap(options[2])
        row(units, units[0])
        field("최대 분량").performTextReplacement("1500")
        val bytes = initial.copy(unit = LimitUnit.Bytes, max = 1500, enc = "euckr")
        fun check(expected: Limit) {
            val p = stored()
            assertEquals(if (info) expected else initial, p.defaultLimit)
            assertEquals(if (info) initial else expected, p.limitOf(p.questions.first()))
            assertEquals(first.content, p.questions.first().content)
            assertEquals(other, p.questions[1])
        }
        check(bytes)
        tap(units[3])
        field("최대 분량").assertDoesNotExist()
        check(bytes.copy(unit = LimitUnit.None, max = 0))
        tap(units[2])
        field("최대 분량").assertTextEquals("1500")
        check(bytes.copy(unit = LimitUnit.CharsNoSpace))
        tap(units[0])
        back()
        row(units, units[0])
        back()
        check(bytes)
    }

    @Test fun question() = checkForm(false, "문항")
    @Test fun projectInfo() = checkForm(true, "정보")

    private fun checkLines(vararg labels: String) {
        val centers = labels.map {
            rule.onNodeWithText(it, useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode().boundsInRoot.center.y
        }
        val gaps = centers.zipWithNext { a, b -> b - a }
        gaps.forEach { assertEquals(gaps.first(), it, 1f) }
    }

    private fun checkStatus(current: ProjectStatus) {
        button("진행 상태").assertIsDisplayed().assert(hasText(current.label))
        ProjectStatus.entries.filterNot { it == current }.forEach { button(it.label).assertDoesNotExist() }
    }

    private fun openStatus(current: ProjectStatus) {
        checkStatus(current)
        val width = field("https://").fetchSemanticsNode().boundsInRoot.width
        tap("진행 상태")
        val rows = ProjectStatus.entries.map { status ->
            val option = rule.onNode(hasText(status.label) and isSelectable()).assertIsDisplayed()
            if (status == current) option.assertIsSelected() else option.assertIsNotSelected()
            option.fetchSemanticsNode().boundsInRoot
        }
        assertTrue(rows.zipWithNext().all { (a, b) -> a.bottom <= b.top })
        assertEquals(width, rows.first().width, 2f)
    }

    @Test fun `지원 정보는 줄 높이가 같고 진행 상태를 고르면 목록이 접힌다`() {
        open(true)
        checkLines("회사 · 기관", "직무", "마감", "공고 주소", "진행 상태")
        var current = ProjectStatus.Writing
        for (next in ProjectStatus.entries) {
            openStatus(current)
            rule.onNode(hasText(next.label) and isSelectable()).performClick()
            rule.waitForIdle()
            checkStatus(next)
            assertEquals(next, stored().status)
            current = next
        }
        assertEquals(project.questions, stored().questions)
    }

    @Test @Config(qualifiers = "w320dp-h568dp-night-xhdpi", fontScale = 1.3f)
    fun `마감 날짜와 시간을 함께 표시해도 직무 줄과 간격이 같다`() {
        val day = java.time.LocalDate.of(java.time.LocalDate.now().year + 1, 12, 30)
        open(true, project.edit(deadline = "${day}T13:30"))
        checkLines("회사 · 기관", "직무", "마감")
        val date = button("마감 날짜").assert(hasText("12월 30일 (", substring = true)).fetchSemanticsNode().boundsInRoot
        val time = button("마감 시간").assert(hasText("13:30")).fetchSemanticsNode().boundsInRoot
        assertTrue(date.right < time.left)
        assertEquals(date.center.y, time.center.y, 1f)
        val reminder = rule.onNodeWithText("3일 전 · 하루 전 · 당일 아침").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue(reminder.top > date.bottom && reminder.height < date.height)
        shot("정보-날짜")
    }

    @Test fun `작성 중인 지원서만 남은 알림과 전체 알림 버튼을 보여 준다`() {
        val end = java.time.LocalDate.now().plusDays(7)
        open(true, project.edit(deadline = "${end}T07:00"))
        val schedule = "3일 전 · 하루 전"
        rule.onNodeWithText(schedule).assertIsDisplayed()
        rule.onNodeWithText("당일 아침", substring = true).assertDoesNotExist()
        tap("전체 알림 끄기")
        rule.onNodeWithText("모든 마감 알림 꺼짐").assertIsDisplayed()
        tap("전체 알림 켜기")
        for (status in listOf("제출 완료", "서류 합격", "불합격", "보류")) {
            tap("진행 상태")
            tap(status)
            rule.onNodeWithText(schedule).assertDoesNotExist()
            button("전체 알림 끄기").assertDoesNotExist()
        }
        tap("진행 상태")
        tap("작성 중")
        rule.onNodeWithText(schedule).assertIsDisplayed()
        button("전체 알림 끄기").assertIsDisplayed()
    }

    @Test @Config(qualifiers = "w320dp-h568dp-night-xhdpi", fontScale = 1.3f)
    fun `최소만 있는 질문에서도 하한을 표시하고 상한을 따로 적을 수 있다`() {
        val minimum = initial.copy(min = 500, max = 0)
        open(false, project.replace(first.edit(limit = minimum)))
        rule.onNodeWithText("최소 500자").assertIsDisplayed()
        rule.onNodeWithText("없음", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithText("자").assertDoesNotExist()
        field("최대 분량").performTextReplacement("800")
        rule.onNodeWithText("최소 500자").assertIsDisplayed()
        rule.onNodeWithText("자").assertIsDisplayed()
        assertEquals(minimum.copy(max = 800), stored().questions.first().let { project.limitOf(it) })
        back()
        rule.onNodeWithText(minimum.copy(max = 800).progress(first.content)).assertIsDisplayed()
    }

    @Test fun `최대 분량을 한 자리씩 바꿀 때 기존 최소 분량과 줄바꿈 기준을 지킨다`() {
        val range = initial.copy(min = 300, max = 500)
        open(false, project.replace(first.edit(limit = range)))
        val max = field("최대 분량")
        for (digits in listOf("", "7", "70", "700")) {
            max.performTextReplacement(digits)
            rule.waitForIdle()
        }
        val saved = stored()
        assertEquals(range.copy(max = 700), saved.limitOf(saved.questions.first()))
        tap("제한 없음")
        val none = stored()
        assertEquals(Limit(LimitUnit.None, min = 0, max = 0, nl = 2), none.limitOf(none.questions.first()))
        tap(units[1])
        assertEquals(saved.json - "updatedAt", stored().json - "updatedAt")
    }

    @Test @Config(qualifiers = "w320dp-h568dp-notnight-xhdpi", fontScale = 1.3f)
    fun `긴 질문을 스크롤해도 분량 위치가 고정되고 글자와 숫자 키보드를 구분한다`() {
        val long = first.edit(prompt = first.prompt.repeat(15))
        open(false, project.replace(long))
        val y = row(units, units[1])
        val prompt = field("공고에 적힌 질문")
        prompt.performTouchInput { swipeUp() }
        rule.waitForIdle()
        assertEquals(y, row(units, units[1]), 1f)
        shot("문항-긴 질문")
        prompt.performSemanticsAction(SemanticsActions.RequestFocus)
        keyboard(true)
        prompt.assertIsFocused()
        field("최대 분량").assertDoesNotExist()
        button("이 문항 삭제").assertDoesNotExist()
        units.forEach { button(it).assertDoesNotExist() }
        shot("문항-자판")
        keyboard(false)
        checkNumber("문항 고치기")
        val saved = stored()
        assertEquals(long.prompt, saved.questions.first().prompt)
        assertEquals(123456, saved.limitOf(saved.questions.first()).max)
    }

    @Test @Config(qualifiers = "w320dp-h568dp-night-xhdpi", fontScale = 1.3f)
    fun `보관 중인 지원 정보에서 숫자를 입력할 때 제목과 겹치지 않는다`() {
        open(true, project.archive(1))
        rule.onNodeWithText("보관 중").assertIsDisplayed()
        field("https://").performSemanticsAction(SemanticsActions.RequestFocus)
        keyboard(true)
        field("최대 분량").assertDoesNotExist()
        units.forEach { button(it).assertDoesNotExist() }
        keyboard(false)
        shot("정보-다크")
        checkLines("회사 · 기관", "직무", "마감", "공고 주소", "진행 상태")
        openStatus(ProjectStatus.Writing)
        tap("제출 완료")
        checkStatus(ProjectStatus.Submitted)
        assertEquals(ProjectStatus.Submitted, stored().status)
        checkNumber("지원 정보")
        assertEquals(ProjectStatus.Submitted, stored().status)
        rule.onNodeWithText("보관 중").assertIsDisplayed()
        assertEquals(123456, stored().defaultLimit.max)
        assertEquals(project.questions, stored().questions)
    }

    private fun checkNumber(title: String) {
        tap("바이트")
        tap(options[1])
        val max = field("최대 분량")
        max.performSemanticsAction(SemanticsActions.RequestFocus)
        keyboard(true)
        rule.onNodeWithText("분량 기준").assertDoesNotExist()
        (units + options).forEach { button(it).assertDoesNotExist() }
        max.assertIsFocused().performTextReplacement("123456")
        max.performTextInput("7")
        max.assertTextEquals("123456")
        val header = rule.onNodeWithText(title).fetchSemanticsNode().boundsInRoot
        val number = max.fetchSemanticsNode().boundsInRoot
        assertTrue(header.right <= number.left && number.center.y in header.top..header.bottom)
        shot("$title-숫자")
        keyboard(false)
        row(options, options[1])
        tap(options[2])
        row(units, units[0])
        max.assertTextEquals("123456")
    }
}
