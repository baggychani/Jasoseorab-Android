package io.github.baggychani.jasoseorab

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import io.github.baggychani.jasoseorab.core.Limit
import io.github.baggychani.jasoseorab.core.Project
import io.github.baggychani.jasoseorab.core.Question
import io.github.baggychani.jasoseorab.ui.ExportFormat
import io.github.baggychani.jasoseorab.ui.exportName
import io.github.baggychani.jasoseorab.ui.pageLines
import io.github.baggychani.jasoseorab.ui.pdfLayout
import io.github.baggychani.jasoseorab.ui.projectShareIntent
import io.github.baggychani.jasoseorab.ui.writeExport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class)
class ProjectExportTest {
    private fun sample(answer: String) = Project.new("달빛/서점", "책방지기", "", Limit(), listOf(
        Question.new("지원 동기", Limit(), "어떤 책방을 만들고 싶나요?")
            .edit(memo = "내부 메모").write(answer, 1L),
        Question.new("", Limit(), "아직 비어 있는 문항"),
        Question.new("마지막 문항", Limit(), "마지막 문항").write("마지막 답변", 2L)
    ))

    private fun Project.txt() = ByteArrayOutputStream().also { writeExport(ExportFormat.TXT, it) }
        .toByteArray().toString(Charsets.UTF_8)

    @Test fun `두 형식은 빈 문항까지 순서대로 담고 메모는 내보내지 않는다`() {
        val project = sample("  첫 문단\n\n  다음 문단 📖")
        val expected = "달빛/서점\n책방지기\n\n1. 지원 동기\n어떤 책방을 만들고 싶나요?\n\n" +
            "  첫 문단\n\n  다음 문단 📖\n\n2번 문항\n아직 비어 있는 문항\n\n3. 마지막 문항\n\n마지막 답변"
        assertEquals(expected, project.txt())
        assertEquals(expected, project.pdfLayout().text.toString())
        assertEquals("달빛 서점.pdf", project.exportName(ExportFormat.PDF))
        assertEquals("달빛 서점.txt", project.exportName(ExportFormat.TXT))
        assertEquals(listOf("application/pdf", "text/plain"), ExportFormat.entries.map { it.mime })
    }

    @Test fun `띄어쓰기 없는 긴 한글 답변을 줄 단위로 넘겨도 마지막 답변까지 보존한다`() {
        val project = sample("작은책방을만들고싶습니다".repeat(1200) + "\r\n마지막 줄")
        val layout = project.pdfLayout()
        val pages = layout.pageLines().toList()
        assertTrue(pages.size > 2)
        val whole = pages.joinToString("") { lines ->
            assertTrue(layout.getLineTop(lines.last + 1) - layout.getLineTop(lines.first) <= 842 - 2 * 48)
            layout.text.subSequence(layout.getLineStart(lines.first), layout.getLineEnd(lines.last))
        }
        assertEquals(project.txt().replace("\r\n", "\n"), whole)
    }

    @Test fun `쪽 끝의 문항 제목은 짧은 설명과 답변 첫 두 줄까지 함께 넘긴다`() {
        val next = Question.new("모임 운영", Limit(), "어떻게 이끌었나요?").write("첫 줄\n둘째 줄\n셋째 줄", 1L)
        fun layout(count: Int) = sample("").withQuestions(listOf(
            Question.new("시작", Limit()).write("책방\n".repeat(count), 1L), next
        )).pdfLayout()
        val probe = layout(80)
        val pageEnd = probe.pageLines().first().last
        val answer = probe.getLineForOffset(probe.text.indexOf("첫 줄"))
        // 앞 문항의 분량을 조절해 다음 답변의 첫 줄이 첫 쪽 맨 아래에 걸리도록 한다.
        val layout = layout(80 + pageEnd - answer)
        val title = layout.getLineForOffset(layout.text.indexOf("2. 모임 운영"))
        val second = layout.getLineForOffset(layout.text.indexOf("둘째 줄"))
        val pages = layout.pageLines().toList()
        assertEquals(title, pages[1].first)
        assertTrue(second in pages[1])
        assertEquals((0 until layout.lineCount).toList(), pages.flatMap { it.toList() })
    }

    @Test fun `같은 지원서를 다시 공유해도 이전 파일과 새 답변이 섞이지 않는다`() {
        val app = RuntimeEnvironment.getApplication()
        // 같은 authority라도 Robolectric의 앱 경로는 시험마다 달라진다.
        Robolectric.setupContentProvider(FileProvider::class.java)
        fun share(answer: String): Uri {
            // Windows에서는 FileProvider가 경계로 쓰는 '/'와 실제 파일 구분자가 다르다.
            val chooser = if (File.separatorChar != '\\') app.projectShareIntent(sample(answer), ExportFormat.TXT)
            else app.projectShareIntent(sample(answer), ExportFormat.TXT) { file, name ->
                assertEquals(File(app.cacheDir, "share").canonicalFile, file.canonicalFile.parentFile)
                assertEquals("달빛 서점.txt", name)
                val uri = Uri.Builder().scheme("content").authority("${app.packageName}.files")
                    .appendPath("share").appendPath(file.name).build()
                shadowOf(app.contentResolver).registerInputStreamSupplier(uri) { file.inputStream() }
                uri
            }
            val send = checkNotNull(chooser.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java))
            assertEquals(Intent.ACTION_SEND, send.action)
            assertEquals("text/plain", send.type)
            assertTrue(send.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
            val uri = checkNotNull(send.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java))
            assertEquals(uri, send.clipData?.getItemAt(0)?.uri)
            return uri
        }
        val first = share("첫 답변")
        val second = share("다시 쓴 답변")
        assertNotEquals(first, second)
        fun read(uri: Uri) = checkNotNull(app.contentResolver.openInputStream(uri)).bufferedReader().use { it.readText() }
        assertEquals(sample("첫 답변").txt(), read(first))
        assertEquals(sample("다시 쓴 답변").txt(), read(second))
    }
}
