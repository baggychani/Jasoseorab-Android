package io.github.baggychani.jasoseorab.ui

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import io.github.baggychani.jasoseorab.Desk
import io.github.baggychani.jasoseorab.PcLink
import io.github.baggychani.jasoseorab.R
import io.github.baggychani.jasoseorab.Toast
import io.github.baggychani.jasoseorab.core.ImportResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate

// 글을 파일 하나로 백업하고, 그 파일에서 되살리는 종이

private const val BACKED_UP = "backedUpAt"

private fun Context.nameOf(uri: Uri) = runCatching {
    contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
}.getOrNull().orEmpty()

@Composable
fun ColumnScope.BackupPage(desk: Desk, link: PcLink) {
    val pages = LocalPages.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val kept = remember { context.getSharedPreferences("room", Context.MODE_PRIVATE) }
    var last by remember { mutableLongStateOf(kept.getLong(BACKED_UP, 0L)) }
    var doing by remember { mutableStateOf("") }
    var picked by remember { mutableStateOf<Uri?>(null) }
    var result by remember { mutableStateOf<Result<ImportResult>?>(null) }
    val idle = doing.isEmpty()
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        doing = "백업하고 있어요"; result = null
        scope.launch {
            val done = desk.exportBackup { context.contentResolver.openOutputStream(uri) }
            if (done) { last = System.currentTimeMillis(); kept.edit { putLong(BACKED_UP, last) } }
            doing = ""
            desk.toast = Toast(if (done) "백업 파일을 만들었어요" else "백업 파일을 만들지 못했어요")
        }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { picked = it }
    fun restore(uri: Uri) {
        doing = "되살리고 있어요"; result = null
        scope.launch {
            result = runCatching {
                val copy = File.createTempFile("import-", ".zip", context.cacheDir)
                try {
                    withContext(Dispatchers.IO) { context.contentResolver.openInputStream(uri)!!.use { input -> copy.outputStream().use(input::copyTo) } }
                    link.importBackup(copy).getOrThrow()
                } finally { copy.delete() }
            }
            doing = ""
        }
    }

    Grab(PaddingValues(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 16.dp)) {
        Txt("백업", hand(28.0), Modifier.fillMaxWidth().semantics { heading() }, align = TextAlign.Center)
        val state = doing.ifEmpty { if (last > 0) "마지막 백업: ${whenIs(last)}" else "" }
        if (state.isNotEmpty()) Txt(state, plain(14.0, 1.4), Modifier.fillMaxWidth().padding(top = TitleInfoGap).semantics { liveRegion = LiveRegionMode.Polite }, color = Crayon.Soft, align = TextAlign.Center)
    }
    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 22.dp), Arrangement.spacedBy(14.dp)) {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), Arrangement.spacedBy(12.dp)) {
            Way("백업하기", R.drawable.keep_in, idle, Modifier.weight(1f)) { save.launch("자소서랍 핸드폰 백업 ${LocalDate.now()}.zip") }
            Way("되살리기", R.drawable.keep_out, idle, Modifier.weight(1f)) { pick.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) }
        }
        result?.let { Restored(it, link) }
    }
    if (desk.hasSamples) Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 18.dp, bottom = 22.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Link("예시 지우기", color = Crayon.Soft, enabled = idle) { desk.clearSamples() }
        Row(Modifier.width(150.dp)) { Btn("닫기", R.drawable.btn_blue) { pages.close() } }
    } else Column(Modifier.padding(top = 10.dp)) { Acts { Btn("닫기", R.drawable.btn_blue) { pages.close() } } }
    // 지금 글이 어떻게 되는지는 파일을 고른 뒤, 정하는 순간에만 알려 준다.
    picked?.let { uri -> ConfirmRestore(remember(uri) { context.nameOf(uri) }, { picked = null }) { picked = null; restore(uri) } }
}

/** 핸드폰에서 상자로, 상자에서 핸드폰으로. 글이 가는 쪽을 그림으로 보여 준다. */
@Composable
private fun Way(text: String, @DrawableRes art: Int, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) =
    Column(modifier.fillMaxHeight().press(enabled) { onClick() }.wrapArt(R.drawable.note_cream).padding(start = 12.dp, end = 12.dp, top = 14.dp, bottom = 16.dp).alpha(if (enabled) 1f else .4f),
        Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
        Pic(art, Modifier.fillMaxWidth().aspectRatio(420f / 340f))
        FitTxt(text, hand(23.0, 1.1), color = Crayon.Ink)
    }

@Composable
private fun Restored(result: Result<ImportResult>, link: PcLink) = Column(Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
    val pages = LocalPages.current
    val done = result.getOrNull()
    if (done == null) {
        Txt("되살리지 못했어요", plain(16.0, 1.4, 700), color = Crayon.Over, align = TextAlign.Center)
        val why = result.exceptionOrNull()?.message.orEmpty()
        if (why.isNotEmpty()) Txt(why, plain(14.5, 1.5), color = Crayon.Soft, align = TextAlign.Center)
        return@Column
    }
    val parts = listOfNotNull(
        done.added.takeIf { it > 0 }?.let { "넣은 글 ${it}개" },
        done.updated.takeIf { it > 0 }?.let { "바뀐 글 ${it}개" },
        done.removed.takeIf { it > 0 }?.let { "휴지통으로 옮긴 글 ${it}개" },
        done.restoredTrash.takeIf { it > 0 }?.let { "휴지통 ${it}개" },
        done.restoredVersions.takeIf { it > 0 }?.let { "지원서 사본 ${it}개" },
    )
    Txt(if (parts.isEmpty() && done.conflicts.isEmpty()) "이미 모두 들어 있어요" else "되살렸어요", plain(16.0, 1.4, 700), color = Crayon.Blue, align = TextAlign.Center)
    if (parts.isNotEmpty()) Txt(parts.joinToString(" · "), plain(14.5, 1.5), color = Crayon.Soft, align = TextAlign.Center)
    if (done.conflicts.isNotEmpty()) {
        Txt("서로 다른 글 ${done.conflicts.size}개는 핸드폰의 글을 그대로 두었어요. 백업의 글은 답변의 ‘지난 글’이나 따로 만든 소재에 있어요.", plain(14.5, 1.5), Modifier.padding(top = 6.dp))
        Txt(done.conflicts.joinToString("\n") { listOf(it.name, it.question).filter(String::isNotBlank).joinToString(" · ", "• ") }, plain(14.5, 1.5), Modifier.fillMaxWidth(), color = Crayon.Blue)
    }
    if (link.linked && link.account == null) StripButton("PC 연동 이어 하기", Modifier.padding(top = 8.dp), hint = "이전에 쓰던 구글 계정을 골라 주세요") { pages.open(Page.Drive, it) }
}
