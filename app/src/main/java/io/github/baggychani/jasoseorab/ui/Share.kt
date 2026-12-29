package io.github.baggychani.jasoseorab.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.text
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.core.content.FileProvider
import io.github.baggychani.jasoseorab.core.Project
import java.io.File

/** 안드로이드 13부터는 핸드폰이 복사했다고 직접 알려 준다. 겹치지 않게 그 전 버전에서만 우리가 알린다. */
fun Context.copy(text: String) {
    getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("자소서랍", text))
    if (Build.VERSION.SDK_INT < 33) android.widget.Toast.makeText(this, "복사했어요", android.widget.Toast.LENGTH_SHORT).show()
}

/** 다른 앱에서 아직 읽는 중인 파일을 덮어쓰지 않도록 공유마다 별도 파일을 쓴다. */
internal fun Context.projectShareIntent(
    project: Project,
    format: ExportFormat,
    contentUri: (File, String) -> Uri = { file, name -> FileProvider.getUriForFile(this, "$packageName.files", file, name) },
): Intent {
    val dir = File(cacheDir, "share").apply { mkdirs() }
    val yesterday = System.currentTimeMillis() - 86_400_000L
    dir.listFiles()?.filter { it.isFile && it.lastModified() < yesterday }?.forEach { it.delete() }
    val name = project.exportName(format)
    val file = File.createTempFile("export-", ".${format.extension}", dir)
    file.outputStream().use { project.writeExport(format, it) }
    val uri = contentUri(file, name)
    val send = Intent(Intent.ACTION_SEND).setType(format.mime).putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    send.clipData = ClipData.newRawUri(name, uri)
    return Intent.createChooser(send, name)
}

/** 찾는 말에 노란 색연필을 긋는다. */
fun marked(text: String, query: String): AnnotatedString = buildAnnotatedString {
    append(text)
    for (word in query.split(Regex("\\s+")).filter(String::isNotEmpty)) {
        var at = text.indexOf(word, ignoreCase = true)
        while (at >= 0) { addStyle(SpanStyle(color = Crayon.FixedInk, background = androidx.compose.ui.graphics.Color(0xFFFFD873)), at, at + word.length); at = text.indexOf(word, at + word.length, ignoreCase = true) }
    }
}

@Composable
fun Txt(text: AnnotatedString, style: TextStyle, modifier: Modifier = Modifier, lines: Int = Int.MAX_VALUE) =
    BasicText(remember(text) { keepWords(text) }, modifier.clearAndSetSemantics { this.text = text }, style.copy(color = LocalInk.current), overflow = TextOverflow.Ellipsis, maxLines = lines)
