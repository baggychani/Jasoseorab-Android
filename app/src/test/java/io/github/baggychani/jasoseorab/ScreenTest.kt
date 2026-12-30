package io.github.baggychani.jasoseorab

import org.junit.Assert.assertNull
import java.io.ByteArrayOutputStream
import android.content.Intent
import android.net.Uri
import android.app.Activity
import android.content.Context
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import android.graphics.Bitmap
import android.os.Looper
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnySibling
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.Lifecycle
import io.github.baggychani.jasoseorab.core.DriveTrouble
import io.github.baggychani.jasoseorab.core.FakeDrive
import io.github.baggychani.jasoseorab.core.FakeHub
import io.github.baggychani.jasoseorab.core.Limit
import io.github.baggychani.jasoseorab.core.LimitUnit
import io.github.baggychani.jasoseorab.core.Material
import io.github.baggychani.jasoseorab.core.Project
import io.github.baggychani.jasoseorab.core.Question
import io.github.baggychani.jasoseorab.core.Shelf
import io.github.baggychani.jasoseorab.core.search
import io.github.baggychani.jasoseorab.core.Store
import io.github.baggychani.jasoseorab.core.TrashKind
import io.github.baggychani.jasoseorab.core.Updates
import io.github.baggychani.jasoseorab.ui.AnswerLayout
import io.github.baggychani.jasoseorab.ui.AnswerPosition
import io.github.baggychani.jasoseorab.ui.AnswerSession
import io.github.baggychani.jasoseorab.ui.Page
import io.github.baggychani.jasoseorab.core.stringify
import io.github.baggychani.jasoseorab.core.Spec
import io.github.baggychani.jasoseorab.core.SpecKind
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performScrollTo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Duration

