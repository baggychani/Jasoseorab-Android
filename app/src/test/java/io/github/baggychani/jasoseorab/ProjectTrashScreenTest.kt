package io.github.baggychani.jasoseorab

import android.graphics.Bitmap
import androidx.activity.ComponentDialog
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import io.github.baggychani.jasoseorab.core.Limit
import io.github.baggychani.jasoseorab.core.Project
import io.github.baggychani.jasoseorab.core.Question
import io.github.baggychani.jasoseorab.core.Store
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h700dp-notnight-xhdpi")
class ProjectTrashScreenTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = rule.activity.application as JasoseorabApp
    private val answer = "동네 친구들과 매달 한 권씩 책을 골랐습니다."
    private fun saved() = Store(File(app.filesDir, "data")).load()

    private fun tap(text: String) {
        rule.onNode((hasText(text) or hasContentDescription(text)) and hasClickAction()).performClick()
        rule.waitForIdle()
    }

    private fun openProject() {
        rule.waitUntil(20_000) { app.desk.ready && app.art.ready }
        rule.waitUntil(5_000) { rule.onAllNodesWithText("구글 계정으로 연동").fetchSemanticsNodes().isNotEmpty() }
        tap("나중에")
        val question = Question.new("독서 모임 경험", Limit()).write(answer, 1)
        val project = Project.new("구름도서관", "독서 프로그램 기획", "", Limit(), listOf(question))
        rule.runOnUiThread { app.desk.put(project); app.desk.saveNow() }
        rule.waitForIdle()
        tap("지원서")
        tap(project.name)
        rule.onNodeWithText(answer).assertExists()
    }

    private fun ask() {
        rule.onNodeWithText("이 지원서 버리기").performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("이 지원서를 버릴까요?").assertIsDisplayed()
        rule.onNodeWithText("구름도서관 · 독서 프로그램 기획").assertIsDisplayed()
        rule.onNodeWithText("휴지통에서 되돌릴 수 있어요.").assertIsDisplayed()
    }

    private fun shot(mode: String) {
        val file = File("build/screens/지원서-버리기 확인-$mode.png").apply { parentFile!!.mkdirs() }
        file.outputStream().use { rule.onNode(isDialog()).captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun `버리기를 취소하면 본문에 머물고 다시 확인해야 휴지통에 한 번만 들어간다`() {
        openProject()
        val before = saved()
        ask()
        shot("라이트")
        assertEquals(before, saved())
        tap("취소")
        rule.onNode(isDialog()).assertDoesNotExist()
        rule.onNodeWithText(answer).assertExists()
        assertEquals(before, saved())

        ask()
        tap("버리기")
        rule.waitUntil(5_000) { app.desk.shelf.trash.isNotEmpty() }
        rule.onNode(isDialog()).assertDoesNotExist()
        val after = saved()
        assertTrue(after.projects.isEmpty())
        assertEquals(before.projects.single().id, after.trash.single().id)
    }

    @Test @Config(qualifiers = "w360dp-h640dp-night-xhdpi", fontScale = 1.3f)
    fun `확인창에서 뒤로 가면 창만 닫히고 지원서와 답변은 남는다`() {
        openProject()
        val before = saved()
        ask()
        shot("다크")
        rule.runOnUiThread { (ShadowDialog.getLatestDialog() as ComponentDialog).onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
        rule.onNode(isDialog()).assertDoesNotExist()
        rule.onNodeWithText(answer).assertExists()
        assertEquals(before, saved())
    }
}
