package io.github.baggychani.jasoseorab.ui

import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.foundation.text.input.insert
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.baggychani.jasoseorab.R

// 시안(HTML)의 1rem을 10.dp로 둔다. 화면 너비에 맞춘 배율은 Room에서 정한다.

val LocalNight = compositionLocalOf { false }

object Crayon {
    // 노란 서랍 앞판, 파란 단추 등 모드와 무관한 그림 위에 쓰는 색.
    val FixedInk = Color(0xFF20243A)
    val FixedBlue = Color(0xFF2E469E)
    val Cream = Color(0xFFFFFAF0)
    val NightInk = Color(0xFFF3EEE0)
    val NightPaper = Color(0xFF252C40)
    val Ink @Composable get() = if (LocalNight.current) NightInk else FixedInk
    val Soft @Composable get() = if (LocalNight.current) Color(0xFFC5C9D2) else Color(0xFF3F4459)
    val Blue @Composable get() = if (LocalNight.current) Color(0xFFAFCBFF) else FixedBlue
    val Paper @Composable get() = if (LocalNight.current) NightPaper else Color(0xFFFEF7E8)
    val Line @Composable get() = if (LocalNight.current) Color(0xFF697592) else Color(0xFFD9C294)
    val Faint @Composable get() = if (LocalNight.current) Color(0xFFA5AFC4) else Color(0x5C20243A)
    val Yellow = Color(0xFFFBC84F)
    val Focus = Color(0xFFFF8A1F)
    val Over @Composable get() = if (LocalNight.current) Color(0xFFFFBE81) else Color(0xFFB3400A)
    val Scrim = Color(0xFF141830)
    val Night = Color(0xFFFFF3D6)
}

/** 답변을 쓰는 종이. 두 칸을 쓸 때만 같은 종이 위에 밝기가 다른 바탕을 얹는다. */
internal object WritingColors {
    val Accent @Composable get() = if (LocalNight.current) Crayon.Blue else Color(0xFF2B528D)
    val Selected @Composable get() = if (LocalNight.current) Color(0xFF384867) else Color(0xFFEAF0FC)
    val Paper @Composable get() = if (LocalNight.current) Color(0xFF2C354C) else Color(0xFFFFFCF6)
    val Ink @Composable get() = if (LocalNight.current) Crayon.NightInk else Color(0xFF252B37)
    val Muted @Composable get() = if (LocalNight.current) Crayon.Soft else Color(0xFF646B75)
    val ActivePane @Composable get() = if (LocalNight.current) Color(0xFF2C354C) else Color.White.copy(alpha = .88f)
    val OtherPane @Composable get() = if (LocalNight.current) Color(0xFF1B2131) else Color(0xFFEBE8E1).copy(alpha = .46f)
    val Line @Composable get() = if (LocalNight.current) Crayon.Line else Color(0xFFCCC9BF)
}

val Heejoy = FontFamily(Font(R.font.heejoy, FontWeight.SemiBold))

@OptIn(ExperimentalTextApi::class)
val Pretendard = FontFamily(listOf(435, 500, 600, 700).map {
    Font(R.font.pretendard, FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it)))
})

/** 지금 놓인 종이 위에 쓰는 색 */
val LocalInk = compositionLocalOf { Crayon.FixedInk }

/** 제목의 아래 획과 첫 설명 사이. 두 번째 설명이나 날짜 앞에 다시 넣지 않는다. */
internal val TitleInfoGap = 5.dp

/** 제목과 버튼. 지원서 안에서는 본문과 같은 반듯한 글꼴을 굵게 쓰고, 나머지는 손글씨로 쓴다. */
@Composable
fun hand(size: Double, line: Double = 1.25) = if (LocalNeat.current) plain(size * .86, line, 700) else written(size, line)

/** 손글씨. 지원서 안에서는 문항 번호의 동그라미에만 쓴다. */
fun written(size: Double, line: Double = 1.25) = TextStyle(fontFamily = Heejoy, fontWeight = FontWeight.SemiBold, fontSize = size.sp, lineHeight = (size * line).sp, lineBreak = LineBreak.Heading)

