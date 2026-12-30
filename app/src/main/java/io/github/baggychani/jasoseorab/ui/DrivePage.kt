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
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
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

/** 무슨 일인지와, 무엇을 하면 되는지. 한눈에 읽히게 한 줄씩만 적는다. */
private fun DriveTrouble.words(): Pair<String, String> = when (why) {
    Why.Offline -> "인터넷에 연결되지 않았어요" to "인터넷이 되면 자동으로 동기화해요"
    Why.Busy -> "구글 드라이브가 잠시 바빠요" to "조금 뒤에 다시 눌러 주세요"
    Why.Login -> "구글에서 다시 허용해 주세요" to "글은 핸드폰에 그대로 있어요"
    Why.Closed -> "구글 화면이 닫혔어요" to "‘액세스 차단됨’이 나왔다면 구글 설정을 만든 계정인지 확인해 주세요"
    Why.Permission -> "허락이 하나 빠졌어요" to "구글 화면에서 두 가지를 모두 체크해 주세요"
    Why.ApiOff -> "구글 설정이 하나 남았어요" to "구글 클라우드에서 ‘Google Drive API’를 켜 주세요. 몇 분 걸릴 수 있어요"
    Why.Setup -> "구글 설정이 아직 끝나지 않았어요" to "구글 클라우드에 이 앱을 등록해 주세요. 방금 등록했다면 몇 분 걸려요"
    Why.Full -> "구글 드라이브가 가득 찼어요" to "드라이브를 비우면 이어서 올라가요"
    Why.NoFolder -> "드라이브에서 PC의 글을 찾지 못했어요" to "PC 자소서랍의 ‘기기 연동’과 같은 계정인지 확인해 주세요"
    Why.OtherFolder -> "연동한 PC의 글이 보이지 않아요" to "다른 폴더와 연동하려면 ‘연동 해제’를 누르고 다시 연동해 주세요"
    Why.Unsettled -> "PC의 글이 아직 다 올라오지 않았어요" to "잠시 뒤에 자동으로 다시 동기화해요"
    Why.Other -> "지금은 연동할 수 없어요" to "조금 뒤에 다시 눌러 주세요"
}

internal fun whenIs(at: Long): String {
    if (System.currentTimeMillis() - at < 60_000) return "방금 전"
    val time = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault())
    return time.format(DateTimeFormatter.ofPattern(if (time.toLocalDate() == LocalDate.now()) "오늘 a h:mm" else "M월 d일 a h:mm", Locale.KOREAN))
}

/** 첫 화면의 PC 그림. 이어짐은 체크, 맞추는 중은 도는 화살표, 문제는 주황 느낌표, 고를 글은 개수, 아직이면 꺼진 화면에 더하기다. */
@Composable
fun LinkPic(link: PcLink, enabled: Boolean, calm: Boolean, modifier: Modifier, onClick: (Rect) -> Unit) {
    val warn = link.linked && (link.account == null || (link.trouble != null && link.trouble?.why !in listOf(Why.Offline, Why.Busy)))
    val busy = link.doing != null
    val asks = if (link.linked && !busy && !warn) link.standing.choosing.size else 0
    val (art, words) = when {
        busy -> R.drawable.pc_busy to "동기화 중"
        !link.linked -> R.drawable.pc_off to "연동 안 됨"
        warn -> R.drawable.pc_warn to "확인 필요"
        asks > 0 -> R.drawable.pc_on to "고를 글 ${asks}개"
        else -> R.drawable.pc_on to "연동됨"
    }
    Box(modifier.size(58.dp).semantics { contentDescription = "PC 연동, $words" }.press(enabled, "PC 연동 열기", onClick)) {
        Pic(art, Modifier.fillMaxSize())
        if (busy) {
            val turn = if (calm) 0f else rememberInfiniteTransition(label = "동기화 중").animateFloat(0f, 360f, infiniteRepeatable(tween(1400, easing = LinearEasing)), label = "화살표").value
            // 화면 한가운데. 그림의 (46, 41)이다.
            Pic(R.drawable.pc_turn, Modifier.offset(14.5.dp, 11.6.dp).size(24.dp).rotate(turn))
        }
        if (asks > 0) Number(asks, Modifier.align(Alignment.TopEnd).offset(4.dp, (-4).dp), Crayon.Yellow, 24.dp)
    }
}

@Composable
private fun turning(calm: Boolean) = if (calm) 0f else rememberInfiniteTransition(label = "동기화 중")
    .animateFloat(0f, 360f, infiniteRepeatable(tween(1400, easing = LinearEasing)), label = "화살표").value

/** 구글이 나누어 주는 로고는 크기만 바꾸고 색과 모양은 그대로 둔다. */
@Composable
private fun DriveLogo(size: Dp) = Image(painterResource(R.drawable.google_drive), "Google Drive", Modifier.size(size))