/** 실제 앱을 켜고 손으로 하듯 눌러 본다. 저장은 화면이 아니라 파일을 다시 읽어 확인한다. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xhdpi")
class ScreenTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private val app get() = rule.activity.application as JasoseorabApp
    private fun saved(): Shelf { rule.waitForIdle(); app.desk.saveNow(); return Store(File(app.filesDir, "data")).load() }

    @Before fun open() {
        rule.waitUntil(20_000) { app.desk.ready && app.art.ready }
        // 처음 열면 PC와 잇는 종이가 먼저 나온다.
        rule.waitUntil(5_000) { rule.onAllNodesWithText("구글 계정으로 연동").fetchSemanticsNodes().isNotEmpty() }
        shot("00-처음 열었을 때")
        tap("나중에")
    }

    private fun tap(text: String): SemanticsNodeInteraction = rule.onNode((hasText(text) or hasContentDescription(text)) and hasClickAction()).also { it.performClick(); rule.waitForIdle() }
    /** 낭독기에서 첫 문항의 답변 쓰기를 실행한다. 손가락 두 번 누르기는 OverviewTest에서 확인한다. */
    private fun answer() {
        rule.onAllNodes(SemanticsMatcher("답변 쓰기") { it.config.getOrNull(SemanticsActions.OnClick)?.label == "답변 쓰기" })[0]
            .performSemanticsAction(SemanticsActions.OnClick) { it() }
        rule.waitForIdle()
    }
    private fun picture(name: String) { rule.onNode(hasContentDescription(name) and hasClickAction()).performClick(); rule.waitForIdle() }
    private fun field(label: String) = rule.onNode(hasContentDescription(label) and hasSetTextAction())
    private fun shot(name: String) { rule.waitForIdle(); photo(name) }
    private fun checkTitleGap(title: String, info: String) {
        // 펼친 종이 밑의 카드나 본문 입력칸에 같은 이름이 있을 수 있다.
        fun bounds(value: String, sibling: String) = rule.onAllNodes(
            hasText(value) and hasAnySibling(hasText(sibling)), useUnmergedTree = true
        ).onLast().fetchSemanticsNode().boundsInRoot
        val gap = bounds(info, title).top - bounds(title, info).bottom
        assertTrue("‘$title’ 아래 설명과의 간격이 $gap 픽셀입니다.", gap > 0)
    }

    private fun photo(name: String) {
        val file = File("build/screens/$name.png").apply { parentFile!!.mkdirs() }
        file.outputStream().use { rule.onAllNodes(isRoot()).onLast().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun `지원서를 새로 만들고 답변을 써서 저장한다`() {
        shot("01-빈 서랍장")
        tap("지원서")
        shot("02-빈 지원서 서랍")
        checkTitleGap("예시로 둘러보기", "지어낸 지원서와 소재를 넣어 봐요")
        tap("새 지원서 쓰기")
        field("어디에 지원하나요?").performTextInput("구름빵집")
        field("예) 콘텐츠 기획").performTextInput("제빵")
        field("문항").performTextInput("1. 지원 동기 (700자 이내)\n2. 가장 많이 태운 빵\n최대 500자")
        shot("03-새 지원서")
        tap("저장")
        shot("04-지원서")
        answer()
        field("답변").performTextInput("구름을 빵으로 굽고 싶습니다.")
        shot("05-답변 쓰기")
        val p = saved().projects.single()
        assertEquals("구름빵집", p.name)
        assertEquals(listOf(700, 500), p.questions.map { p.limitOf(it).max })
        assertEquals("구름을 빵으로 굽고 싶습니다.", p.questions[0].content)

        // 다 지웠다가 지난 글에서 되살린다.
        field("답변").performTextReplacement("")
        saved()
        tap("답변 메뉴"); tap("지난 글")
        rule.waitUntil(5_000) { rule.onAllNodesWithText("구름을 빵으로 굽고 싶습니다.").fetchSemanticsNodes().isNotEmpty() }
        rule.onAllNodesWithText("구름을 빵으로 굽고 싶습니다.").onLast().performClick()
        shot("06-지난 글")
        tap("이 글로 바꾸기")
        assertEquals("구름을 빵으로 굽고 싶습니다.", saved().projects.single().questions[0].content)
    }

    @Test fun `서랍장 앞에서 새로 쓰거나 쓰던 문항과 마감 지원서를 바로 연다`() {
        fun back() {
            rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
            rule.waitForIdle()
        }
        rule.onNodeWithContentDescription("콩이와 놀기").assertDoesNotExist()
        rule.onNodeWithText("PC에서 가져오기").assertDoesNotExist()
        rule.onNodeWithText("지원서 보기").assertDoesNotExist()
        shot("홈-첫 지원서")
        tap("PC 연동, 연동 안 됨")
        rule.onNodeWithText("구글 계정으로 연동").assertExists()
        tap("나중에")
        tap("새 지원서 쓰기")
        field("어디에 지원하나요?").assertExists()
        back()
        rule.runOnUiThread { app.desk.addSamples() }
        saved()
        tap("마감 D-3")
        rule.onNodeWithContentDescription("지원서 메뉴").assertExists()
        answer()
        field("답변").performTextReplacement("서랍장에서 바로 이어 쓸 글")
        back()
        back()
        shot("홈-이어서 쓰기")
        tap("이어서 쓰기")
        field("답변").assertExists()
        field("답변").performTextReplacement("서랍장에서 이어 쓴 마지막 글")
        back()
        val p = saved().projects.single { it.name == "달팽이문고" }
        assertEquals("서랍장에서 이어 쓴 마지막 글", p.questions.first().content)
        rule.runOnUiThread { app.desk.shelf.projects.forEach { app.desk.put(it.archive(System.currentTimeMillis())) } }
        saved()
        rule.onNodeWithText("이어서 쓰기").assertDoesNotExist()
        rule.onNodeWithText("마감 D-3").assertDoesNotExist()
        rule.onNodeWithText("보관함").assertDoesNotExist()
        shot("홈-모두 보관")
        tap("지원서")
        tap("보관함 ${app.desk.shelf.projects.count { it.isArchived }}")
        rule.onNodeWithText("달팽이문고").assertExists()
    }

    @Test fun `쓰던 탭이 있어도 새로 열면 홈에서 시작하고 빈 문항도 두 칸 그대로 이어 쓴다`() {
        val first = Question.new("지원 동기", Limit()).write("동네 도서관에서 만났습니다.", 1)
        val second = Question.new("입사 후 계획", Limit())
        val p = Project.new("봄날서점", "판매", "", Limit(), listOf(first, second))
        val a = Page.Answer(p.id, first.id)
        val b = Page.Answer(p.id, second.id)
        val layout = AnswerLayout().open(a).open(b, beside = true).open(b).resize(.6f)
        val cursor = AnswerPosition(3, 3, 0)
        val previous = AnswerSession(layout, mapOf(a to cursor), writing = true)
        val prefs = app.getSharedPreferences("answers", Context.MODE_PRIVATE)
        fun session() = AnswerSession.read(prefs.getString("session", null)) { true }
        rule.runOnUiThread {
            app.desk.put(p)
            prefs.edit().putString("session", previous.encode()).apply()
        }
        // 새 실행과 같이 안드로이드가 펼쳐 줄 종이는 없고 핸드폰에 저장된 탭만 있다.
        val scenario = rule.activityRule.scenario
        scenario.recreate()
        rule.waitForIdle()
        field("윗칸 답변").assertDoesNotExist()
        rule.onNodeWithText("2번 문항 · 0바이트").assertExists()
        rule.onNodeWithText("지원서 보기").assertDoesNotExist()
        rule.onNodeWithText("다가오는 마감 없음").assertDoesNotExist()
        shot("홈-빈 문항 이어쓰기")
        tap("이어서 쓰기")
        field("아랫칸 답변").assertExists()
        assertEquals(layout, session().layout)
        assertEquals(cursor, session().positions[a])

        // 잠깐 다른 앱을 보거나 안드로이드가 화면을 다시 만들 때는 그대로 쓰던 칸으로 돌아온다.
        field("윗칸 답변").performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        rule.waitForIdle()
        scenario.moveToState(Lifecycle.State.CREATED)
        scenario.moveToState(Lifecycle.State.RESUMED)
        rule.waitForIdle()
        field("윗칸 답변").assertExists()
        scenario.recreate()
        rule.waitForIdle()
        field("아랫칸 답변").assertExists()
        assertEquals(layout.open(a), session().layout)
        rule.runOnUiThread { app.bell.opening = p.id }
        rule.waitForIdle()
        rule.onNodeWithContentDescription("지원서 메뉴").assertExists()
        field("윗칸 답변").assertDoesNotExist()
    }

    @Test fun `현재 답변을 지난 글에 남기고 별표와 이름을 바꿔도 본문은 그대로다`() {
        rule.runOnUiThread { app.desk.addSamples() }
        val before = saved().projects.single { it.name == "달팽이문고" }
        tap("지원서")
        tap("달팽이문고")
        answer()
        tap("답변 메뉴"); tap("지난 글")
        rule.waitUntil(5_000) { rule.onAllNodesWithText("지금 글", substring = true).fetchSemanticsNodes().isNotEmpty() }
        tap("지금 글 남기기")
        field("기록 이름").performTextReplacement("제출 전 확인")
        tap("저장")
        rule.waitUntil(5_000) { rule.onAllNodesWithContentDescription("제출 전 확인 별표 고정").fetchSemanticsNodes().isNotEmpty() }
        picture("제출 전 확인 별표 고정")
        rule.waitUntil(5_000) { rule.onAllNodesWithContentDescription("제출 전 확인 별표 해제").fetchSemanticsNodes().isNotEmpty() }
        shot("기록-1-별표")
        tap("이름 고치기")
        field("기록 이름").performTextReplacement("다듬은 글")
        shot("기록-2-이름")
        tap("저장")
        rule.waitUntil(5_000) { rule.onAllNodesWithContentDescription("다듬은 글 별표 해제").fetchSemanticsNodes().isNotEmpty() }
        tap("닫기")
        val now = saved().projects.single { it.id == before.id }
        val first = now.questions.first()
        assertEquals(before.questions.first().content, first.content)
        val row = Store(File(app.filesDir, "data")).history(now.id, first.id).single { it.content == first.content }
        assertEquals("다듬은 글", row.name)
        assertTrue(row.starred)
    }

    @Test fun `소재를 적고 버리고 되돌린다`() {
        tap("소재 창고")
        tap("새 소재 쓰기")
        val notes = "식빵 백 번 굽기\n아흔아홉 번 태웠다. 마지막 한 번은 반죽이 부풀어 오르는 속도에 맞춰 시간을 조절했다.\n\n밀가루 300g을 사용했다."
        field("소재 글").performTextInput(notes)
        assertEquals(notes, field("소재 글").fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
        shot("07-소재 적기")
        tap("저장")
        shot("08-소재 창고")
        assertEquals("식빵 백 번 굽기", saved().materials.single().name)
        assertEquals(notes, saved().materials.single().notes)
        rule.onNodeWithText("식빵 백 번 굽기").performClick()
        shot("09-소재 고치기")
        tap("버리기")
        rule.waitUntil(5_000) { app.desk.shelf.trash.isNotEmpty() }
        assertTrue(saved().materials.isEmpty())
        tap("되돌리기")
        rule.waitUntil(5_000) { app.desk.shelf.materials.isNotEmpty() }
        assertEquals("식빵 백 번 굽기", saved().materials.single().name)
        // 아무것도 쓰지 않은 종이는 남지 않는다.
        tap("새 소재 쓰기"); tap("취소")
        assertEquals(1, saved().materials.size)
    }

    @Test @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 1.3f)
    fun `작은 화면에서 긴 스펙의 제목과 종류를 서랍과 휴지통에서 보여 준다`() {
        val name = "지역 독서문화 기획자 심화 과정"
        val spec = Spec.new(SpecKind.Edu, 1).edit(mapOf("name" to name, "hours" to "120시간"), 1)
        rule.runOnUiThread { app.desk.put(spec) }
        tap("자격·스펙")
        shot("스펙-긴 제목")
        checkTitleGap(name, spec.kind.label)
        tap(name)
        shot("스펙-긴 제목 상세")
        checkTitleGap(name, spec.kind.label)
        tap("버리기")
        rule.waitUntil(5_000) { app.desk.shelf.trash.isNotEmpty() }
        tap("서랍 닫기")
        picture("휴지통, 1개")
        shot("휴지통-긴 제목")
        checkTitleGap(name, "스펙")
    }

    @Test fun `스펙을 적는다`() {
        tap("자격·스펙")
        tap("새 스펙 적기")
        shot("10-스펙 고르기")
        rule.onNodeWithText("어학").performClick()
        field("시험명").performTextInput("고양이어 능력시험")
        field("점수 · 등급").performTextInput("3급")
        shot("11-스펙")
        tap("닫기")
        shot("12-스펙 서랍")
        val s = saved().specs.single()
        assertEquals("고양이어 능력시험", s.name)
        assertEquals("3급", s.headline)
    }

    private fun tour(prefix: String) {
        rule.runOnUiThread { app.desk.addSamples() }
        saved()
        rule.onNodeWithContentDescription("콩이와 놀기").assertDoesNotExist()
        shot("$prefix-1-서랍장")
        tap("지원서")
        shot("$prefix-2-지원서 서랍")
        // 지원서 종이는 아래 종이에 가려져 있어 이름이 보이는 윗부분을 누른다.
        rule.onNode(hasText("달팽이문고") and hasClickAction()).performTouchInput { click(Offset(80f, 60f)) }
        shot("$prefix-3-지원서")
        answer()
        shot("$prefix-4-답변")
        tap("답변 메뉴"); tap("문항 고치기")
        shot("$prefix-5-문항")
        repeat(3) { rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle() }
        tap("서랍 닫기")
        tap("소재 창고"); shot("$prefix-6-소재 창고"); tap("서랍 닫기")
        tap("자격·스펙"); shot("$prefix-7-스펙"); tap("서랍 닫기")
        rule.onNodeWithText("답변과 소재 찾기").performClick()
        field("기억나는 말을 적어 보세요").performTextInput("질문")
        shot("$prefix-8-찾기")
        val first = app.desk.shelf.search("질문").first()
        checkTitleGap(first.title, first.text)
    }

    @Test fun `예시를 둘러본다`() {
        tour("밝게")
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed(); app.desk.clearSamples() }
        rule.waitUntil(5_000) { !app.desk.hasSamples }
        assertEquals(Shelf(), saved())
    }

    @Test @Config(qualifiers = "w411dp-h891dp-night-xhdpi") fun `어두운 화면`() = tour("어둡게")
    @Test @Config(qualifiers = "w360dp-h640dp-xhdpi", fontScale = 1.3f) fun `작은 핸드폰과 큰 글씨`() = tour("작게")

    @Test @Config(qualifiers = "w360dp-h640dp-xhdpi", fontScale = 1.3f) fun `백업하고 버린 지원서를 되살린다`() {
        val limit = Limit(LimitUnit.Chars, max = 700)
        val p = Project.new("구름빵집", "제빵", "2099-12-31", limit, listOf(Question.new("지원 동기", limit).write("백업에 담길 답변입니다.", 1)))
        rule.runOnUiThread { app.desk.addSamples(); app.desk.put(p) }; saved()
        val at = Uri.parse("content://files/backup.zip"); val zip = ByteArrayOutputStream(); val files = shadowOf(app.contentResolver)
        // 핸드폰의 파일 화면에서 파일을 골랐다고 친다.
        fun choose(action: String) {
            val asked = shadowOf(rule.activity).nextStartedActivityForResult.intent
            assertEquals(action, asked.action)
            rule.runOnUiThread { shadowOf(rule.activity).receiveResult(asked, Activity.RESULT_OK, Intent().setData(at)) }
            rule.waitForIdle()
        }
        picture("백업"); shot("14-백업")
        files.registerOutputStream(at, zip)
        tap("백업하기"); choose(Intent.ACTION_CREATE_DOCUMENT)
        rule.waitUntil(5_000) { rule.onAllNodesWithText("마지막 백업: 방금 전").fetchSemanticsNodes().isNotEmpty() }

        rule.runOnUiThread { app.desk.toss(TrashKind.Project, p.id) }
        rule.waitUntil(5_000) { app.desk.project(p.id) == null }
        files.registerInputStream(at, zip.toByteArray().inputStream())
        tap("되살리기"); choose(Intent.ACTION_OPEN_DOCUMENT)
        // 정하기 전에는 아무것도 넣지 않는다.
        rule.onNodeWithText("핸드폰에서 고친 글은 그대로 남아요.").assertExists()
        assertNull(app.desk.project(p.id))
        rule.onAllNodes(hasText("되살리기") and hasClickAction()).onLast().performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithText("되살렸어요").fetchSemanticsNodes().isNotEmpty() }
        assertEquals("백업에 담길 답변입니다.", app.desk.project(p.id)!!.questions.single().content)
        shot("14b-되살림")
    }

    @Test fun `구글 드라이브로 PC와 이어 글을 받고 고친 글을 올린다`() = FakeDrive().use { drive ->
        val limit = Limit(LimitUnit.Chars, max = 700)
        val p = Project.new("구름빵집", "제빵", "2099-12-31", limit, listOf(Question.new("지원 동기", limit).write("PC에서 쓴 답변입니다.", 1)))
        drive.put("Jasoseorab/jasoseorab.storage.json", """{"app":"Jasoseorab","version":1,"id":"folder-1"}""")
        drive.put("Jasoseorab/projects/${p.id}.json", p.json.stringify(2))
        drive.put("Jasoseorab/specs.json", "[]")
        val login = FakeLogin(drive); app.link.login = login; app.link.host = drive.host
        // 드라이브의 답은 다른 스레드에서 오므로, 화면 스레드를 돌려 가며 기다린다.
        fun until(what: String, done: () -> Boolean) { for (n in 1..1500) { shadowOf(Looper.getMainLooper()).idle(); rule.waitForIdle(); if (done()) return; Thread.sleep(10) }; error("기다려도 오지 않음: $what, ${app.link.doing}, ${app.link.trouble}") }
        fun idle() = until("맞추기") { app.link.doing == null && !app.desk.receiving }

        // 구글 설정이 끝나지 않았으면 무엇이 남았는지 알려 주고, 글은 그대로다.
        login.refuse = DriveTrouble(DriveTrouble.Why.Setup, "구글 10")
        picture("PC 연동, 연동 안 됨"); tap("구글 계정으로 연동"); idle()
        rule.onNodeWithText("구글 설정이 아직 끝나지 않았어요").assertExists()
        shot("15-구글 설정 전")
        login.refuse = null
        tap("구글 계정으로 연동"); idle()
        rule.onNodeWithText("PC와 연동되어 있어요").assertExists()
        assertEquals("구름빵집", saved().projects.single().name)
        shot("16-PC와 연동")
        tap("닫기"); shot("17-연동한 뒤 서랍장")

        // 핸드폰에서 고치고 종이를 덮으면 드라이브에 새 파일로 올라간다. PC의 파일은 그대로다.
        val before = drive.at("Jasoseorab/projects/${p.id}.json")!!.text
        tap("지원서"); rule.onNode(hasText("구름빵집") and hasClickAction()).performTouchInput { click(Offset(80f, 60f)) }
        answer()
        field("답변").performTextReplacement("핸드폰에서 고친 답변입니다.")
        // 쓰는 동안 PC에서 바뀐 글이 와도 쓰던 글은 그대로다.
        drive.put("Jasoseorab/projects/${p.id}.json", p.edit(role = "제과").json.stringify(2))
        rule.runOnUiThread { app.link.sync() }; idle()
        assertEquals("제빵", saved().projects.single().role)
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle(); shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2)) // 종이를 덮고 잠깐 뒤에 맞춘다.
        until("올리기") { drive.within("Jasoseorab-Phone").isNotEmpty() && app.desk.shelf.projects.single().role == "제과" }; idle()
        assertEquals("핸드폰에서 고친 답변입니다.", saved().projects.single().questions[0].content)
        assertTrue(drive.within("Jasoseorab-Phone").single().text.contains("핸드폰에서 고친 답변입니다."))
        assertTrue(before != drive.at("Jasoseorab/projects/${p.id}.json")!!.text && drive.requests.all { it.startsWith("GET ") || it.startsWith("POST ") })

        // 구글의 허락이 끝나도 글은 그대로 있고, 다시 허용하면 이어진다.
        repeat(2) { rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle() }
        login.expired = true; rule.runOnUiThread { app.link.sync() }; idle()
        shot("18-확인 필요한 서랍장"); picture("PC 연동, 확인 필요"); shot("18-다시 허용하기")
        login.expired = false; tap("구글에서 다시 허용"); idle()
        rule.onNodeWithContentDescription("지금 동기화").assertExists()
        rule.onNodeWithText("마지막 동기화: 방금 전").assertExists()
        assertEquals("핸드폰에서 고친 답변입니다.", saved().projects.single().questions[0].content)
        tap("연동 해제"); tap("취소"); rule.onNodeWithText("PC와 연동되어 있어요").assertExists()
        tap("연동 해제"); tap("해제"); idle()
        rule.onNodeWithText("구글 계정으로 연동").assertExists()
        assertEquals(1, saved().projects.size)
    }

    @Test fun `사진과 증빙 파일을 보고, 다르게 고친 글을 고르고, 마감 알림을 누른다`() = FakeDrive().use { drive ->
        val limit = Limit(LimitUnit.Chars, max = 700)
        val p = Project.new("구름빵집", "제빵", "${java.time.LocalDate.now().plusDays(5)}T18:00", limit, listOf(Question.new("지원 동기", limit).write("동네 빵집에서 반죽을 배웠습니다. 새벽마다 식빵을 구웠습니다.", 1)))
        val m = Material.new(1).edit("식빵 백 번", "새벽마다 구운 식빵이에요.\n[[사진: 식빵.png|70%]]\n[[파일: 레시피.pdf]]", listOf("끈기"), 1)
        val c = Spec.new(SpecKind.Cert, 1).edit(mapOf("name" to "제빵기능사"), 1)
        fun put(p: Project) = drive.put("Jasoseorab/projects/${p.id}.json", p.json.stringify(2))
        drive.put("Jasoseorab/jasoseorab.storage.json", """{"app":"Jasoseorab","version":1,"id":"folder-1"}"""); put(p)
        drive.put("Jasoseorab/materials.json", "[${m.json.stringify()}]"); drive.put("Jasoseorab/specs.json", "[${c.json.stringify().dropLast(1)},\"noExpiry\":true}]")
        val picture = Bitmap.createBitmap(600, 400, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFFE2B472.toInt()); android.graphics.Canvas(this).drawCircle(300f, 200f, 120f, android.graphics.Paint().apply { color = 0xFFB3400A.toInt() }) }
        val png = java.io.ByteArrayOutputStream().also { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        drive.put("Jasoseorab/files/mat_${m.id}/식빵.png", png); drive.put("Jasoseorab/files/spec_${c.id}/자격증 사본.png", png)
        app.link.login = FakeLogin(drive); app.link.host = drive.host
        fun until(what: String, done: () -> Boolean) { for (n in 1..1500) { shadowOf(Looper.getMainLooper()).idle(); rule.waitForIdle(); if (done()) return; Thread.sleep(10) }; error("기다려도 오지 않음: $what, ${app.link.doing}, ${app.link.trouble}") }
        fun idle() = until("맞추기") { app.link.doing == null && !app.desk.receiving }
        fun back() { rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle() }
        fun seen(name: String) = rule.onAllNodesWithContentDescription(name).fetchSemanticsNodes().isNotEmpty()
        picture("PC 연동, 연동 안 됨"); tap("구글 계정으로 연동"); idle(); tap("닫기")

        tap("소재 창고"); rule.onNodeWithText("식빵 백 번").performClick(); until("사진") { seen("식빵.png") }; shot("20-사진이 든 소재")
        rule.onNodeWithContentDescription("식빵.png").performClick(); until("크게 보기") { rule.onAllNodesWithText("다른 앱으로 열기").fetchSemanticsNodes().isNotEmpty() && rule.onAllNodesWithContentDescription("식빵.png").fetchSemanticsNodes().size == 1 }
        shot("21-사진 크게 보기"); tap("닫기"); back(); back()
        assertEquals(m.notes, saved().materials.single().notes)
        tap("자격·스펙"); rule.onNodeWithText("제빵기능사").performClick(); rule.onNodeWithText("만료 없음").assertExists(); rule.onNodeWithText("자격증 사본.png").performScrollTo(); shot("22-증빙 파일"); back(); back()

        // 핸드폰에서 고친 칸이 PC에서도 바뀌면 두 글을 보고 고른다.
        rule.runOnUiThread { app.desk.put(p.id, p.questions[0].write("동네 빵집에서 반죽을 배웠습니다. 핸드폰에서 이렇게 고쳤습니다.", 5)); app.link.sync() }; idle(); until("올리기") { drive.within("Jasoseorab-Phone").isNotEmpty() }
        put(p.replace(p.questions[0].write("동네 빵집에서 반죽을 배웠습니다. PC에서는 다르게 고쳤습니다.", 6)))
        rule.runOnUiThread { app.link.sync() }; until("고를 글") { app.link.doing == null && app.link.standing.choosing.isNotEmpty() }
        picture("PC 연동, 고를 글 1개"); shot("23-고를 글이 있을 때"); tap("구름빵집"); shot("24-두 글을 보고 고르기")
        tap("PC 글로"); until("고르기") { app.link.standing.choosing.isEmpty() && app.link.doing == null }
        assertEquals("동네 빵집에서 반죽을 배웠습니다. PC에서는 다르게 고쳤습니다.", saved().projects.single().questions[0].content)
        back()

        // 이틀 뒤 아침이 되면 마감 3일 전이라고 알린다. 누르면 그 지원서가 펼쳐진다.
        val board = shadowOf(app.getSystemService(android.app.NotificationManager::class.java))
        val morning = java.time.LocalDate.now().plusDays(2).atTime(9, 5)
        rule.runOnUiThread { app.bell.tick(); app.bell.tick(morning); app.bell.tick(morning) }
        val note = board.allNotifications.single()
        assertEquals("구름빵집, 3일 뒤 마감이에요", note.extras.getString("android.title"))
        rule.runOnUiThread { app.bell.opening = shadowOf(note.contentIntent).savedIntent.getStringExtra(Bell.OPEN) }
        // 글 선택 직후의 동기화 동안에는 알림으로 여는 종이와 터치가 잠시 대기한다.
        until("알림으로 지원서 열기") {
            app.bell.opening == null && app.link.doing == null && !app.desk.receiving && seen("지원서 메뉴")
        }
        rule.onNodeWithText("이 지원서 버리기").assertExists()
        picture("지원서 메뉴"); tap("정보 고치기"); shot("25-마감 알림 줄")
    }

    private class FakeLogin(val drive: FakeDrive) : Login {
        var refuse: Exception? = null
        var expired = false
        override suspend fun ask(account: String?, pick: Boolean): Login.Answer { refuse?.let { throw it }; if (expired) throw DriveTrouble(DriveTrouble.Why.Login); return Login.Answer.Key(drive.token) }
        override fun read(data: android.content.Intent?) = Login.Answer.Key(drive.token)
        override suspend fun forget(token: String) = Unit
    }

    @Test fun `쓰려고 누르면 그 종이로 다가가 화면을 가득 채우고, 닫으면 물러난다`() {
        rule.runOnUiThread { app.desk.addSamples() }; saved()
        tap("지원서")
        rule.onNode(hasText("달팽이문고") and hasClickAction()).performTouchInput { click(Offset(80f, 60f)) }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        fun frames(name: String, vararg at: Long) { var past = 0L; for (ms in at) { rule.mainClock.advanceTimeBy(ms - past); past = ms; photo("$name-$ms") } }
        answer()
        frames("다가가기", 32, 96, 160, 256, 480)
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        // 뒤의 서랍은 보이지도, 읽히지도 않는다.
        rule.onNodeWithContentDescription("지원서 메뉴").assertDoesNotExist()
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        frames("물러나기", 96, 200)
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        rule.onNodeWithContentDescription("지원서 메뉴").assertExists()
        tap("닫기"); tap("서랍 닫기"); tap("소재 창고")
        rule.mainClock.autoAdvance = false
        rule.onNodeWithText("새 소재 쓰기").performClick()
        frames("소재로 다가가기", 32, 128, 224)
        rule.mainClock.autoAdvance = true
    }

    @Test fun `새 버전이 나오면 알려 주고, 받아서 설치 화면을 연다`() = FakeHub().use { hub ->
        fun until(what: String, done: () -> Boolean) { for (n in 1..1000) { shadowOf(Looper.getMainLooper()).idle(); rule.mainClock.advanceTimeByFrame(); rule.waitForIdle(); if (done()) return; Thread.sleep(10) }; error("기다려도 오지 않음: $what, ${app.update.trouble}") }
        fun seen(text: String) = rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        val apk = ByteArray(200_000) { it.toByte() }
        hub.publish("9.9.9", 999, apk, sha256 = "0".repeat(64))
        if (BuildConfig.DEBUG) assertTrue(!app.update.on)
        val authority = "${app.packageName}.files"
        // 앞선 공유 시험의 임시 폴더 대신 이번 앱의 manifest와 캐시 경로를 등록한다.
        Robolectric.setupContentProvider(androidx.core.content.FileProvider::class.java)
        // AndroidX FileProvider는 경계를 '/'로 검사한다. Windows에서만 파일 주소를 대신 발급한다.
        if (File.separatorChar == '\\') {
            val dir = File(app.cacheDir, "update").canonicalFile
            val resolver = shadowOf(app.contentResolver)
            app.update.apkUri = { file ->
                assertEquals(dir, file.canonicalFile.parentFile)
                val uri = android.net.Uri.Builder().scheme("content").authority(authority)
                    .appendPath("update").appendPath(file.name).build()
                resolver.registerInputStreamSupplier(uri) { file.inputStream() }
                uri
            }
        }
        app.update.updates = Updates(hub.host); app.update.on = true
        app.update.fits = { file, release -> release.code == 999 && file.length() == 200_000L }
        rule.runOnUiThread { app.update.awake() }
        until("새 버전 소식") { seen("새 버전이 나왔어요") }
        shot("20-새 버전")
        // 받은 파일이 올려 둔 것과 다르면 설치하지 않고 이유를 알려 준다.
        tap("지금 업데이트")
        until("받기") { app.update.trouble != null && app.update.done == null }
        assertTrue(seen("받은 파일이 온전하지 않아요"))
        shot("21-새 버전을 받지 못함")
        assertEquals(null, shadowOf(app).nextStartedActivity)
        // 나중에를 누르면 다시 끼어들지 않고 이름표만 남는다.
        tap("나중에")
        hub.publish("9.9.9", 999, apk)
        rule.runOnUiThread { app.update.awake() }
        until("다시 알아보기") { app.update.found?.sha256?.startsWith("0000") == false }
        rule.mainClock.advanceTimeBy(2000); rule.waitForIdle()
        assertTrue(!seen("새 버전이 나왔어요"))
        shot("22-새 버전 이름표")
        tap("새 버전")
        // APK가 정상이어도 마지막 문장을 쓰지 못했으면 설치 화면을 열지 않는다.
        val sample = Samples.make().projects.first()
        val blocked = File(app.filesDir, "data/projects/${sample.id}.json")
        assertTrue(blocked.mkdirs())
        rule.runOnUiThread { app.desk.put(sample) }
        tap("지금 업데이트")
        until("저장 실패") { app.update.trouble != null && app.update.done == null }
        assertTrue(seen("글이 저장될 때까지 설치를 미뤘어요"))
        assertEquals(null, shadowOf(app).nextStartedActivity)
        shot("22-글 저장 대기")
        assertTrue(blocked.delete())
        tap("설치하기")
        // 파일을 다 받았더라도 주소 발급이나 설치 화면 요청이 실패할 수 있다.
        until("설치 화면") {
            app.update.trouble?.let { throw AssertionError("설치 화면을 열지 못함", it) }
            app.update.done == null && shadowOf(app).peekNextStartedActivity() != null
        }
        val screen = checkNotNull(shadowOf(app).nextStartedActivity)
        assertEquals(sample.questions, Store(File(app.filesDir, "data")).load().projects.single().questions)
        assertEquals(android.content.Intent.ACTION_VIEW, screen.action)
        assertTrue(screen.flags and android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        assertEquals("application/vnd.android.package-archive", screen.type)
        assertEquals("content", screen.data?.scheme)
        assertEquals(authority, screen.data?.authority)
        assertEquals(listOf("update", checkNotNull(app.update.ready).name), screen.data?.pathSegments)
        assertTrue(app.contentResolver.openInputStream(screen.data!!)!!.use { it.readBytes() }.contentEquals(apk))
        shot("23-새 버전 설치하기")
        rule.runOnUiThread { app.update.asleep(); app.update.on = false }
    }

    @Test fun `업데이트하고 처음 열면 새로워진 점을 한 번 보여 준다`() {
        app.getSharedPreferences("update", 0).edit().putInt("seen", 1).commit()
        rule.runOnUiThread { app.update.open() }
        assertTrue(app.update.news.isNotEmpty())
        rule.activityRule.scenario.recreate()
        rule.waitUntil(5_000) { rule.onAllNodesWithText("새로워진 점").fetchSemanticsNodes().isNotEmpty() }
        shot("19-새로워진 점")
        tap("좋아요")
        assertTrue(app.update.news.isEmpty())
        rule.runOnUiThread { app.update.open() }
        assertTrue(app.update.news.isEmpty())
    }

    @Test fun `서랍을 손으로 당겨 연다`() {
        rule.onNodeWithText("지원서").performTouchInput { down(center); repeat(12) { moveBy(Offset(0f, 30f)); advanceEventTime(16) } }
        shot("13-반쯤 당긴 서랍")
        rule.onAllNodesWithText("지원서").onLast().performTouchInput { up() }
        rule.waitForIdle()
        rule.onNodeWithText("서랍 닫기").assertExists()
    }
}
