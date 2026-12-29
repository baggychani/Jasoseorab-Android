package io.github.baggychani.jasoseorab

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import io.github.baggychani.jasoseorab.ui.Appearance
import io.github.baggychani.jasoseorab.ui.ScreenMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h640dp-xhdpi", fontScale = 1.3f)
class AppearanceTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = rule.activity.application as JasoseorabApp
    private val wrench = hasContentDescription("화면 모드와 버전") and hasClickAction()

    private fun tap(label: String) {
        rule.onNode((hasText(label) or hasContentDescription(label)) and hasClickAction()).performClick()
        rule.waitForIdle()
    }

    private fun home(samples: Boolean = true) {
        rule.waitUntil(20_000) { app.art.ready && app.desk.ready }
        rule.waitUntil(5_000) { rule.onAllNodesWithText("나중에").fetchSemanticsNodes().isNotEmpty() }
        tap("나중에")
        if (samples) rule.runOnUiThread { app.desk.addSamples() }
        rule.waitForIdle()
        rule.onNodeWithText("설정").assertDoesNotExist()
        val tool = rule.onNode(wrench).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val backup = rule.onNode(hasContentDescription("백업") and hasClickAction()).fetchSemanticsNode().boundsInRoot
        assertTrue(backup.right < tool.left)
        assertTrue(tool.height >= rule.activity.resources.displayMetrics.density * 48)
    }

    private fun open() {
        rule.onNode(wrench).performTouchInput { click() }
        rule.waitForIdle()
        rule.onNodeWithText("자소서랍 ${BuildConfig.VERSION_NAME}").assertIsDisplayed()
        rule.onNodeWithText("안드로이드", substring = true).assertDoesNotExist()
    }

    private fun shot(name: String, darkWall: Boolean? = null): Bitmap {
        rule.waitForIdle()
        val bitmap = rule.onAllNodes(isRoot()).onLast().captureToImage().asAndroidBitmap()
        val file = File("build/screens/화면 모드-$name.png").apply { parentFile!!.mkdirs() }
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        if (darkWall != null) {
            // 빈 벽을 읽어 선택 표시와 실제 홈 색이 함께 변하는지 확인한다.
            val copy = bitmap.copy(Bitmap.Config.ARGB_8888, false)
            val wall = copy.getPixel(copy.width / 2, 5)
            copy.recycle()
            assertEquals(name, darkWall, Color.red(wall) < 120)
        }
        return bitmap
    }

    @Test @Config(qualifiers = "w360dp-h640dp-notnight-xhdpi", fontScale = 1.3f)
    fun `마감 없는 홈에서 그림을 고르면 종이와 배경이 차례로 바뀐다`() {
        home(samples = false)
        shot("마감 없음 낮", darkWall = false)
        open()
        shot("마감 없음 자동")
        rule.mainClock.autoAdvance = false
        try {
            rule.onNode(hasText("다크") and hasClickAction()).performTouchInput { click() }
            rule.mainClock.advanceTimeBy(112)
            val frame = shot("낮에서 밤으로").copy(Bitmap.Config.ARGB_8888, false)
            // 달 가까운 종이는 이미 어둡고 왼쪽 위 벽은 아직 낮이다.
            assertTrue(Color.red(frame.getPixel(frame.width / 2, frame.height / 2 + 48)) < 90)
            assertTrue(Color.red(frame.getPixel(8, 8)) > 70)
            frame.recycle()
            rule.mainClock.advanceTimeBy(500)
        } finally {
            rule.mainClock.autoAdvance = true
        }
        rule.onNodeWithText("다크").assertIsSelected()
        shot("마감 없음 다크")
        tap("닫기")
        shot("마감 없음 밤", darkWall = true)
        open()
        tap("라이트")
        rule.onNodeWithText("라이트").assertIsSelected()
        shot("마감 없음 라이트")
    }

    @Test fun `전환 도중 다시 고르면 마지막 선택대로 밝기가 유지된다`() {
        home()
        open()
        tap("라이트")
        rule.mainClock.autoAdvance = false
        try {
            for (mode in listOf("다크", "라이트", "다크")) {
                rule.onNode(hasText(mode) and hasClickAction()).performTouchInput { click() }
                rule.mainClock.advanceTimeBy(96)
            }
        } finally {
            rule.mainClock.autoAdvance = true
        }
        rule.waitForIdle()
        assertEquals(ScreenMode.Dark, Appearance(app).mode)
        rule.onNodeWithText("다크").assertIsSelected()
        tap("닫기")
        shot("연속 전환", darkWall = true)
    }

    @Test @Config(qualifiers = "w411dp-h891dp-notnight-xhdpi", fontScale = 1f)
    fun `밝은 기기에서 어둡게 바꾼 뒤 다시 열어도 선택을 유지한다`() {
        home()
        shot("홈 라이트", darkWall = false)
        open()
        rule.onNodeWithText("자동").assertIsSelected()
        shot("자동")
        tap("다크")
        rule.onNodeWithText("다크").assertIsSelected()
        shot("다크")
        assertEquals(ScreenMode.Dark, Appearance(app).mode)
        tap("닫기")
        shot("홈 다크", darkWall = true)
        rule.activityRule.scenario.recreate()
        rule.waitUntil(5_000) { rule.onAllNodes(wrench).fetchSemanticsNodes().isNotEmpty() }
        tap("화면 모드와 버전")
        rule.onNodeWithText("다크").assertIsSelected()
        tap("닫기")
    }

    @Test @Config(qualifiers = "w360dp-h640dp-night-xhdpi", fontScale = 1.3f)
    fun `어두운 기기에서 라이트 선택과 자동 복귀가 가능하다`() {
        home()
        shot("작은 홈 다크", darkWall = true)
        open()
        rule.onNodeWithText("자동").assertIsSelected()
        shot("작은 자동")
        tap("라이트")
        rule.onNodeWithText("라이트").assertIsSelected()
        shot("라이트")
        tap("닫기")
        shot("작은 홈 라이트", darkWall = false)
        open()
        tap("다크")
        rule.onNodeWithText("다크").assertIsSelected()
        shot("작은 다크")
        tap("자동")
        rule.onNodeWithText("자동").assertIsSelected()
        assertEquals(ScreenMode.Auto, Appearance(app).mode)
        assertTrue(ScreenMode.Auto.isDark(true) && !ScreenMode.Auto.isDark(false))
        tap("닫기")
        shot("자동 복귀", darkWall = true)
    }

    @Test fun `자동 모드는 밝은 핸드폰에서 라이트로 열리고 뒤로 가면 홈에 돌아온다`() {
        home()
        open()
        rule.onNodeWithText("자동").assertIsSelected()
        shot("작은 자동 낮")
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
        rule.onNode(wrench).assertIsDisplayed()
        rule.onNodeWithText("화면 모드").assertDoesNotExist()
        shot("작은 기본 홈", darkWall = false)
    }

    @Test @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 1.3f)
    fun `작은 화면에서 공구를 눌러도 백업이 열리지 않는다`() {
        home()
        shot("최소 홈")
        open()
        rule.onNodeWithText("자동").assertIsSelected()
        shot("최소 자동")
        tap("닫기")
        rule.onNode(wrench).assertIsDisplayed()
    }
}