/** 구글 로그인 버튼. 흰 바탕과 회색 테두리는 구글이 정한 모양이다. */
@Composable
private fun GoogleButton(text: String, enabled: Boolean = true, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().height(54.dp).press(enabled) { onClick() }
        .background(Color.White, RoundedCornerShape(27.dp)).border(1.dp, Color(0xFF747775), RoundedCornerShape(27.dp)),
    Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), Alignment.CenterVertically,
) {
    Image(painterResource(R.drawable.google_g), null, Modifier.size(22.dp), alpha = if (enabled) 1f else .4f)
    Txt(text, plain(16.5, 1.2, 600), color = if (enabled) Color(0xFF1F1F1F) else Color(0xFF8A8A8A), lines = 1)
}

/** 지금 동기화. 동기화하는 동안 화살표가 돈다. */
@Composable
private fun SyncButton(busy: Boolean, calm: Boolean, onClick: () -> Unit) =
    Box(Modifier.size(50.dp).semantics { contentDescription = if (busy) "동기화 중" else "지금 동기화" }.press(!busy) { onClick() }.drawBehind {
        val line = 2.5.dp.toPx(); val r = 21.dp.toPx()
        drawCircle(Crayon.FixedBlue, r); drawCircle(Crayon.FixedInk, r, style = Stroke(line))
    }, Alignment.Center) {
        Image(painterResource(R.drawable.ic_sync), null, Modifier.size(23.dp).rotate(if (busy) turning(calm) else 0f), colorFilter = ColorFilter.tint(Crayon.Cream))
    }

/** PC와 핸드폰이 구글 드라이브를 사이에 두고 이어진 그림. 동기화하는 동안 줄이 흐른다. */
@Composable
private fun Hero(on: Boolean, warn: Boolean, busy: Boolean, calm: Boolean) {
    val flow = if (busy && !calm) rememberInfiniteTransition(label = "흐름").animateFloat(0f, 1f, infiniteRepeatable(tween(700, easing = LinearEasing)), label = "줄").value else 0f
    val line = if (warn) Crayon.Over else if (on || busy) Crayon.Blue else Crayon.Line
    @Composable fun RowScope.Wire() = Box(Modifier.weight(1f).height(100.dp).padding(horizontal = 6.dp).drawBehind {
        // 줄의 양끝이 PC와 핸드폰의 화면 한가운데 높이에 온다.
        val step = 12.dp.toPx(); val y = size.height * .43f
        drawLine(line, Offset(2.dp.toPx(), y), Offset(size.width, y), 3.5.dp.toPx(), StrokeCap.Round, PathEffect.dashPathEffect(floatArrayOf(step * .45f, step * .55f), -flow * step))
    })
    Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Pic(R.drawable.mate_pc, Modifier.size(94.dp))
        Wire()
        Box(Modifier.size(78.dp, 86.dp).offset(y = (-7).dp), Alignment.Center) {
            // 로고에는 손대지 않고, 색연필로 그린 구름을 뒤에 받친다.
            Pic(R.drawable.mate_cloud, Modifier.requiredSize(87.dp))
            Box(Modifier.offset(y = 3.dp)) { DriveLogo(36.dp) }
            if (warn) Box(Modifier.align(Alignment.TopEnd).offset(2.dp, 2.dp).size(22.dp).drawBehind { drawCircle(Color(0xFFF2922B)); drawCircle(Crayon.FixedInk, style = Stroke(2.dp.toPx())) }, Alignment.Center) { Txt("!", plain(14.0, 1.0, 700), color = Crayon.Cream) }
        }
        Wire()
        // 그림의 양옆 빈 곳을 뺀 너비
        Pic(R.drawable.mate_phone, Modifier.width(48.dp).offset(y = (-6).dp).requiredSize(82.dp))
    }
}

