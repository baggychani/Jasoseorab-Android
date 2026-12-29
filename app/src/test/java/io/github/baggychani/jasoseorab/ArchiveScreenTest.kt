package io.github.baggychani.jasoseorab

import android.app.NotificationManager
import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import io.github.baggychani.jasoseorab.core.Limit
import io.github.baggychani.jasoseorab.core.LimitUnit
import io.github.baggychani.jasoseorab.core.Project
import io.github.baggychani.jasoseorab.core.Question
import io.github.baggychani.jasoseorab.core.Store
import io.github.baggychani.jasoseorab.ui.inArchive
import io.github.baggychani.jasoseorab.ui.inOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate

class ArchiveOrderTest {
    @Test fun `고정한 지원서부터 놓고 보관함에서는 최근에 넣은 순서로 찾는다`() {
        val limit = Limit(LimitUnit.Chars, max = 500)
        val first = Project.new("우주 서점", "홍보", "2032-01-03", limit, emptyList())
        val second = Project.new("달빛 도서관", "기획", "2032-01-08", limit, listOf(
            Question.new("성장 과정", limit, "어린 시절"),
            Question.new("포부", limit).write("책별 여행을 떠납니다.", 1),
        )).pin(true)
        val list = listOf(first, second)
        val day = LocalDate.parse("2032-01-01")
        assertEquals(listOf(second, first), list.inOrder(day))
        assertEquals(listOf(first, second.pin(false)), listOf(second.pin(false), first).inOrder(day))
        val archived = listOf(first.archive(10), second.archive(20))
        assertTrue(archived.inOrder(day).isEmpty())
        assertTrue(list.inArchive("").isEmpty())
        assertEquals(archived.reversed(), archived.inArchive(""))
        assertEquals(listOf(archived.last()), archived.inArchive("달빛 2032 기획 성장 어린 책별"))
        assertEquals(listOf(archived.first()), archived.inArchive("홍보 2032"))
        assertTrue(archived.inArchive("우주 도서관").isEmpty())
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h640dp-xhdpi", fontScale = 1.3f)
class ArchiveScreenTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = rule.activity.application as JasoseorabApp

    private fun tap(text: String) {
        rule.onNode((hasText(text) or hasContentDescription(text)) and hasClickAction()).performClick()
        rule.waitForIdle()
    }

    private fun menu() {
        rule.onNode(hasContentDescription("구름빵집 지원서 메뉴") and hasClickAction()).performClick()
        rule.waitForIdle()
    }

    private fun shot(name: String) {
        val file = File("build/screens/$name.png").apply { parentFile!!.mkdirs() }
        file.outputStream().use { rule.onAllNodes(isRoot()).onLast().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun saved(): Project {
        rule.runOnUiThread { app.desk.saveNow() }
        return Store(File(app.filesDir, "data")).load().projects.single()
    }

    @Test fun `지원서를 고정하고 보관하면 알림을 거두고 검색과 보관 해제 뒤에도 답변이 남는다`() {
        rule.waitUntil(20_000) { app.desk.ready && app.art.ready }
        rule.waitUntil(5_000) { rule.onAllNodesWithText("구글 계정으로 연동").fetchSemanticsNodes().isNotEmpty() }
        tap("나중에")
        val today = LocalDate.now()
        val due = today.plusDays(5)
        val limit = Limit(LimitUnit.Chars, max = 500)
        val p = Project.new("구름빵집", "제빵", due.toString(), limit, listOf(
            Question.new("지원 동기", limit).write("매일 새벽에 반죽을 배웠어요.", 1),
        ))
        rule.runOnUiThread { app.desk.put(p) }
        rule.waitForIdle()
        val board = shadowOf(app.getSystemService(NotificationManager::class.java))
        rule.runOnUiThread { app.bell.tick(); app.bell.tick(today.plusDays(2).atTime(9, 5)) }
        assertEquals(1, board.allNotifications.size)
        tap("지원서")
        tap("보관함")
        rule.onNodeWithText("보관한 지원서가 없어요.").assertExists()
        tap("닫기")
        menu()
        rule.onNodeWithText("보관한 지원서는", substring = true).assertDoesNotExist()
        rule.onNodeWithText("마감 알림은 오지 않아요.", substring = true).assertDoesNotExist()
        shot("보관-1-지원서 메뉴")
        tap("정보 고치기")
        rule.onNodeWithText("지원 정보").assertExists()
        tap("닫기")
        menu()
        tap("맨 위에 고정")
        assertTrue(saved().pinned)
        val pinned = hasStateDescription("맨 위에 고정됨")
        rule.onNode(pinned and hasText(p.name) and hasClickAction()).assertExists()
        rule.onNode(pinned and hasText("답변 1/1")).assertExists()
        rule.onNodeWithText("고정 ·", substring = true).assertDoesNotExist()
        val title = rule.onNode(hasAnyAncestor(pinned) and hasText(p.name), useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        val info = rule.onNode(hasAnyAncestor(pinned) and hasText(p.role, substring = true), useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        assertTrue("지원서 이름과 직무 사이에 여백이 있어야 합니다.", info.top > title.bottom)
        shot("보관-3-고정한 지원서")
        menu()
        rule.onNodeWithText("고정 풀기").assertExists()
        rule.onNodeWithText("맨 위에 고정됨", substring = true).assertDoesNotExist()
        rule.onNodeWithText("보관한 지원서는", substring = true).assertDoesNotExist()
        tap("보관하기")
        assertTrue(saved().isArchived)
        assertTrue(board.allNotifications.isEmpty())
        rule.onNodeWithText("구름빵집").assertDoesNotExist()
        rule.onNodeWithText("0개").assertExists()
        tap("서랍 닫기")
        rule.onNodeWithText("구름빵집").assertDoesNotExist()
        tap("지원서")
        shot("보관-4-모두 보관한 서랍")
        tap("보관함 1")
        val search = rule.onNode(hasContentDescription("보관한 지원서 찾기") and hasSetTextAction())
        search.performTextReplacement("다른 회사")
        rule.onNodeWithText("찾는 말이 든 지원서가 없어요.").assertExists()
        search.performTextReplacement("구름 ${due.year} 제빵 동기 새벽")
        rule.waitForIdle()
        shot("보관-2-보관함 검색")
        val archivedName = rule.onNodeWithText(p.name, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val archivedInfo = rule.onNodeWithText("${due.year}년 · 제빵 · 작성 중", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        assertTrue("보관함에서도 지원서 이름과 직무 사이에 여백이 있어야 합니다.", archivedInfo.top > archivedName.bottom)
        tap("구름빵집")
        rule.onNode(hasStateDescription("보관 중")).assertExists()
        rule.onNodeWithText("매일 새벽에 반죽을 배웠어요.").assertExists()
        tap("닫기")
        tap("보관 해제")
        assertFalse(saved().isArchived)
        assertTrue(saved().pinned)
        assertEquals("매일 새벽에 반죽을 배웠어요.", saved().questions.single().content)
        tap("닫기")
        rule.onNodeWithText("1개").assertExists()
        rule.onNode(pinned and hasText(p.name)).assertExists()
        menu()
        tap("고정 풀기")
        assertFalse(saved().pinned)
        rule.onNode(pinned).assertDoesNotExist()
    }
}
