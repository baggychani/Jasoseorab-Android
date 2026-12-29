package io.github.baggychani.jasoseorab

import android.graphics.Bitmap
import android.graphics.Insets
import android.view.WindowInsets
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import io.github.baggychani.jasoseorab.core.LimitUnit
import io.github.baggychani.jasoseorab.core.Store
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
@Config(sdk = [35], qualifiers = "w360dp-h700dp-notnight-xhdpi")
class NewApplicationTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = rule.activity.application as JasoseorabApp
    private val units = listOf("바이트", "공백 포함 글자 수", "공백 제외 글자 수", "제한 없음")

    private val backToUnits = "분량 기준으로 돌아가기"
    private val encodings = listOf("한글 3바이트", "한글 2바이트")

    private fun button(label: String) = rule.onNode((hasText(label) or hasContentDescription(label)) and hasClickAction())
    private fun unitButton(label: String) = rule.onNode(hasContentDescription(label) and hasClickAction())
    private fun field(label: String) = rule.onNode(hasContentDescription(label) and hasSetTextAction())
    private fun tap(label: String) { button(label).performClick(); rule.waitForIdle() }

    @Before fun open() {
        rule.waitUntil(20_000) { app.desk.ready && app.art.ready }
        rule.waitUntil(5_000) { rule.onAllNodesWithText("구글 계정으로 연동").fetchSemanticsNodes().isNotEmpty() }
        tap("나중에")
        tap("새 지원서 쓰기")
    }

    private fun fill(text: String = "1. 지원 동기\n2. 함께 만든 독서 모임을 소개해 주세요. (500자 이내)") {
        field("어디에 지원하나요?").performTextInput("느티나무재단")
        field("예) 콘텐츠 기획").performTextInput("독서 프로그램 기획")
        field("문항").performTextInput(text)
    }

    private fun savedProjects() = run {
        rule.waitForIdle()
        app.desk.saveNow()
        Store(File(app.filesDir, "data")).load().projects
    }

    private fun shot(name: String) {
        rule.waitForIdle()
        val file = File("build/screens/새 지원서-$name.png").apply { parentFile!!.mkdirs() }
        file.outputStream().use {
            rule.onAllNodes(isRoot()).onLast().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    private fun checkUnit(selected: String) {
        val bounds = units.map { label ->
            val node = unitButton(label).assertIsDisplayed()
            if (label == selected) node.assertIsSelected() else node.assertIsNotSelected()
            node.fetchSemanticsNode().boundsInRoot
        }
        assertTrue(bounds.zipWithNext().all { (a, b) -> a.right <= b.left && a.center.y == b.center.y })
        if (selected == "제한 없음") field("최대 분량").assertDoesNotExist()
        else field("최대 분량").assertIsDisplayed()
        encodings.forEach { button(it).assertDoesNotExist() }
        unitButton(backToUnits).assertDoesNotExist()
    }

    private fun keyboard(open: Boolean) {
        rule.runOnIdle {
            val window = rule.activity.window.decorView
            val ime = WindowInsets.Type.ime()
            window.dispatchApplyWindowInsets(WindowInsets.Builder(window.rootWindowInsets)
                .setInsets(ime, Insets.of(0, 0, 0, if (open) 520 else 0))
                .setVisible(ime, open).build())
        }
        rule.waitForIdle()
    }

    private fun checkTyping() {
        rule.onNodeWithText("새 지원서").assertIsDisplayed()
        rule.onNodeWithText("분량 기준").assertDoesNotExist()
        units.forEach { unitButton(it).assertDoesNotExist() }
        encodings.forEach { button(it).assertDoesNotExist() }
        unitButton(backToUnits).assertDoesNotExist()
        button("취소").assertDoesNotExist()
        button("저장").assertDoesNotExist()
    }

    @Test fun `문항을 쓰는 동안 하단을 비우고 키보드를 닫으면 바이트 선택이 돌아온다`() {
        unitButton("바이트").performClick()
        tap("한글 2바이트")
        field("문항").performTextInput("지역 행사")
        field("문항").assertIsFocused()
        keyboard(true)
        checkTyping()
        field("최대 분량").assertDoesNotExist()
        field("문항").performTextInput(" 기획")
        keyboard(false)
        button("한글 2바이트").assertIsSelected()
        assertEquals("지역 행사 기획", field("문항").fetchSemanticsNode().config[SemanticsProperties.InputText].text)
        button("취소").assertIsDisplayed()
        button("저장").assertIsDisplayed()
    }

    @Test fun `숫자 키보드가 열리면 입력 중인 최대 분량만 제목 옆에 남는다`() {
        // 종이를 펼친 뒤 첫 입력칸으로 옮기는 포커스를 기다린다.
        rule.mainClock.advanceTimeUntil(2_000) {
            field("어디에 지원하나요?").fetchSemanticsNode().config[SemanticsProperties.Focused]
        }
        val number = field("최대 분량")
        number.performSemanticsAction(SemanticsActions.RequestFocus)
        number.assertIsFocused()
        keyboard(true)
        checkTyping()
        number.assertIsFocused().performTextReplacement("1700")
        val title = rule.onNodeWithText("새 지원서").fetchSemanticsNode().boundsInRoot
        val editing = number.fetchSemanticsNode().boundsInRoot
        assertTrue(editing.left > title.left && editing.center.y in title.top..title.bottom)
        keyboard(false)
        number.assertTextEquals("1700")
        assertTrue(number.fetchSemanticsNode().boundsInRoot.top > title.bottom)
        checkUnit("공백 포함 글자 수")
    }

    private fun checkEncoding(selected: String, centerY: Float) {
        units.forEach { unitButton(it).assertDoesNotExist() }
        field("최대 분량").assertIsDisplayed()
        val options = encodings.map { label ->
            val node = button(label).assertIsDisplayed()
            if (label == selected) node.assertIsSelected() else node.assertIsNotSelected()
            node
        }
        val row = (options + unitButton(backToUnits)).map {
            it.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        }.sortedBy { it.left }
        row.forEach { assertEquals(centerY, it.center.y, 1f) }
        assertTrue(row.zipWithNext().all { (a, b) -> a.right <= b.left })
    }

    private fun chooseTwoBytes(selectionShot: String? = null, returnShot: String? = null, defaultShot: String? = null): Float {
        val centerY = unitButton("바이트").assertIsDisplayed().fetchSemanticsNode().boundsInRoot.center.y
        unitButton("바이트").performClick()
        checkEncoding("한글 3바이트", centerY)
        defaultShot?.let { shot(it) }
        tap("한글 2바이트")
        checkEncoding("한글 2바이트", centerY)
        selectionShot?.let { shot(it) }
        tap(backToUnits)
        checkUnit("바이트")
        returnShot?.let { shot(it) }
        return centerY
    }

    private fun compareUnits(prefix: String, maximum: String) {
        checkUnit("공백 포함 글자 수")
        shot(if (prefix.isEmpty()) "공백 포함" else "처음")
        for (label in listOf("공백 제외 글자 수", "제한 없음")) {
            unitButton(label).performClick()
            checkUnit(label)
            shot(prefix + label.removeSuffix(" 글자 수"))
        }
        unitButton("공백 포함 글자 수").performClick()
        field("최대 분량").assertTextEquals(maximum)
        val centerY = chooseTwoBytes(prefix + "2바이트", prefix + "바이트-복귀", prefix + "바이트")
        unitButton("바이트").performClick()
        checkEncoding("한글 2바이트", centerY)
        tap("한글 3바이트")
        checkEncoding("한글 3바이트", centerY)
        tap(backToUnits)
        unitButton("공백 포함 글자 수").performClick()
        field("최대 분량").assertTextEquals(maximum)
    }

    @Test fun `마감과 직무 줄의 높이가 같다`() {
        val centers = listOf("회사 · 기관", "직무", "마감").map {
            rule.onNodeWithText(it).assertIsDisplayed().fetchSemanticsNode().boundsInRoot.center.y
        }
        assertEquals(centers[1] - centers[0], centers[2] - centers[1], 1f)
        button("마감 날짜").assertIsDisplayed()
    }

    @Test fun `같은 지원서에서 네 기준을 바꾼 뒤 취소하면 저장되지 않는다`() {
        button("저장").assertIsNotEnabled()
        compareUnits("처음-", "700")
        fill()
        field("최대 분량").performTextReplacement("1500")
        compareUnits("", "1500")
        tap("취소")
        field("어디에 지원하나요?").assertDoesNotExist()
        assertTrue(savedProjects().isEmpty())
    }

    @Test fun `열두 문항을 끝까지 내려도 분량과 저장 위치가 같고 문항별 기준이 우선한다`() {
        val last = "독서 모임에서 맡았던 역할과 기억에 남는 장면을 구체적으로 적어 주세요."
        val titles = listOf(
            "지원 동기를 적어 주세요.", "소개하고 싶은 동네 책방이 있나요?",
            "고전 읽기 모임을 기획해 주세요.", "함께 일하며 의견을 조율한 경험을 소개해 주세요.",
            "책을 고르는 기준은 무엇인가요?", "낯선 분야의 책을 읽은 경험을 적어 주세요.",
            "주민과 함께 만든 활동을 소개해 주세요.", "참여자가 적으면 어떤 방법을 시도할 건가요?",
            "토론 중 어려움을 해결한 경험을 적어 주세요.", "동네 작가를 초청한다면 누구를 부르고 싶나요?",
            "처음 온 독자를 위해 어떤 자리를 마련하시겠어요?", last,
        )
        fill(titles.mapIndexed { i, title -> "${i + 1}. $title" }.joinToString("\n") + "\n최대 620자")
        field("최대 분량").performTextReplacement("1500")
        chooseTwoBytes()
        field("어디에 지원하나요?").performScrollTo().assertIsDisplayed()
        fun controls() = (units.map { unitButton(it) } + field("최대 분량") +
            listOf("취소", "저장").map { button(it) })
            .map { it.assertIsDisplayed().fetchSemanticsNode().boundsInRoot }
        val before = controls()
        val end = rule.onNodeWithText(last)
        end.assertIsNotDisplayed()
        shot("여러 문항-위")
        end.performScrollTo().assertIsDisplayed()
        assertEquals(before, controls())
        assertTrue(end.fetchSemanticsNode().boundsInRoot.bottom <= before.minOf { it.top })
        shot("여러 문항")
        tap("저장")
        val project = savedProjects().single()
        assertEquals(titles, project.questions.map { it.title })
        val limits = project.questions.map { project.limitOf(it) }
        assertTrue(limits.dropLast(1).all { it.unit == LimitUnit.Bytes && it.max == 1500 && it.enc == "euckr" })
        assertEquals(LimitUnit.Chars, limits.last().unit)
        assertEquals(620, limits.last().max)
    }

    @Test @Config(qualifiers = "w320dp-h568dp-night-xhdpi", fontScale = 1.3f)
    fun `작은 핸드폰의 다크 모드에서 큰 글씨로 분량을 확인하고 공백 제외로 저장한다`() {
        fill()
        field("최대 분량").performTextReplacement("1500")
        chooseTwoBytes("작은 화면-다크", "작은 화면-다크-복귀", "작은 화면-다크-3바이트")
        unitButton("공백 제외 글자 수").performClick()
        checkUnit("공백 제외 글자 수")
        tap("저장")
        val project = savedProjects().single()
        assertEquals(LimitUnit.CharsNoSpace, project.defaultLimit.unit)
        assertEquals(1500, project.defaultLimit.max)
    }

    @Test fun `최대 분량은 여섯 자리까지 입력되고 바이트 선택과 복귀를 거쳐 그대로 저장된다`() {
        fill()
        val maximum = field("최대 분량")
        maximum.performTextReplacement("123456")
        maximum.assertTextEquals("123456")
        maximum.performTextInput("7")
        maximum.assertTextEquals("123456")
        maximum.performTextReplacement("1a")
        maximum.assertTextEquals("123456")
        chooseTwoBytes()
        maximum.assertTextEquals("123456")
        tap("저장")
        val limit = savedProjects().single().defaultLimit
        assertEquals(LimitUnit.Bytes, limit.unit)
        assertEquals("euckr", limit.enc)
        assertEquals(123456, limit.max)
    }

    @Test fun `시스템이 화면을 다시 만들면 새 지원서 작성 중인 원문과 분량이 돌아온다`() {
        val draft = "1. 첫 모임을 소개해 주세요. (500자 이내)"
        fill(draft)
        field("최대 분량").performTextReplacement("900")
        chooseTwoBytes()
        rule.activityRule.scenario.recreate()
        rule.waitForIdle()
        field("문항").assertTextEquals(draft)
        field("어디에 지원하나요?").assertTextEquals("느티나무재단")
        field("예) 콘텐츠 기획").assertTextEquals("독서 프로그램 기획")
        field("최대 분량").assertTextEquals("900")
        checkUnit("바이트")
        unitButton("바이트").performClick()
        button("한글 2바이트").assertIsSelected()
        assertTrue(savedProjects().isEmpty())
        tap("취소")
        rule.activityRule.scenario.recreate()
        rule.waitForIdle()
        field("문항").assertDoesNotExist()
        tap("새 지원서 쓰기")
        for (label in listOf("어디에 지원하나요?", "예) 콘텐츠 기획", "문항")) {
            assertEquals("", field(label).fetchSemanticsNode().config[SemanticsProperties.InputText].text)
        }
        field("최대 분량").assertTextEquals("700")
        checkUnit("공백 포함 글자 수")
        assertTrue(savedProjects().isEmpty())
    }

    @Test fun `시스템이 화면을 다시 만들면 추가하던 문항이 돌아오고 저장 전에는 지원서를 바꾸지 않는다`() {
        fill("지원 동기")
        tap("저장")
        val before = savedProjects()
        tap("+ 문항 추가")
        val draft = "활동 계획 (600자 이내)"
        field("문항").performTextInput(draft)
        rule.activityRule.scenario.recreate()
        rule.waitForIdle()
        field("문항").assertTextEquals(draft)
        assertEquals(before, savedProjects())
        tap("추가")
        assertEquals(listOf("지원 동기", "활동 계획"), savedProjects().single().questions.map { it.title })
    }

    @Test fun `기존 지원서에 문항을 추가해도 미리보기와 저장한 제목에서 분량을 분리한다`() {
        fill("1. 처음 쓴 문항 (3가지)")
        tap("저장")
        val first = savedProjects().single().questions.single()
        tap("+ 문항 추가")
        val source = "1. 지원 동기 (500자 이내)\n2. 활동 계획 [300~700자]\n3. 입사 후 포부 (200자 이상)"
        field("문항").performTextInput(source)
        shot("문항 추가")
        assertEquals(source, field("문항").fetchSemanticsNode().config[SemanticsProperties.InputText].text)
        for (label in listOf("지원 동기", "500자", "활동 계획", "300~700자", "입사 후 포부", "200자 이상")) {
            rule.onNodeWithText(label).assertIsDisplayed()
        }
        tap("3개 추가")
        val project = savedProjects().single()
        assertEquals(first, project.questions.first())
        assertEquals(listOf("지원 동기", "활동 계획", "입사 후 포부"), project.questions.drop(1).map { it.title })
        assertEquals(listOf(0 to 500, 300 to 700, 200 to 0), project.questions.drop(1).map {
            with(project.limitOf(it)) { min to max }
        })
    }

    @Test fun `최소와 범위도 문항 옆에서 빠짐없이 읽을 수 있다`() {
        fill("1. 지원 동기 (500자 이상)\n2. 입사 후 포부 [300~500자]")
        for (label in listOf("지원 동기", "500자 이상", "입사 후 포부", "300~500자")) {
            rule.onNodeWithText(label).assertIsDisplayed()
        }
        shot("문항별 분량")
    }

    @Test fun `제한 없음을 저장해도 문항에 명시된 글자 수는 유지된다`() {
        val title = "함께 만든 독서 모임을 소개해 주세요. (본인 역할 포함)"
        val original = "1. 지원 동기\n2. $title (500자 이내)"
        fill(original)
        unitButton("제한 없음").performClick()
        assertEquals(original, field("문항").fetchSemanticsNode().config[SemanticsProperties.InputText].text)
        rule.onNodeWithText(title).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("$title (500자 이내)").assertDoesNotExist()
        rule.onNodeWithText("500자").assertIsDisplayed()
        tap("저장")
        val project = savedProjects().single()
        assertEquals(LimitUnit.None, project.defaultLimit.unit)
        assertEquals(0, project.defaultLimit.max)
        assertEquals(LimitUnit.None, project.limitOf(project.questions.first()).unit)
        assertEquals(listOf("지원 동기", title), project.questions.map { it.title })
        val second = project.limitOf(project.questions[1])
        assertEquals(LimitUnit.Chars, second.unit)
        assertEquals(500, second.max)
    }
}