@Composable
fun ColumnScope.DrivePage(desk: Desk, link: PcLink) {
    val pages = LocalPages.current
    val google = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { link.answered(it.data) }
    val ask = { screen: PendingIntent -> google.launch(IntentSenderRequest.Builder(screen.intentSender).build()) }
    val doing = link.doing
    val busy = doing != null
    val needsAccount = link.linked && link.account == null
    val trouble = link.trouble?.takeIf { !busy }
    // 구글의 허락은 시간이 지나면 끝날 수 있다. 글은 그대로 두고 허락만 다시 받는다.
    val needsLogin = trouble?.why in listOf(Why.Login, Why.Permission, Why.Closed)
    // 인터넷이 잠깐 끊긴 것은 연동이 끊긴 것이 아니다.
    val warn = needsAccount || (trouble != null && trouble.why !in listOf(Why.Offline, Why.Busy))
    val account = link.account.orEmpty()
    val last = when {
        busy -> "동기화 중"
        link.syncedAt > 0 -> "마지막 동기화: ${whenIs(link.syncedAt)}"
        else -> ""
    }
    val title = when {
        !link.linked -> if (busy) "연동하는 중이에요" else "PC와 연동하기"
        needsAccount -> "구글 계정을 골라 주세요"
        warn -> trouble!!.words().first
        else -> "PC와 연동되어 있어요"
    }
    var parting by remember { mutableStateOf(false) }

    Grab(PaddingValues(start = 24.dp, end = 24.dp, top = 26.dp, bottom = 14.dp)) {
        Hero(link.linked, warn && link.linked, busy, pages.calm)
        Txt(title, hand(28.0), Modifier.fillMaxWidth().padding(top = 14.dp).semantics { heading() }, align = TextAlign.Center)
    }
    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
        if (!link.linked || needsAccount || needsLogin) {
            if (link.choices.isEmpty() || busy) GoogleButton(when { busy -> "연동하는 중"; needsAccount -> "구글 계정 고르기"; needsLogin && link.linked -> "구글에서 다시 허용"; else -> "구글 계정으로 연동" }, !busy) { link.link(ask) }
            // 처음에는 받을 글이 많아 오래 걸릴 수 있다. 어디까지 왔는지 보여 준다.
            val hint = doing ?: if (trouble == null && link.choices.isEmpty()) "PC 자소서랍과 같은 계정을 골라 주세요" else ""
            if (hint.isNotEmpty()) Txt(hint, plain(14.0, 1.4), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = Crayon.Soft, align = TextAlign.Center)
        } else {
            Row(Modifier.fillMaxWidth().wrapArt(R.drawable.card).padding(start = 20.dp, end = 12.dp, top = 13.dp, bottom = 13.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                    Txt(account, plain(15.5, 1.4, 600), color = Crayon.Ink, lines = 1)
                    if (last.isNotEmpty()) Txt(last, plain(14.0, 1.4), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = Crayon.Soft, lines = 1)
                }
                SyncButton(busy, pages.calm) { link.sync() }
            }
        }
        trouble?.let {
            val (what, help) = it.words()
            Column(Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(3.dp), Alignment.CenterHorizontally) {
                if (!link.linked || !warn) Txt(what, plain(16.0, 1.4, 700), color = Crayon.Over, align = TextAlign.Center)
                Txt(help, plain(14.5, 1.5), color = Crayon.Soft, align = TextAlign.Center)
                if (it.detail.isNotEmpty()) Txt("알아보는 번호  ${it.detail}", plain(13.5), color = Crayon.Soft, align = TextAlign.Center)
            }
        }
        if (link.choices.isNotEmpty() && !busy) {
            Txt("자소서랍 폴더가 여럿이에요. 어느 것과 연동할까요?", plain(16.0, 1.4, 700), align = TextAlign.Center)
            for (folder in link.choices) StripButton(folder.name, hint = "마지막으로 바뀐 때: ${whenIs(folder.changed)}") { link.choose(folder) }
        }
        if (link.linked) {
            val s = link.standing
            if (s.choosing.isNotEmpty()) {
                Told("고를 글 ${s.choosing.size}개", "핸드폰과 PC에서 서로 다르게 고쳤어요. 눌러서 골라 주세요.", emptyList())
                for (ask in s.choosing) StripButton(ask.name, hint = listOf(ask.question, ask.label).filter(String::isNotBlank).joinToString(" · "), enabled = !busy) { pages.open(Page.Choose(ask.key), it) }
            }
            if (s.unsent.isNotEmpty()) Told("아직 올리지 못한 글 ${s.unsent.size}개", if (needsAccount) "계정을 고르면 올라가요." else "인터넷이 되면 올라가요.", s.unsent)
            if (s.waiting.isNotEmpty()) Told("PC로 가는 글 ${s.waiting.size}개",
                if (link.pcListens || needsAccount) "PC에서 자소서랍을 열면 들어가요." else "PC 자소서랍을 업데이트하고 열면 들어가요.", s.waiting)
        }
    }
    if (link.linked) Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 18.dp, bottom = 22.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Link("연동 해제", color = Crayon.Soft, enabled = !busy) { parting = true }
        Row(Modifier.width(150.dp)) { Btn("닫기", R.drawable.btn_blue) { pages.close() } }
    } else Box(Modifier.padding(top = 10.dp)) { Acts { Btn("나중에") { pages.close() } } }
    if (parting) ConfirmUnlink(account, link.standing.unsent.size, { parting = false }) { parting = false; link.unlink() }
    LaunchedEffect(Unit) { link.greeted = true }
}

@Composable
private fun Told(title: String, text: String, names: List<String>) = Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
    Txt(title, hand(20.0), Modifier.padding(bottom = TitleInfoGap))
    Txt(text, plain(15.0))
    if (names.isNotEmpty()) Txt(names.take(8).joinToString("\n") { "• $it" } + if (names.size > 8) "\n• 그 밖의 ${names.size - 8}개" else "",
        plain(15.0, weight = 600), Modifier.padding(top = 4.dp), color = Crayon.Blue)
}