/** 읽고 쓰는 글. 작은 글씨는 색연필 종이 위에서 흐려 보이지 않게 굵게 쓴다. */
fun plain(size: Double, line: Double = 1.6, weight: Int = if (size < 15) 600 else 500) = TextStyle(fontFamily = Pretendard, fontWeight = FontWeight(weight), fontSize = size.sp, lineHeight = (size * line).sp, lineBreak = LineBreak.Paragraph)

/** 문항과 본문은 입력한 글 그대로 줄을 채운다. 한글 음절과 영문·숫자의 경계는 안드로이드에서 판단한다. */
internal fun TextStyle.forProse(ink: Color) = copy(color = ink, lineBreak = LineBreak.Simple, hyphens = Hyphens.None)

@Composable
internal fun Prose(text: String, style: TextStyle, modifier: Modifier = Modifier, color: Color = LocalInk.current, lines: Int = Int.MAX_VALUE) =
    BasicText(text, modifier, style.forProse(color), overflow = TextOverflow.Ellipsis, maxLines = lines)

@Composable
internal fun Prose(text: AnnotatedString, style: TextStyle, modifier: Modifier = Modifier, color: Color = LocalInk.current, lines: Int = Int.MAX_VALUE) =
    BasicText(text, modifier, style.forProse(color), overflow = TextOverflow.Ellipsis, maxLines = lines)

@Composable
fun Txt(
    text: String, style: TextStyle, modifier: Modifier = Modifier, color: Color = LocalInk.current,
    lines: Int = Int.MAX_VALUE, align: TextAlign = TextAlign.Unspecified,
) {
    val whole = remember(text) { keepWords(text) }
    // 화면 낭독과 시험에는 붙임 글자를 뺀 원래 글을 알려 준다.
    BasicText(whole, modifier.clearAndSetSemantics { this.text = AnnotatedString(text) }, style.copy(color = color, textAlign = align), overflow = TextOverflow.Ellipsis, maxLines = lines)
}

/** 낱말 가운데에서 줄이 바뀌지 않게, 한글과 맞닿은 글자 사이에 보이지 않는 붙임 글자(U+2060)를 넣는다. 시안의 word-break: keep-all과 같다. */
fun keepWords(text: String): String {
    if (text.none(::hangul)) return text
    return buildString(text.length * 2) { text.forEachIndexed { i, c -> if (glued(text, i)) append(GLUE); append(c) } }
}

/** 색을 칠한 글도 낱말을 지킨다. */
fun keepWords(text: AnnotatedString): AnnotatedString = buildAnnotatedString {
    val at = IntArray(text.length + 1)
    text.text.forEachIndexed { i, c -> if (glued(text.text, i)) append(GLUE); at[i] = length; append(c) }
    at[text.length] = length
    for (s in text.spanStyles) addStyle(s.item, at[s.start], at[s.end])
}

private const val GLUE = '\u2060'
private fun hangul(c: Char) = c in '가'..'힣'
/** [i]번째 글자가 앞 글자와 떨어지면 안 되는지 */
private fun glued(text: CharSequence, i: Int) = i > 0 && !text[i].isWhitespace() && !text[i - 1].isWhitespace() && (hangul(text[i]) || hangul(text[i - 1]))

/** 쓰는 칸에서도 낱말을 지킨다. 화면에만 붙임 글자를 넣고, 저장하거나 복사하는 글에는 넣지 않는다. */
object KeepWords : OutputTransformation {
    override fun TextFieldBuffer.transformOutput() {
        val text = asCharSequence().toString()
        for (i in text.length - 1 downTo 1) if (glued(text, i)) insert(i, GLUE.toString())
    }
}

/** 정해진 자리에 한 줄로 들어가야 하는 글. 넘치면 글씨를 조금 줄인다. */
@Composable
fun FitTxt(text: String, style: TextStyle, modifier: Modifier = Modifier, color: Color = LocalInk.current) =
    BasicText(text, modifier, style.copy(color = color, textAlign = TextAlign.Center), overflow = TextOverflow.Ellipsis, maxLines = 1,
        autoSize = TextAutoSize.StepBased(minFontSize = style.fontSize * .7f, maxFontSize = style.fontSize, stepSize = .5.sp))
