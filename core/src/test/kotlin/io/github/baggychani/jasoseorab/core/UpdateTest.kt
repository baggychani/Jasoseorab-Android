package io.github.baggychani.jasoseorab.core

import io.github.baggychani.jasoseorab.core.UpdateTrouble.Why
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** 새 버전을 알아보고 받기. 받은 파일이 올려 둔 것과 조금이라도 다르면 설치까지 가지 않아야 한다. */
class UpdateTest {
    @get:Rule val folder = TemporaryFolder()
    private val hub = FakeHub()
    private val updates = Updates(hub.host)
    private val dir get() = File(folder.root, "update")
    private val apk = ByteArray(300_000) { (it * 31).toByte() }

    @After fun close() = hub.close()
    private fun trouble(work: () -> Unit) = assertThrows(UpdateTrouble::class.java) { work() }.why

    @Test fun `올려 둔 것이 없으면 조용히 넘어간다`() = assertNull(updates.latest())

    @Test fun `새 버전을 알아보고 끝까지 받는다`() {
        hub.publish("0.3.0", 3, apk)
        val release = updates.latest()!!
        assertEquals("0.3.0" to 3, release.version to release.code)
        assertEquals("구름을 더 푹신하게", release.news.single().title)
        val seen = mutableListOf<Long>()
        val file = updates.download(release, dir) { done, _ -> seen += done }
        assertEquals("Jasoseorab-0.3.0.apk", file.name)
        assertArrayEquals(apk, file.readBytes())
        assertEquals(apk.size.toLong(), seen.last())
        // 이미 받아 둔 파일은 다시 받지 않는다.
        val asked = hub.requests.size
        assertEquals(file, updates.download(release, dir))
        assertEquals(asked, hub.requests.size)
        assertTrue(hub.requests.all { it.startsWith("GET ") })
    }

    @Test fun `글 저장을 기다렸다가 설치를 다시 누르면 받아 둔 파일도 다시 확인한다`() {
        hub.publish("0.3.0", 3, apk)
        val release = updates.latest()!!
        val file = updates.download(release, dir)
        file.writeBytes(apk.clone().also { it[0] = 1 })
        assertNull(updates.kept(release, dir))
        assertArrayEquals(apk, updates.download(release, dir).readBytes())
    }

    @Test fun `받다가 끊기면 아무것도 남기지 않고, 다시 누르면 받는다`() {
        hub.publish("0.3.0", 3, apk); hub.cut = 1000
        val release = updates.latest().let { hub.cut = null; updates.latest()!! }
        hub.cut = 100_000
        assertEquals(Why.Offline, trouble { updates.download(release, dir) })
        assertTrue(dir.listFiles().orEmpty().isEmpty())
        hub.cut = null
        assertArrayEquals(apk, updates.download(release, dir).readBytes())
    }

    @Test fun `내용이 다르거나 모르는 곳으로 넘기면 설치하지 않는다`() {
        hub.publish("0.3.0", 3, apk, sha256 = "0".repeat(64))
        assertEquals(Why.Broken, trouble { updates.download(updates.latest()!!, dir) })
        hub.publish("0.3.0", 3, apk)
        val release = updates.latest()!!
        hub.assets["v0.3.0/Jasoseorab-0.3.0.apk"] = apk + 1
        assertEquals(Why.Broken, trouble { updates.download(release, dir) })
        hub.elsewhere = "https://example.com/Jasoseorab-0.3.0.apk"
        assertEquals(Why.Broken, trouble { updates.download(release, dir) })
        assertTrue(dir.listFiles().orEmpty().isEmpty())
    }

    @Test fun `모양이 다른 소식 파일은 믿지 않는다`() {
        hub.publish("0.3.0", 3, apk)
        fun note(change: (String) -> String) { hub.assets["v0.3.0/update.json"] = change(hub.assets.getValue("v0.3.0/update.json").toString(Charsets.UTF_8)).toByteArray() }
        note { it.replace("0.3.0", "../../0.3.0") }
        assertEquals(Why.Broken, trouble { updates.latest() })
        note { "<html>" }
        assertEquals(Why.Broken, trouble { updates.latest() })
    }

    @Test fun `인터넷이 없으면 그렇다고 알려 준다`() {
        hub.close()
        assertEquals(Why.Offline, trouble { updates.latest() })
    }

    @Test fun `건너뛴 버전의 바뀐 점까지 새것부터 보여 준다`() {
        val changes = """[{"version":"0.4.0","code":4,"items":[{"title":"넷","text":""}]},{"version":"0.2.0","code":2,"items":[{"title":"둘","text":""}]},{"version":"0.3.0","code":3,"items":[{"title":"셋","text":""}]}]"""
        assertEquals(listOf("넷", "셋"), newsAfter(changes, 2).map { it.title })
        assertEquals(emptyList<News>(), newsAfter(changes, 4))
    }
}
