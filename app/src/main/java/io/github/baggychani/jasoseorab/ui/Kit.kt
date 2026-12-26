package io.github.baggychani.jasoseorab.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.baggychani.jasoseorab.R

/** 화면에서 지금 놓인 자리 */
class Place {
    var at: LayoutCoordinates? = null
    val rect get() = at?.takeIf { it.isAttached }?.boundsInRoot() ?: Rect.Zero
}
fun Modifier.place(place: Place) = onPlaced { place.at = it }

/** 누르면 종이가 살짝 내려앉는다. 누른 자리(Rect)에서 종이가 뽑혀 나온다. */
@Composable
fun Modifier.press(enabled: Boolean = true, label: String? = null, onClick: (Rect) -> Unit): Modifier {
    val touch = remember { MutableInteractionSource() }
    val pressed by touch.collectIsPressedAsState()
    val focused by touch.collectIsFocusedAsState()
    val place = remember { Place() }
    return place(place)
        .graphicsLayer { translationY = if (pressed) 2.dp.toPx() else 0f }
        .focusRing(focused)
        .clickable(touch, null, enabled, label, Role.Button) { onClick(place.rect) }
}

private fun Modifier.focusRing(on: Boolean) = if (!on) this else drawBehind {
    val w = 3.dp.toPx()
    drawRoundRect(Crayon.Focus, Offset(-w, -w), Size(size.width + 2 * w, size.height + 2 * w), androidx.compose.ui.geometry.CornerRadius(10.dp.toPx()), Stroke(w))
}

@Composable
fun RowScope.Btn(text: String, @DrawableRes art: Int = R.drawable.btn_cream, enabled: Boolean = true, onClick: () -> Unit) =
    Box(Modifier.weight(1f, fill = false).widthIn(max = 170.dp).fillMaxWidth().height(54.dp).press(enabled) { onClick() }.art(art).padding(horizontal = 10.dp), Alignment.Center) {
        FitTxt(text, hand(19.0, 1.1), color = if (art == R.drawable.btn_blue) Crayon.Cream else Crayon.Ink)
    }

/** 글씨만 있는 버튼 */
@Composable
fun Link(text: String, modifier: Modifier = Modifier, color: Color = Crayon.Blue, enabled: Boolean = true, onClick: () -> Unit) =
    Box(modifier.heightIn(min = 44.dp).press(enabled) { onClick() }.padding(horizontal = 4.dp), Alignment.Center) {
        Txt(text, plain(15.0, 1.3, 700), color = if (enabled) color else color.copy(alpha = .35f))
    }

@Composable
fun Tag(text: String, modifier: Modifier = Modifier, @DrawableRes art: Int = R.drawable.tag_yellow, width: Dp = 70.dp, height: Dp = 34.dp) =
    Box(modifier.size(width, height).art(art).padding(horizontal = 6.dp), Alignment.Center) {
        FitTxt(text, hand(16.0, 1.1), color = if (art == R.drawable.tag_blue) Crayon.Cream else Crayon.Ink)
    }

/** 여럿 중 하나를 고르는 쪽지들 */
@Composable
fun <T> Choices(items: List<T>, picked: T, label: (T) -> String, modifier: Modifier = Modifier, columns: Int = 3, pick: (T) -> Unit) =
    Column(modifier.fillMaxWidth()) {
        for (row in items.chunked(columns)) Row(Modifier.fillMaxWidth()) {
            for (item in row) Box(Modifier.weight(1f).height(50.dp).semantics { selected = item == picked }.press { pick(item) }.padding(horizontal = 3.dp, vertical = 2.dp)
                .art(if (item == picked) R.drawable.btn_blue else R.drawable.btn_cream).padding(horizontal = 6.dp), Alignment.Center) {
                FitTxt(label(item), hand(16.0, 1.1), color = if (item == picked) Crayon.Cream else Crayon.Ink)
            }
            repeat(columns - row.size) { Box(Modifier.weight(1f)) }
        }
    }

/** 줄 하나를 차지하는 크림색 버튼 */
@Composable
fun StripButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, height: Dp = 76.dp, hint: String = "", onClick: (Rect) -> Unit) =
    Column(modifier.fillMaxWidth().height(height).press(enabled) { onClick(it) }.art(R.drawable.strip).padding(horizontal = 20.dp), Arrangement.Center) {
        Txt(text, hand(21.0), color = Crayon.Ink, lines = 1)
        if (hint.isNotEmpty()) Txt(hint, plain(14.0, 1.4, 600), color = Crayon.Soft, lines = 1)
    }

