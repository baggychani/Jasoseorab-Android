package io.github.baggychani.jasoseorab

import android.app.Application
import android.content.Intent
import io.github.baggychani.jasoseorab.core.DriveTrouble
import io.github.baggychani.jasoseorab.core.FakeDrive
import io.github.baggychani.jasoseorab.core.Limit
import io.github.baggychani.jasoseorab.core.Project
import io.github.baggychani.jasoseorab.core.Question
import io.github.baggychani.jasoseorab.core.Store
import io.github.baggychani.jasoseorab.core.stringify
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class PcLinkBackupTest {
    @get:Rule val folder = TemporaryFolder()
    private var now = 1_800_000_000_000L
    private val q = Question.new("지원 동기", Limit()).write("빵을 구웠어요", now)
    private val p = Project.new("달빛빵집", "제빵", "", Limit(), listOf(q))
    private val store by lazy { Store(File(folder.root, "new/data"), { now }) }

    private fun FakeDrive.marker(id: String) {
        put("Jasoseorab/jasoseorab.storage.json", """{"app":"Jasoseorab","version":1,"id":"$id"}""")
    }

    private fun withDrive(test: suspend (FakeDrive, PcLink, Desk) -> Unit) = FakeDrive().use { drive ->
        runBlocking {
            val login = object : Login {
                override suspend fun ask(account: String?, pick: Boolean): Login.Answer {
                    if (account == null) check(pick)
                    return Login.Answer.Key(drive.token)
                }
                override fun read(data: Intent?) = Login.Answer.Key(drive.token)
                override suspend fun forget(token: String) = Unit
            }
            val desk = Desk(store, this)
            val link = PcLink(RuntimeEnvironment.getApplication(), desk, this, login)
            link.host = drive.host
            link.editing = { false }
            desk.open()
            link.open()
            drive.marker("A")
            test(drive, link, desk)
        }
    }

    private suspend fun PcLink.match() {
        link { error("구글 화면") }.join()
        assertNull(trouble)
    }

    @Test fun `백업을 넣자마자 연결과 대기 글이 보이고 같은 PC의 계정을 고른 뒤에 보낸다`() = withDrive { drive, link, desk ->
        val old = Store(File(folder.root, "old/data"))
        old.connect("A")
        old.save(p)
        val note = old.writeNotes().single()
        val file = folder.newFile()
        file.outputStream().use(old::exportBackup)
        assertFalse(link.linked)
        link.importBackup(file).getOrThrow()
        assertTrue(link.linked)
        assertEquals("A", desk.connection()!!.folderId)
        assertEquals(listOf(p.name), link.standing.unsent)
        assertTrue(link.sendOnly())
        assertTrue(drive.requests.isEmpty())

        drive.marker("B")
        link.link { error("구글 화면") }.join()
        assertEquals(DriveTrouble.Why.OtherFolder, link.trouble?.why)
        assertNull(link.account)
        assertTrue(drive.within("Jasoseorab-Phone").isEmpty())
        drive.marker("A")
        link.match()
        assertEquals("kongi@example.com", link.account)
        assertTrue(drive.within("Jasoseorab-Phone").single().text.contains(note.id))
        assertEquals(listOf(p.name), link.standing.waiting)
    }

    @Test fun `화면 없이 올릴 때도 드라이브 폴더를 확인하고 맞을 때만 전송한다`() = withDrive { drive, link, desk ->
        link.match()
        desk.put(p)
        drive.marker("B")
        assertTrue(link.sendOnly())
        assertTrue(drive.within("Jasoseorab-Phone").isEmpty())
        drive.marker("A")
        assertTrue(link.sendOnly())
        assertEquals(1, drive.within("Jasoseorab-Phone").size)
        assertNull(link.doing)
    }

    @Test fun `PC 폴더를 고르는 사이에 그 폴더가 바뀌면 보내지 않는다`() = withDrive { drive, link, desk ->
        drive.put("자소서데이터/jasoseorab.storage.json", """{"app":"Jasoseorab","version":1,"id":"B"}""")
        desk.put(p)
        link.match()
        val chosen = link.choices.single { it.id == "A" }
        drive.marker("C")
        link.choose(chosen).join()
        assertFalse(link.linked)
        assertNull(desk.connection())
        assertTrue(drive.within("Jasoseorab-Phone").isEmpty())
        assertEquals(p.name, desk.project(p.id)!!.name)
    }

    @Test fun `아직 저장하지 못한 글이 있으면 백업을 만들거나 다른 글을 넣지 않는다`() = withDrive { _, link, desk ->
        val old = Store(File(folder.root, "old/data"))
        old.connect("A")
        old.save(p.edit(role = "백업에 있던 일"))
        val file = folder.newFile()
        file.outputStream().use(old::exportBackup)
        val blocked = File(folder.root, "new/data/projects")
        blocked.parentFile!!.mkdirs()
        blocked.writeText("시험 중 폴더를 만들 수 없게 함")
        desk.put(p)
        try {
            assertFalse(desk.exportBackup { ByteArrayOutputStream() })
            assertTrue(link.importBackup(file).isFailure)
            assertFalse(link.linked)
            assertEquals(p.role, desk.project(p.id)!!.role)
        } finally {
            blocked.delete()
            desk.saveNow()
        }
        assertEquals(p.role, store.load().projects.single().role)
    }

    @Test fun `저장된 연결과 쪽지가 다르면 어느 경로로도 전송하지 않는다`() = withDrive { drive, link, desk ->
        link.match()
        desk.put(p)
        desk.notes()
        val queue = File(folder.root, "new/notes/project-${p.id}.json")
        queue.writeText(queue.readText().replace("\"A\"", "\"B\""))
        assertEquals("B", store.openNotes().single().folderId)
        assertTrue(link.sendOnly())
        link.link { error("구글 화면") }.join()
        assertTrue(drive.within("Jasoseorab-Phone").isEmpty())
        assertEquals(listOf(p.name), link.standing.unsent)
    }

    @Test fun `처리 결과만 먼저 온 뒤 드라이브의 글이 그대로여도 대기 기한을 확인한다`() = withDrive { drive, link, _ ->
        drive.put("Jasoseorab/projects/${p.id}.json", p.json.stringify())
        link.match()
        store.rememberAnswer(p.id, q.id, q.content, "첫 글")
        link.match()
        val sent = store.openNotes().single()
        drive.put("Jasoseorab/history/phone-notes/2027-01.jsonl",
            """{"id":"${sent.id}","result":"applied","t":$now,"markRevision":1,"mark":{"id":"pc1","name":"첫 글","starred":false}}""")
        link.match()
        assertEquals(listOf(p.name), link.standing.waiting)
        now += 86_400_001L
        link.match()
        assertTrue(link.standing.waiting.isEmpty())
        assertTrue(store.openNotes().isEmpty())
        assertEquals(1, drive.within("Jasoseorab-Phone").size)
    }
}
