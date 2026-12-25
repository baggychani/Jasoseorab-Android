package io.github.baggychani.jasoseorab

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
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
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import io.github.baggychani.jasoseorab.core.Shelf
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

/** 실제 앱을 켜고 손으로 하듯 눌러 본다. 저장은 화면이 아니라 파일을 다시 읽어 확인한다. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xhdpi")
class ScreenTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private val app get() = rule.activity.application as JasoseorabApp
    private fun saved(): Shelf { rule.waitForIdle(); app.desk.saveNow(); return Store(File(app.filesDir, "data")).load() }

    @Before fun open() { rule.waitUntil(20_000) { app.desk.ready && app.art.ready }; rule.waitForIdle() }

    private fun tap(text: String): SemanticsNodeInteraction = rule.onNode(hasText(text) and hasClickAction()).also { it.performClick(); rule.waitForIdle() }
    private fun field(label: String) = rule.onNode(hasContentDescription(label) and hasSetTextAction())
    private fun shot(name: String) {
        rule.waitForIdle()
        val file = File("build/screens/$name.png").apply { parentFile!!.mkdirs() }
        file.outputStream().use { rule.onAllNodes(isRoot()).onLast().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun `지원서를 새로 만들고 답변을 써서 저장한다`() {
        shot("01-빈 서랍장")
        tap("지원서")
        shot("02-빈 지원서 서랍")
        tap("새 지원서 쓰기")
        field("어디에 지원하나요?").performTextInput("구름빵집")
        field("예) 콘텐츠 기획").performTextInput("제빵")
        field("문항").performTextInput("1. 지원 동기 (700자 이내)\n2. 가장 많이 태운 빵\n최대 500자")
        shot("03-새 지원서")
        tap("서랍에 넣기")
        shot("04-지원서")
        rule.onAllNodesWithText("쓰기")[0].performClick()
        field("답변").performTextInput("구름을 빵으로 굽고 싶습니다.")
        shot("05-답변 쓰기")
        val p = saved().projects.single()
        assertEquals("구름빵집", p.name)
        assertEquals(listOf(700, 500), p.questions.map { p.limitOf(it).max })
        assertEquals("구름을 빵으로 굽고 싶습니다.", p.questions[0].content)

        // 다 지웠다가 지난 글에서 되살린다.
        field("답변").performTextReplacement("")
        saved()
        rule.onNodeWithText("지난 글").performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithText("구름을 빵으로 굽고 싶습니다.").fetchSemanticsNodes().isNotEmpty() }
        rule.onAllNodesWithText("구름을 빵으로 굽고 싶습니다.").onLast().performClick()
        shot("06-지난 글")
        tap("이 글로 바꾸기")
        assertEquals("구름을 빵으로 굽고 싶습니다.", saved().projects.single().questions[0].content)
    }

    @Test fun `소재를 적고 버리고 되돌린다`() {
        tap("소재 창고")
        tap("떠오른 소재 바로 적기")
        field("소재 글").performTextInput("식빵 백 번 굽기\n아흔아홉 번 태웠다.")
        shot("07-소재 적기")
        tap("서랍에 넣기")
        shot("08-소재 창고")
        assertEquals("식빵 백 번 굽기", saved().materials.single().name)
        rule.onNodeWithText("식빵 백 번 굽기").performClick()
        shot("09-소재 고치기")
        tap("버리기")
        rule.waitUntil(5_000) { app.desk.shelf.trash.isNotEmpty() }
        assertTrue(saved().materials.isEmpty())
        tap("되돌리기")
        rule.waitUntil(5_000) { app.desk.shelf.materials.isNotEmpty() }
        assertEquals("식빵 백 번 굽기", saved().materials.single().name)
        // 아무것도 쓰지 않은 종이는 남지 않는다.
        tap("떠오른 소재 바로 적기"); tap("그만두기")
        assertEquals(1, saved().materials.size)
    }

    @Test fun `스펙을 적는다`() {
        tap("자격·스펙")
        tap("새 스펙 적기")
        shot("10-스펙 고르기")
        rule.onNodeWithText("어학").performClick()
        field("시험명").performTextInput("고양이어 능력시험")
        field("점수 · 등급").performTextInput("3급")
        shot("11-스펙")
        tap("도로 넣기")
        shot("12-스펙 서랍")
        val s = saved().specs.single()
        assertEquals("고양이어 능력시험", s.name)
        assertEquals("3급", s.headline)
    }

    private fun tour(prefix: String) {
        rule.runOnUiThread { app.desk.addSamples() }
        saved()
        shot("$prefix-1-서랍장")
        tap("지원서")
        shot("$prefix-2-지원서 서랍")
        // 지원서 종이는 아래 종이에 가려져 있어 이름이 보이는 윗부분을 누른다.
        rule.onNode(hasText("달팽이문고") and hasClickAction()).performTouchInput { click(Offset(80f, 60f)) }
        shot("$prefix-3-지원서")
        rule.onAllNodesWithText("고치기")[0].performClick()
        shot("$prefix-4-답변")
        rule.onNodeWithText("문항 고치기").performClick()
        shot("$prefix-5-문항")
        repeat(3) { rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle() }
        tap("밀어 넣기")
        tap("소재 창고"); shot("$prefix-6-소재 창고"); tap("밀어 넣기")
        tap("자격·스펙"); shot("$prefix-7-스펙"); tap("밀어 넣기")
        rule.onNodeWithText("답변과 소재 찾기").performClick()
        field("기억나는 말을 적어 보세요").performTextInput("질문")
        shot("$prefix-8-찾기")
    }

    @Test fun `예시를 둘러본다`() {
        tour("밝게")
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed(); app.desk.clearSamples() }
        rule.waitUntil(5_000) { !app.desk.hasSamples }
        assertEquals(Shelf(), saved())
    }

    @Test @Config(qualifiers = "w411dp-h891dp-night-xhdpi") fun `어두운 화면`() = tour("어둡게")
    @Test @Config(qualifiers = "w360dp-h640dp-xhdpi", fontScale = 1.3f) fun `작은 핸드폰과 큰 글씨`() = tour("작게")

    @Test @Config(qualifiers = "w360dp-h640dp-xhdpi", fontScale = 1.3f) fun `가져오기와 백업을 펼친다`() {
        tap("지원서"); tap("PC에서 쓴 글 가져오기")
        shot("14-가져오기와 백업")
    }

    @Test fun `서랍을 손으로 당겨 연다`() {
        rule.onNodeWithText("지원서").performTouchInput { down(center); repeat(12) { moveBy(Offset(0f, 30f)); advanceEventTime(16) } }
        shot("13-반쯤 당긴 서랍")
        rule.onAllNodesWithText("지원서").onLast().performTouchInput { up() }
        rule.waitForIdle()
        rule.onNodeWithText("밀어 넣기").assertExists()
    }
}
