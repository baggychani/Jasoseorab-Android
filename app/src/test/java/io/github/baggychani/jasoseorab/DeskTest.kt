package io.github.baggychani.jasoseorab

import io.github.baggychani.jasoseorab.core.Limit
import io.github.baggychani.jasoseorab.core.LimitUnit
import io.github.baggychani.jasoseorab.core.Material
import io.github.baggychani.jasoseorab.core.Project
import io.github.baggychani.jasoseorab.core.Question
import io.github.baggychani.jasoseorab.core.Store
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors

/** 화면 없이 저장하는 때만 본다. 앱이 갑자기 꺼져도 남아 있을 글은 파일에 있는 글뿐이다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DeskTest {
    @get:Rule val folder = TemporaryFolder()
    private val screen = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val disk = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val scope = CoroutineScope(screen)
    // 연결 정보와 전송 대기도 이 시험의 임시 폴더 안에서만 만들도록 실제 앱처럼 data 아래에 둔다.
    private val data get() = folder.root.resolve("data")
    private val desk by lazy { Desk(Store(data), scope, disk) }
    private val limit = Limit(LimitUnit.Chars, max = 700)
    private val p = Project.new("구름빵집", "", "", limit, listOf(Question.new("지원 동기", limit)))
    private val q = p.questions[0].id

    @After fun close() { screen.close(); disk.close() }

    private fun onScreen(block: suspend () -> Unit) = runBlocking { withContext(screen) { block() } }
    private fun onDisk() = Store(data).load()
    private fun written() = onDisk().projects.singleOrNull()?.question(q)?.content.orEmpty()

    @Test fun `두 문항을 고치고 곧바로 하나를 빼면 그 직전까지 쓴 내용도 남긴다`() {
        val other = Question.new("포부", limit)
        onScreen {
            desk.open()
            desk.put(p.withQuestions(p.questions + other))
            desk.saveNow()
            desk.write(p.id, q, "오늘 쓴 첫 글")
            desk.write(p.id, other.id, "마지막으로 쓴 말")
            desk.removeQuestion(p.id, other.id)
            desk.saveNow()
        }
        assertEquals("오늘 쓴 첫 글", written())
        assertEquals("마지막으로 쓴 말", Store(data).history(p.id, other.id).single().content)
        assertEquals(1, onDisk().projects.single().questions.size)
    }

    @Test fun `쉬지 않고 쓰는 동안에도 저장된다`() {
        onScreen {
            desk.open(); desk.put(p)
            for (n in 1..40) { desk.write(p.id, q, "가".repeat(n)); delay(50) }
        }
        assertTrue("파일에 있는 글: ${written().length}자", written().length >= 10)
    }

    @Test fun `삭제 전 보관을 못하면 본문과 삭제 쪽지를 먼저 쓰지 않는다`() {
        val history = data.resolve("history/${p.id}/$q.jsonl")
        onScreen {
            desk.open()
            desk.put(p)
            desk.saveNow()
            history.mkdirs() // 파일 자리에 임시 폴더를 두어 기록에 실패시킨다.
            desk.write(p.id, q, "아직 저장하지 않은 마지막 줄")
            desk.removeQuestion(p.id, q)
            desk.saveNow()
            assertTrue(desk.trouble)
            assertEquals(1, onDisk().projects.single().questions.size)
            assertTrue(history.delete())
            desk.saveNow()
            assertTrue(!desk.trouble)
        }
        assertTrue(onDisk().projects.single().questions.isEmpty())
        assertEquals("아직 저장하지 않은 마지막 줄", Store(data).history(p.id, q).single().content)
    }

    @Test fun `다른 문항을 이어 쓰다가 저장에 실패해도 삭제 알림이 빠지지 않는다`() {
        val project = p.withQuestions(p.questions + Question.new("포부", limit).write("다음 목표", 1))
        val other = project.questions.last()
        val dir = data.resolve("projects")
        val old = data.resolve("away")
        onScreen {
            desk.open()
            desk.put(project)
            desk.connect("folder-1")
            assertEquals("project.create", desk.notes().single().kind)
            desk.removeQuestion(p.id, other.id)
            desk.write(p.id, q, "이어서 쓴 글")
            assertTrue(dir.renameTo(old))
            dir.writeText("")
            desk.saveNow()
            assertTrue(desk.trouble)
            assertTrue(desk.notes().isEmpty())
            assertTrue(dir.delete() && old.renameTo(dir))
            desk.saveNow()
            val sent = desk.notes()
            assertEquals(1, sent.count { it.kind == "question.trash" })
            assertEquals(1, sent.count { it.kind == "question.content" })
        }
        assertEquals("이어서 쓴 글", written())
        assertEquals(1, onDisk().projects.single().questions.size)
    }

    @Test fun `저장하는 도중에 다른 글을 고쳐도 앞의 글이 빠지지 않는다`() {
        onScreen { desk.open(); desk.put(p) }
        Thread.sleep(700)
        val busy = CountDownLatch(1)
        disk.executor.execute { busy.await() }
        onScreen { desk.write(p.id, q, "구름을 굽습니다"); delay(600); desk.put(Material.new(1).edit("소재", "메모", emptyList(), 2)) }
        busy.countDown(); Thread.sleep(900)
        assertEquals("구름을 굽습니다", written())
        assertEquals("메모", onDisk().materials.single().notes)
    }

    @Test fun `저장하는 도중에 앱을 떠나도 그 글까지 저장한다`() {
        onScreen { desk.open(); desk.put(p) }
        Thread.sleep(700)
        val busy = CountDownLatch(1)
        disk.executor.execute { busy.await() }
        onScreen { desk.write(p.id, q, "구름을 굽습니다"); delay(600) }
        disk.executor.let { Thread { Thread.sleep(300); busy.countDown() }.start() }
        onScreen { desk.saveNow(); assertEquals("구름을 굽습니다", written()) }
    }

    @Test fun `저장하지 못한 글은 더 나중에 쓴 글을 덮지 않는다`() {
        onScreen { desk.open(); desk.put(p) }
        Thread.sleep(700)
        val busy = CountDownLatch(1)
        onScreen {
            // 프로젝트 폴더 자리를 막아 첫 저장만 실패하게 한다.
            disk.executor.execute { busy.await(); data.resolve("projects").renameTo(data.resolve("away")); data.resolve("projects").writeText("") }
            desk.write(p.id, q, "먼저 쓴 글"); delay(600)
            disk.executor.execute { data.resolve("projects").delete(); data.resolve("away").renameTo(data.resolve("projects")) }
            desk.write(p.id, q, "나중에 쓴 글"); delay(600)
        }
        busy.countDown(); Thread.sleep(4500)
        assertEquals("나중에 쓴 글", written())
    }

    @Test fun `지우기 단추를 길게 눌러 지워도 지우기 전의 글이 지난 글에 남는다`() {
        val long = "가".repeat(600)
        onScreen {
            desk.open(); desk.put(p)
            desk.write(p.id, q, long.take(100)); delay(700)
            desk.write(p.id, q, long); delay(700)
            for (n in 59 downTo 0) { desk.write(p.id, q, long.take(n * 10)); delay(30) }
        }
        Thread.sleep(700)
        assertEquals("", written())
        assertTrue(Store(data).history(p.id, q).any { it.content.length >= 500 })
    }
}
