package io.github.baggychani.jasoseorab.ui

import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import io.github.baggychani.jasoseorab.R

// 시안(HTML)의 1rem을 10.dp로 둔다. 화면 너비에 맞춘 배율은 Room에서 정한다.

object Crayon {
    val Ink = Color(0xFF20243A)
    val Soft = Color(0xFF3F4459)
    val Blue = Color(0xFF2E469E)
    val Cream = Color(0xFFFFFAF0)
    val Line = Color(0xFFD9C294)
    val Faint = Color(0xFF55461F)
    val Yellow = Color(0xFFFBC84F)
    val Focus = Color(0xFFFF8A1F)
    val Over = Color(0xFFB3400A)
    val Scrim = Color(0xFF141830)
    val Night = Color(0xFFFFF3D6)
}

val Heejoy = FontFamily(Font(R.font.heejoy, FontWeight.SemiBold))

@OptIn(ExperimentalTextApi::class)
val Pretendard = FontFamily(listOf(500, 600, 700).map {
    Font(R.font.pretendard, FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it)))
})

/** 지금 놓인 종이 위에 쓰는 색 */
val LocalInk = compositionLocalOf { Crayon.Ink }

/** 손글씨 제목 */
fun hand(size: Double, line: Double = 1.25) = TextStyle(fontFamily = Heejoy, fontWeight = FontWeight.SemiBold, fontSize = size.sp, lineHeight = (size * line).sp, lineBreak = LineBreak.Heading)

/** 읽고 쓰는 글. 작은 글씨는 색연필 종이 위에서 흐려 보이지 않게 굵게 쓴다. */
fun plain(size: Double, line: Double = 1.6, weight: Int = if (size < 15) 600 else 500) = TextStyle(fontFamily = Pretendard, fontWeight = FontWeight(weight), fontSize = size.sp, lineHeight = (size * line).sp, lineBreak = LineBreak.Paragraph)

@Composable
fun Txt(text: String, style: TextStyle, modifier: Modifier = Modifier, color: Color = LocalInk.current, lines: Int = Int.MAX_VALUE, align: TextAlign = TextAlign.Unspecified) {
    val whole = remember(text) { keepWords(text) }
    // 화면 낭독과 시험에는 붙임 글자를 뺀 원래 글을 알려 준다.
    BasicText(whole, modifier.clearAndSetSemantics { this.text = AnnotatedString(text) }, style.copy(color = color, textAlign = align), overflow = TextOverflow.Ellipsis, maxLines = lines)
}

/** 낱말 가운데에서 줄이 바뀌지 않게, 한글과 맞닿은 글자 사이에 보이지 않는 붙임 글자(U+2060)를 넣는다. 시안의 word-break: keep-all과 같다. */
fun keepWords(text: String): String {
    fun hangul(c: Char) = c in '가'..'힣'
    if (text.none(::hangul)) return text
    return buildString(text.length * 2) {
        text.forEachIndexed { i, c ->
            if (i > 0 && !c.isWhitespace() && !text[i - 1].isWhitespace() && (hangul(c) || hangul(text[i - 1]))) append('\u2060')
            append(c)
        }
    }
}

/** 정해진 자리에 한 줄로 들어가야 하는 글. 넘치면 글씨를 조금 줄인다. */
@Composable
fun FitTxt(text: String, style: TextStyle, modifier: Modifier = Modifier, color: Color = LocalInk.current) =
    BasicText(text, modifier, style.copy(color = color, textAlign = TextAlign.Center), overflow = TextOverflow.Ellipsis, maxLines = 1,
        autoSize = TextAutoSize.StepBased(minFontSize = style.fontSize * .7f, maxFontSize = style.fontSize, stepSize = .5.sp))
