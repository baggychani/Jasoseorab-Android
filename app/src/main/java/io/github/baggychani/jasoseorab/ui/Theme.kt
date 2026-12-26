package io.github.baggychani.jasoseorab.ui

import android.content.res.Resources
import android.graphics.Typeface
import android.graphics.fonts.Font as AndroidFont
import android.graphics.fonts.FontFamily as AndroidFontFamily
import android.os.Build
import androidx.annotation.FontRes
import androidx.annotation.RequiresApi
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
    /** 아직 쓰지 않은 칸의 글씨. 쓴 글과 한눈에 구분되게 아주 옅다. */
    val Faint = Color(0x5C20243A)
    val Yellow = Color(0xFFFBC84F)
    val Focus = Color(0xFFFF8A1F)
    val Over = Color(0xFFB3400A)
    val Scrim = Color(0xFF141830)
    val Night = Color(0xFFFFF3D6)
}

/** PC판처럼 오뮤 다예쁨체에 없는 기호는 히조이체에서 찾는다. */
internal fun handFontFamily(resources: Resources): FontFamily {
    // 안드로이드 9에서는 보조 글꼴을 직접 지정할 수 없다.
    if (Build.VERSION.SDK_INT < 29) return FontFamily(Font(R.font.omyu_pretty))
    val typeface = Typeface.CustomFallbackBuilder(resources.family(R.font.omyu_pretty))
        .addCustomFallback(resources.family(R.font.heejoy))
        .build()
    return FontFamily(typeface)
}

@RequiresApi(29)
private fun Resources.family(@FontRes id: Int) =
    AndroidFontFamily.Builder(AndroidFont.Builder(this, id).build()).build()

@OptIn(ExperimentalTextApi::class)
val Pretendard = FontFamily(listOf(500, 600, 700).map {
    Font(R.font.pretendard, FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it)))
})

/** 지금 놓인 종이 위에 쓰는 색 */
val LocalInk = compositionLocalOf { Crayon.Ink }

/** 손글씨 제목 */
@Composable
fun hand(size: Double, line: Double = 1.25) = TextStyle(fontFamily = LocalArt.current.handFont, fontWeight = FontWeight.Normal, fontSize = size.sp, lineHeight = (size * line).sp, lineBreak = LineBreak.Heading)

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
