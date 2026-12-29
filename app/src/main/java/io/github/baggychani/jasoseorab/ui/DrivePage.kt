package io.github.baggychani.jasoseorab.ui

import android.app.PendingIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.baggychani.jasoseorab.Desk
import io.github.baggychani.jasoseorab.PcLink
import io.github.baggychani.jasoseorab.R
import io.github.baggychani.jasoseorab.core.DriveTrouble
import io.github.baggychani.jasoseorab.core.DriveTrouble.Why
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

// 구글 드라이브로 PC와 잇는 종이와, 첫 화면에서 그 종이를 여는 이름표

/** 무슨 일인지와, 무엇을 하면 되는지 */
private fun DriveTrouble.words(): Pair<String, String> = when (why) {
    Why.Offline -> "인터넷에 연결되지 않았어요" to "글은 핸드폰에 저장돼 있어요. 인터넷이 되면 이어서 맞춰요."
    Why.Busy -> "구글 드라이브가 잠시 바빠요" to "글은 핸드폰에 저장돼 있어요. 조금 뒤에 다시 눌러 주세요."
    Why.Login -> "구글에서 다시 허용해 주세요" to "글은 핸드폰에 그대로 있어요. 다시 허용하면 이어서 맞춰요."
    Why.Closed -> "구글 화면이 닫혔어요" to "아직 잇지 않았어요. ‘액세스 차단됨’이 나왔다면, 구글 설정을 만든 계정이 맞는지 봐 주세요."
    Why.Permission -> "허락이 하나 빠졌어요" to "구글 화면에서 두 가지를 모두 체크해 주세요. 하나는 PC의 글을 보는 데, 하나는 핸드폰에서 고친 글을 올리는 데 써요."
    Why.ApiOff -> "구글 설정이 하나 남았어요" to "구글 클라우드에서 ‘Google Drive API’의 ‘사용’을 눌러 주세요. 누른 뒤 몇 분 걸릴 수 있어요."
    Why.Setup -> "구글 설정이 아직 끝나지 않았어요" to "구글 클라우드에 이 앱을 등록하면 바로 연동할 수 있어요. 방금 등록했다면 몇 분 뒤에 다시 눌러 주세요."
    Why.Full -> "구글 드라이브가 가득 찼어요" to "글은 핸드폰에 저장돼 있어요. 드라이브를 비우면 이어서 올려요."
    Why.NoFolder -> "드라이브에서 PC의 글을 찾지 못했어요" to "PC 자소서랍의 ‘기기 연동’에서 구글 드라이브와 이었는지, 같은 계정인지 봐 주세요."
    Why.OtherFolder -> "연동한 PC의 글이 보이지 않아요" to "다른 자소서랍 폴더만 있어요. 그 폴더와 연동하려면 아래의 ‘연결 끊기’를 누르고 다시 연동해 주세요."
    Why.Unsettled -> "PC의 글이 아직 다 올라오지 않았어요" to "잠시 뒤에 다시 맞춰요. 계속 이러면 PC 자소서랍에서 ‘기기 연동’을 봐 주세요."
    Why.Other -> "지금은 연동할 수 없어요" to "글은 모두 핸드폰에 그대로 있어요. 조금 뒤에 다시 눌러 주세요."
}

private fun whenIs(at: Long): String {
    if (System.currentTimeMillis() - at < 60_000) return "방금"
    val time = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault())
    return time.format(DateTimeFormatter.ofPattern(if (time.toLocalDate() == LocalDate.now()) "a h:mm" else "M월 d일 a h:mm", Locale.KOREAN))
}

/** 첫 화면의 PC 그림. 이어짐은 체크, 맞추는 중은 도는 화살표, 문제는 주황 느낌표, 고를 글은 개수, 아직이면 꺼진 화면에 더하기다. */
@Composable
fun LinkPic(link: PcLink, enabled: Boolean, calm: Boolean, modifier: Modifier, onClick: (Rect) -> Unit) {
    val warn = link.linked && (link.account == null || (link.trouble != null && link.trouble?.why !in listOf(Why.Offline, Why.Busy)))
    val busy = link.doing != null
    val asks = if (link.linked && !busy && !warn) link.standing.choosing.size else 0
    val (art, words) = when {
        busy -> R.drawable.pc_busy to "맞추는 중"
        !link.linked -> R.drawable.pc_off to "연동 안 됨"
        warn -> R.drawable.pc_warn to "확인 필요"
        asks > 0 -> R.drawable.pc_on to "고를 글 ${asks}개"
        else -> R.drawable.pc_on to "연동됨"
    }
    Box(modifier.size(58.dp).semantics { contentDescription = "PC 연동, $words" }.press(enabled, "PC 연동 열기", onClick)) {
        Pic(art, Modifier.fillMaxSize())
        if (busy) {
            val turn = if (calm) 0f else rememberInfiniteTransition(label = "맞추는 중").animateFloat(0f, 360f, infiniteRepeatable(tween(1400, easing = LinearEasing)), label = "화살표").value
            // 화면 한가운데. 그림의 (46, 41)이다.
            Pic(R.drawable.pc_turn, Modifier.offset(14.5.dp, 11.6.dp).size(24.dp).rotate(turn))
        }
        if (asks > 0) Number(asks, Modifier.align(Alignment.TopEnd).offset(4.dp, (-4).dp), Crayon.Yellow, 24.dp)
    }
}

