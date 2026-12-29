package io.github.baggychani.jasoseorab.ui

import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.AbsoluteSizeSpan
import android.text.style.StyleSpan
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import io.github.baggychani.jasoseorab.R
import io.github.baggychani.jasoseorab.core.Project
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.OutputStream
import java.util.Locale

internal enum class ExportFormat(val mime: String) {
    PDF("application/pdf"), TXT("text/plain");

    val extension get() = name.lowercase()
}

@Composable
internal fun ProjectExportDialog(project: Project, dismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var format by rememberSaveable(project.id) { mutableStateOf(ExportFormat.PDF) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }

    fun export(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        failed = false
        scope.launch {
            try {
                action()
                dismiss()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failed = true
            } finally {
                busy = false
            }
        }
    }

    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(format.mime)) { uri ->
        if (uri != null) export {
            withContext(Dispatchers.IO) {
                checkNotNull(context.contentResolver.openOutputStream(uri)).use { project.writeExport(format, it) }
            }
            Toast.makeText(context, "지원서를 저장했어요", Toast.LENGTH_SHORT).show()
        }
    }
    Dialog(onDismissRequest = { if (!busy) dismiss() }) {
        Column(Modifier.fillMaxWidth().art(R.drawable.card).verticalScroll(rememberScrollState())
            .padding(horizontal = 22.dp, vertical = 18.dp)) {
            Txt("파일로 내보내기", plain(19.0, 1.4, 700), Modifier.semantics { heading() })
            Txt("모든 문항과 작성한 답변을 담아요.", plain(14.5),
                Modifier.padding(top = 6.dp, bottom = 14.dp), color = Crayon.Soft)
            Choices(ExportFormat.entries, format, { it.name }, columns = 2) { if (!busy) format = it }
            if (failed) Txt("파일을 만들지 못했어요. 다시 시도해 주세요.", plain(14.0),
                Modifier.padding(top = 8.dp), color = Crayon.Over)
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), Arrangement.SpaceBetween) {
                Link("취소", color = Crayon.Soft, enabled = !busy, onClick = dismiss)
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Link("공유", enabled = !busy) {
                        export {
                            val chooser = withContext(Dispatchers.IO) { context.projectShareIntent(project, format) }
                            context.startActivity(chooser)
                        }
                    }
                    Link(if (busy) "준비 중" else "저장", enabled = !busy) {
                        try {
                            save.launch(project.exportName(format))
                        } catch (_: android.content.ActivityNotFoundException) {
                            failed = true
                        }
                    }
                }
            }
        }
    }
}

internal fun Project.exportName(format: ExportFormat): String {
    val stem = name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ").trim().take(60)
        .trimEnd { it.isHighSurrogate() || it == '.' || it == ' ' }.ifBlank { "지원서" }
    return "$stem.${format.extension}"
}

private enum class ExportPart(val size: Int = 0) { Title(17), Question(13), Text, Answer }

/** 두 형식에 같은 내용을 담는다. 메모, 첨삭, 지난 글 등은 제출할 글에 넣지 않는다. */
private fun Project.exportParts(append: (text: String, part: ExportPart) -> Unit) {
    append(name, ExportPart.Title)
    if (role.isNotBlank()) append("\n$role", ExportPart.Text)
    questions.forEachIndexed { i, q ->
        append("\n\n", ExportPart.Text)
        append(if (q.title.isBlank()) "${i + 1}번 문항" else "${i + 1}. ${q.title}", ExportPart.Question)
        if (q.prompt.isNotBlank() && q.prompt != q.title) append("\n${q.prompt}", ExportPart.Text)
        if (q.content.isNotEmpty()) {
            append("\n\n", ExportPart.Text)
            append(q.content, ExportPart.Answer)
        }
    }
}

internal fun Project.writeExport(format: ExportFormat, output: OutputStream) {
    when (format) {
        ExportFormat.TXT -> exportParts { text, _ -> output.write(text.toByteArray(Charsets.UTF_8)) }
        ExportFormat.PDF -> writePdf(output)
    }
}

private fun Project.writePdf(output: OutputStream) {
    val document = PdfDocument()
    try {
        val layout = pdfLayout()
        layout.pageLines().forEachIndexed { pageIndex, lines ->
            val page = document.startPage(PdfDocument.PageInfo.Builder(PageWidth, PageHeight, pageIndex + 1).create())
            try {
                val top = layout.getLineTop(lines.first)
                val bottom = layout.getLineTop(lines.last + 1)
                page.canvas.translate(Margin.toFloat(), (Margin - top).toFloat())
                page.canvas.clipRect(-Margin, top, PageWidth - Margin, bottom)
                layout.draw(page.canvas)
            } finally {
                document.finishPage(page)
            }
        }
        document.writeTo(output)
    } finally {
        document.close()
    }
}

// A4, 단위는 1/72인치. 핸드폰의 화면 크기나 글자 배율과 무관하다.
private const val PageWidth = 595
private const val PageHeight = 842
private const val Margin = 48

private class QuestionBlock(val answerStart: Int)

internal fun Project.pdfLayout(): StaticLayout {
    val text = SpannableStringBuilder()
    var questionStart = 0
    exportParts { part, kind ->
        val start = text.length
        text.append(part.replace("\r\n", "\n").replace('\r', '\n'))
        if (kind == ExportPart.Question) questionStart = start
        if (kind == ExportPart.Answer) text.setSpan(QuestionBlock(start), questionStart, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        if (kind.size > 0) {
            text.setSpan(AbsoluteSizeSpan(kind.size), start, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            text.setSpan(StyleSpan(Typeface.BOLD), start, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }
    val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 11.5f
        textLocale = Locale.KOREAN
    }
    return StaticLayout.Builder.obtain(text, 0, text.length, paint, PageWidth - 2 * Margin)
        .setUseLineSpacingFromFallbacks(true).setLineSpacing(4f, 1f).build()
}

/** 짧은 문항은 제목부터 답변 첫 두 줄까지 묶되, 긴 설명은 원래대로 나눈다. */
private fun StaticLayout.keepQuestion(first: Int, end: Int): Int {
    val spans = text as? Spanned ?: return end
    val block = spans.getSpans(getLineStart(end - 1), getLineEnd(end - 1), QuestionBlock::class.java)
        .firstOrNull() ?: return end
    val title = getLineForOffset(spans.getSpanStart(block))
    val answer = getLineForOffset(block.answerStart)
    val last = getLineForOffset(spans.getSpanEnd(block) - 1)
    return if (title > first && answer - title <= 5 && end <= minOf(answer + 1, last)) title else end
}

/** 한글 줄바꿈과 글꼴별 높이를 반영해 온전한 줄 단위로만 쪽을 넘긴다. */
internal fun StaticLayout.pageLines(): Sequence<IntRange> = sequence {
    var first = 0
    while (first < lineCount) {
        val bottom = getLineTop(first) + PageHeight - 2 * Margin
        var end = first + 1
        while (end < lineCount && getLineTop(end + 1) <= bottom) end++
        if (end < lineCount) end = keepQuestion(first, end)
        yield(first until end)
        first = end
    }
}