/** 새로 쓰는 버튼. 입력칸으로 보이지 않게 선명한 노란 종이에 더하기 표시를 단다. */
@Composable
fun NewButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, inner: Modifier = Modifier, onClick: (Rect) -> Unit) =
    Row(modifier.fillMaxWidth().height(76.dp).press(enabled) { onClick(it) }.art(R.drawable.strip_yellow).then(inner).padding(horizontal = 20.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Box(Modifier.size(34.dp).drawBehind {
            drawOval(Crayon.Blue); drawOval(Crayon.Ink, style = Stroke(2.5.dp.toPx()))
            val c = center; val r = 8.dp.toPx()
            for (d in listOf(Offset(r, 0f), Offset(0f, r))) drawLine(Crayon.Cream, c - d, c + d, 3.5.dp.toPx(), StrokeCap.Round)
        })
        Txt(text, hand(22.0), color = Crayon.Ink, lines = 1)
    }

fun Modifier.dashedLine(color: Color = Crayon.Line) = drawBehind {
    drawLine(color, Offset(0f, size.height), Offset(size.width, size.height), 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx())))
}

/** 종이에 바로 쓰는 칸 */
@Composable
fun Paper(
    state: TextFieldState, placeholder: String, style: TextStyle, modifier: Modifier = Modifier, label: String = placeholder, single: Boolean = false,
    keyboard: KeyboardOptions = KeyboardOptions.Default, input: InputTransformation? = null, padding: PaddingValues = PaddingValues(),
) {
    val ink = LocalInk.current
    BasicTextField(
        state, modifier.semantics { contentDescription = label }, textStyle = style.copy(color = ink), keyboardOptions = keyboard, inputTransformation = input, outputTransformation = if (single) null else KeepWords,
        lineLimits = if (single) TextFieldLineLimits.SingleLine else TextFieldLineLimits.MultiLine(), cursorBrush = SolidColor(if (ink == Crayon.Ink) Crayon.Blue else ink),
        decorator = { field ->
            Box(Modifier.padding(padding)) {
                if (state.text.isEmpty()) Txt(placeholder, style, color = if (ink == Crayon.Ink) Color(0xFF5E430C).copy(alpha = .9f) else ink.copy(alpha = .9f), lines = if (single) 1 else 3)
                field()
            }
        },
    )
}

/** 글이 바뀔 때마다 알린다. 마지막 글자를 치자마자 종이를 닫아도 놓치지 않는다. */
@Composable
fun OnEdit(vararg states: TextFieldState, change: () -> Unit) {
    fun texts() = states.map { it.text.toString() }
    val latest by rememberUpdatedState(change)
    val told = remember(*states) { arrayOf(texts()) }
    LaunchedEffect(*states) { snapshotFlow { texts() }.collect { if (it != told[0]) { told[0] = it; latest() } } }
    DisposableEffect(*states) {
        val mine = change
        onDispose { val now = texts(); if (now != told[0]) { told[0] = now; mine() } }
    }
}

/** 이름표와 쓰는 칸 한 줄 */
@Composable
fun Line(label: String, modifier: Modifier = Modifier, trailing: @Composable () -> Unit = {}, content: @Composable () -> Unit) =
    Row(modifier.fillMaxWidth().dashedLine().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
        Txt(label, hand(16.0, 1.2), Modifier.widthIn(min = 84.dp, max = 110.dp).padding(end = 8.dp), color = Crayon.Blue)
        Box(Modifier.weight(1f).padding(vertical = 8.dp)) { content() }
        trailing()
    }

/** 문항 번호 */
@Composable
fun Number(n: Int, modifier: Modifier = Modifier, art: Color = Crayon.Yellow, size: Dp = 26.dp) =
    Box(modifier.size(size).drawBehind {
        drawOval(art); drawOval(Crayon.Ink, style = Stroke(2.5.dp.toPx()))
    }, Alignment.Center) { FitTxt("$n", hand(size.value * .58, 1.0), color = if (art == Crayon.Blue) Crayon.Cream else Crayon.Ink) }