@Composable
fun ColumnScope.DrivePage(desk: Desk, link: PcLink) {
    val pages = LocalPages.current
    val google = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { link.answered(it.data) }
    val ask = { screen: PendingIntent -> google.launch(IntentSenderRequest.Builder(screen.intentSender).build()) }
    val doing = link.doing
    val needsAccount = link.linked && link.account == null
    Grab { Txt(if (link.linked && !needsAccount) "PC와 연동되어 있어요" else "PC 연동", hand(29.0), Modifier.semantics { heading() }) }
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 26.dp), Arrangement.spacedBy(12.dp)) {
        if (needsAccount) {
            Txt("PC와 이어서 맞추려면 이전에 쓰던 구글 계정을 골라 주세요. 같은 PC 폴더를 확인한 뒤에 글을 보내요.", plain(16.0, 1.65))
        } else if (link.linked) {
            link.account?.takeIf { it.isNotEmpty() }?.let { Txt("$it 의 구글 드라이브", plain(15.0, weight = 600), color = Crayon.Blue) }
            Txt("PC에서 쓴 글이 여기에 나타나고, 핸드폰에서 고친 글은 PC로 가요. 앱을 열 때마다 알아서 맞춰요.", plain(16.0, 1.65))
        } else {
            Txt("구글 드라이브로 한 번만 연동하면, PC에서 쓴 글이 여기에 나타나고 핸드폰에서 고친 글은 PC로 가요.", plain(16.0, 1.65))
            Txt("PC 자소서랍의 ‘기기 연동’에 쓰는 구글 계정을 골라 주세요.", plain(16.0, 1.65))
            Txt("PC의 글은 보기만 하고, 고친 글은 따로 올려요. 서로 덮어쓰지 않아요.", plain(16.0, 1.65))
        }
        if (link.choices.isNotEmpty() && doing == null) {
            Txt("자소서랍 폴더가 여럿이에요. 어느 것과 연동할까요?", hand(20.0), Modifier.padding(top = 6.dp))
            for (folder in link.choices) StripButton(folder.name, hint = "마지막으로 바뀐 때 ${whenIs(folder.changed)}") { link.choose(folder) }
        } else if (link.linked) {
            // 구글의 허락은 시간이 지나면 끝날 수 있다. 글은 그대로 두고 허락만 다시 받는다.
            if (doing == null && needsAccount) NewButton("구글 계정 고르기") { link.link(ask) }
            else if (doing == null && link.trouble?.why in listOf(Why.Login, Why.Permission, Why.Closed)) NewButton("다시 허용하기") { link.link(ask) }
            else StripButton(if (doing != null) "맞추는 중" else "지금 맞추기", enabled = doing == null, hint = doing ?: if (link.syncedAt > 0) "${whenIs(link.syncedAt)} 맞췄어요" else "아직 맞추지 않았어요") { link.sync() }
        } else NewButton(if (doing != null) "연동하는 중이에요" else "구글 계정으로 연동", enabled = doing == null) { link.link(ask) }
        if (!link.linked && doing != null) Txt(doing, plain(15.0, weight = 700), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = Crayon.Blue)

        link.trouble?.takeIf { doing == null }?.let { trouble ->
            val (what, help) = trouble.words()
            Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(4.dp)) {
                Txt(what, plain(16.0, weight = 700), color = Crayon.Over)
                Txt(help, plain(15.0))
                if (trouble.detail.isNotEmpty()) Txt("알아보는 번호  ${trouble.detail}", plain(13.5), color = Crayon.Soft)
            }
        }
        if (link.linked) {
            val s = link.standing
            if (s.choosing.isNotEmpty()) {
                Told("고를 글 ${s.choosing.size}개", "핸드폰과 PC에서 서로 다르게 고친 글이에요. 눌러서 두 글을 보고 골라 주세요. PC에서 골라도 돼요. 그때까지 둘 다 그대로 있어요.", emptyList())
                for (ask in s.choosing) StripButton(ask.name, hint = listOf(ask.question, ask.label).filter(String::isNotBlank).joinToString(" · "), enabled = doing == null) { pages.open(Page.Choose(ask.key), it) }
            }
            if (s.unsent.isNotEmpty()) Told("아직 올리지 못한 글 ${s.unsent.size}개", if (needsAccount) "핸드폰에 저장해 두었어요." else "핸드폰에 저장돼 있고, 인터넷이 되면 올라가요.", s.unsent)
            if (s.waiting.isNotEmpty()) {
                val how = if (link.pcListens || needsAccount) "드라이브에 올렸어요. PC에서 자소서랍을 열어 주세요." else "드라이브에 올렸어요. PC 자소서랍을 업데이트하고 열어 주세요."
                Told("PC로 가는 글 ${s.waiting.size}개", "$how 보관 상태와 지난 글의 이름·별표는 PC판 1.6.3부터 받아요.", s.waiting)
            }
            var sure by remember { mutableStateOf(false) }
            Link(if (sure) "한 번 더 누르면 연결을 끊어요" else "연결 끊기", Modifier.align(Alignment.End), if (sure) Crayon.Over else Crayon.Soft, doing == null) { if (sure) { link.unlink(); sure = false } else sure = true }
        }
    }
    Acts { Btn(if (link.linked) "닫기" else "나중에", if (link.linked) R.drawable.btn_blue else R.drawable.btn_cream) { pages.close() } }
    LaunchedEffect(Unit) { link.greeted = true }
}

@Composable
private fun Told(title: String, text: String, names: List<String>) = Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
    Txt(title, hand(20.0), Modifier.padding(bottom = TitleInfoGap))
    Txt(text, plain(15.0))
    if (names.isNotEmpty()) Txt(names.take(8).joinToString("\n") { "• $it" } + if (names.size > 8) "\n• 그 밖의 ${names.size - 8}개" else "",
        plain(15.0, weight = 600), Modifier.padding(top = 4.dp), color = Crayon.Blue)
}
