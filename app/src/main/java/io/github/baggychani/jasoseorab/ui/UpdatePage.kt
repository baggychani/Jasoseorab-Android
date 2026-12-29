package io.github.baggychani.jasoseorab.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.baggychani.jasoseorab.R
import io.github.baggychani.jasoseorab.Update
import io.github.baggychani.jasoseorab.core.News
import io.github.baggychani.jasoseorab.core.UpdateTrouble
import io.github.baggychani.jasoseorab.core.UpdateTrouble.Why

// 새 버전이 나왔을 때와, 업데이트하고 처음 열었을 때 나오는 작은 종이

private fun UpdateTrouble.words(): Pair<String, String> = when (why) {
    Why.Offline -> "인터넷이 끊겼어요" to "쓰던 글과 앱은 그대로예요. 인터넷이 되면 다시 눌러 주세요."
    Why.Busy -> "받는 곳이 잠시 바빠요" to "쓰던 글과 앱은 그대로예요. 조금 뒤에 다시 눌러 주세요."
    Why.Broken -> "받은 파일이 온전하지 않아요" to "그래서 설치하지 않고 지웠어요. 쓰던 글과 앱은 그대로예요. 다시 눌러 받아 주세요."
    Why.Full -> "핸드폰에 남은 공간이 모자라요" to "쓰던 글과 앱은 그대로예요. 공간을 조금 비우고 다시 눌러 주세요."
    Why.Unsaved -> "글이 저장될 때까지 설치를 미뤘어요" to "앱을 닫지 말고 저장이 끝난 뒤 ‘설치하기’를 다시 눌러 주세요."
    Why.Blocked -> "설치 화면을 열지 못했어요" to "쓰던 글과 앱은 그대로예요. 핸드폰 설정에서 자소서랍의 ‘출처를 알 수 없는 앱 설치’를 허용했는지 봐 주세요."
}

@Composable
fun ColumnScope.UpdatePage(update: Update) {
    val pages = LocalPages.current
    val context = LocalContext.current
    val release = update.found ?: return Gone()
    val done = update.done
    Grab {
        Txt("새 버전이 나왔어요", hand(27.0), Modifier.semantics { heading() })
        Txt("자소서랍 ${release.version}", plain(15.0), Modifier.padding(top = TitleInfoGap), color = Crayon.Soft)
    }
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 26.dp), Arrangement.spacedBy(12.dp)) { Items(release.news) }
    // 바뀐 점이 길어도, 받는 모습과 이유는 버튼 바로 위에서 늘 보인다.
    Column(Modifier.fillMaxWidth().padding(start = 26.dp, end = 26.dp, top = 10.dp), Arrangement.spacedBy(8.dp)) {
        val trouble = update.trouble
        if (done != null) Column(Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(6.dp)) {
            Txt(if (done < release.size) "받는 중이에요  ${done * 100 / release.size}%" else "받은 파일을 확인하고 있어요", plain(15.0, weight = 700), color = Crayon.Blue)
            val track = Crayon.Line.copy(alpha = .4f)
            val outline = Crayon.Ink
            Box(Modifier.fillMaxWidth().height(14.dp).drawBehind {
                val round = CornerRadius(size.height / 2)
                drawRoundRect(track, cornerRadius = round)
                if (done > 0) drawRoundRect(Crayon.Yellow, size = Size((size.width * done / release.size).coerceAtLeast(size.height), size.height), cornerRadius = round)
                drawRoundRect(outline, cornerRadius = round, style = Stroke(2.dp.toPx()))
            })
        } else if (trouble != null) Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(4.dp)) {
            val (what, help) = trouble.words()
            Txt(what, plain(16.0, weight = 700), color = Crayon.Over)
            Txt(help, plain(15.0))
        } else if (update.ready != null) Txt("다 받았어요. ‘설치하기’를 누르면 설치 화면이 열려요.", plain(15.0, weight = 700), color = Crayon.Blue)
        else Txt("쓰던 글은 그대로 남아요. 처음 한 번은 ‘이 출처 허용’을 켜야 설치돼요.", plain(14.5), color = Crayon.Soft)
    }
    Acts {
        Btn("나중에") { pages.close() }
        Btn(if (done != null) "받는 중" else if (update.ready != null) "설치하기" else if (update.trouble != null) "다시 받기" else "지금 업데이트", R.drawable.btn_blue, done == null) { update.start(context::startActivity) }
    }
    DisposableEffect(Unit) { onDispose { update.later() } }
}

/** 업데이트한 뒤 처음 열었을 때 한 번만 보여 준다. */
@Composable
fun ColumnScope.NewsPage(update: Update) {
    val pages = LocalPages.current
    Grab { Txt("새로워진 점", hand(27.0), Modifier.semantics { heading() }) }
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 26.dp), Arrangement.spacedBy(14.dp)) { Items(update.news) }
    Acts { Btn("좋아요", R.drawable.btn_blue) { pages.close() } }
    DisposableEffect(Unit) { onDispose { update.read() } }
}

@Composable
private fun Items(news: List<News>) {
    for (item in news) Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(TitleInfoGap)) {
        Txt(item.title, hand(20.0))
        if (item.text.isNotBlank()) Txt(item.text, plain(15.0))
    }
}
