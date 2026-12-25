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
    private val desk by lazy { Desk(Store(folder.root), scope, disk) }
    private val limit = Limit(LimitUnit.Chars, max = 700)
    private val p = Project.new("구름빵집", "", "", limit, listOf(Question.new("지원 동기", limit)))
    private val q = p.questions[0].id

    @After fun close() { screen.close(); disk.close() }

    private fun onScreen(block: suspend () -> Unit) = runBlocking { withContext(screen) { block() } }
    private fun onDisk() = Store(folder.root).load()
    private fun written() = onDisk().projects.singleOrNull()?.question(q)?.content.orEmpty()

    @Test fun `쉬지 않고 쓰는 동안에도 저장된다`() {
        onScreen {
            desk.open(); desk.put(p)
            for (n in 1..40) { desk.write(p.id, q, "가".repeat(n)); delay(50) }
        }
        assertTrue("파일에 있는 글: ${written().length}자", written().length >= 10)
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
            disk.executor.execute { busy.await(); folder.root.resolve("projects").renameTo(folder.root.resolve("away")); folder.root.resolve("projects").writeText("") }
            desk.write(p.id, q, "먼저 쓴 글"); delay(600)
            disk.executor.execute { folder.root.resolve("projects").delete(); folder.root.resolve("away").renameTo(folder.root.resolve("projects")) }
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
        assertTrue(Store(folder.root).history(p.id, q).any { it.content.length >= 500 })
    }
}
