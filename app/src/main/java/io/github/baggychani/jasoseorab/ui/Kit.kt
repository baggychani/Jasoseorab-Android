package io.github.baggychani.jasoseorab.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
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

internal fun Modifier.focusRing(on: Boolean) = if (!on) this else drawBehind {
    val w = 3.dp.toPx()
    drawRoundRect(Crayon.Focus, Offset(-w, -w), Size(size.width + 2 * w, size.height + 2 * w), CornerRadius(10.dp.toPx()), Stroke(w))
}

@Composable
fun RowScope.Btn(text: String, @DrawableRes art: Int = R.drawable.btn_cream, enabled: Boolean = true, onClick: () -> Unit) =
    Box(Modifier.weight(1f, fill = false).widthIn(max = 170.dp).fillMaxWidth().height(if (LocalNeat.current) 44.dp else 54.dp).press(enabled) { onClick() }.art(art).padding(horizontal = 10.dp), Alignment.Center) {
        FitTxt(text, hand(19.0, 1.1), color = when (art) {
            R.drawable.btn_blue -> Crayon.Cream
            R.drawable.btn_yellow -> Crayon.FixedInk
            else -> Crayon.Ink
        })
    }

/** 글씨만 있는 버튼 */
@Composable
fun Link(text: String, modifier: Modifier = Modifier, color: Color = Crayon.Blue, enabled: Boolean = true, onClick: () -> Unit) =
    Box(modifier.heightIn(min = 44.dp).press(enabled) { onClick() }.padding(horizontal = 4.dp), Alignment.Center) {
        Txt(text, plain(15.0, 1.3, 700), color = if (enabled) color else color.copy(alpha = .35f))
    }

/** 그림만 있는 작은 버튼 */
@Composable
fun Glyph(@DrawableRes icon: Int, label: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) =
    Box(modifier.size(44.dp).semantics { contentDescription = label }.press(enabled) { onClick() }, Alignment.Center) {
        Image(painterResource(icon), null, Modifier.size(20.dp), alpha = if (enabled) .8f else .25f, colorFilter = ColorFilter.tint(Crayon.Soft))
    }

@Composable
fun CopyGlyph(text: String, label: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Glyph(R.drawable.ic_copy, label, modifier, text.isNotBlank()) { context.copy(text) }
}

/** 점 세 개 아래로 펼치는 짧은 목록. 바깥을 누르거나 뒤로 가면 접힌다. */
@Composable
fun BoxScope.Drop(hide: () -> Unit, items: List<Pair<String, () -> Unit>>) {
    BackHandler { hide() }
    Box(Modifier.matchParentSize().pointerInput(Unit) { detectTapGestures { hide() } })
    Column(Modifier.align(Alignment.TopEnd).padding(top = 52.dp, end = 14.dp, bottom = 8.dp).width(176.dp)
        .shadow(8.dp, RoundedCornerShape(10.dp)).art(R.drawable.card).pointerInput(Unit) { }
        .verticalScroll(rememberScrollState()).padding(vertical = 6.dp)) {
        for ((text, run) in items) Box(Modifier.fillMaxWidth().height(46.dp).press { hide(); run() }.padding(horizontal = 18.dp), Alignment.CenterStart) {
            Txt(text, plain(16.0, 1.3, 600), color = Crayon.Ink, lines = 1)
        }
    }
}

/** 누르면 고르는 창이 뜨는 칸 */
@Composable
fun Pick(text: String, label: String, modifier: Modifier = Modifier, hint: String = "눌러서 고르기", onClick: () -> Unit) =
    Box(modifier.heightIn(min = 44.dp).semantics { contentDescription = label }.press { onClick() }, Alignment.CenterStart) {
        Txt(text.ifEmpty { hint }, plain(16.0, 1.4, 600), color = if (text.isEmpty()) Crayon.Faint else LocalInk.current, lines = 1)
    }

@Composable
fun Tag(text: String, modifier: Modifier = Modifier, @DrawableRes art: Int = R.drawable.tag_yellow, width: Dp = 70.dp, height: Dp = 34.dp) =
    // 지원서 안에서는 상자 없이 글씨 색으로만 알린다.
    if (LocalNeat.current) Txt(text, plain(16.0, 1.3, 700), modifier.padding(horizontal = 4.dp), lines = 1,
        color = when (art) { R.drawable.tag_orange, R.drawable.tag_red -> Crayon.Over; R.drawable.tag_blue -> Crayon.Blue; else -> Crayon.Soft })
    else Box(modifier.size(width, height).art(art).padding(horizontal = 6.dp), Alignment.Center) {
        FitTxt(text, hand(16.0, 1.1), color = when (art) { R.drawable.tag_red -> Color.White; R.drawable.tag_blue -> Crayon.Cream; else -> Crayon.FixedInk })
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
        if (hint.isNotEmpty()) Txt(hint, plain(14.0, 1.4, 600), Modifier.padding(top = TitleInfoGap), color = Crayon.Soft, lines = 1)
    }

/** 새로 쓰는 버튼. 입력칸으로 보이지 않게 선명한 노란 종이에 더하기 표시를 단다. */
@Composable
fun NewButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, inner: Modifier = Modifier, onClick: (Rect) -> Unit) =
    Row(modifier.fillMaxWidth().height(76.dp).press(enabled) { onClick(it) }.art(R.drawable.strip_yellow).then(inner).padding(horizontal = 20.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Box(Modifier.size(34.dp).drawBehind {
            drawOval(Crayon.FixedBlue); drawOval(Crayon.FixedInk, style = Stroke(2.5.dp.toPx()))
            val c = center; val r = 8.dp.toPx()
            for (d in listOf(Offset(r, 0f), Offset(0f, r))) drawLine(Crayon.Cream, c - d, c + d, 3.5.dp.toPx(), StrokeCap.Round)
        })
        Txt(text, hand(22.0), color = Crayon.FixedInk, lines = 1)
    }

@Composable
fun Modifier.dashedLine(color: Color = Crayon.Line) = drawBehind {
    drawLine(color, Offset(0f, size.height), Offset(size.width, size.height), 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx())))
}

/** 종이에 바로 쓰는 칸 */
@Composable
fun Paper(
    state: TextFieldState, placeholder: String, style: TextStyle, modifier: Modifier = Modifier, label: String = placeholder, single: Boolean = false,
    keyboard: KeyboardOptions = KeyboardOptions.Default, input: InputTransformation? = null, padding: PaddingValues = PaddingValues(),
    scroll: androidx.compose.foundation.ScrollState = androidx.compose.foundation.rememberScrollState(),
    prose: Boolean = false,
) {
    val ink = LocalInk.current
    BasicTextField(
        state, modifier.semantics { contentDescription = label },
        textStyle = if (prose) style.forProse(ink) else style.copy(color = ink),
        keyboardOptions = keyboard, inputTransformation = input,
        outputTransformation = if (single || prose) null else KeepWords,
        scrollState = scroll,
        lineLimits = if (single) TextFieldLineLimits.SingleLine else TextFieldLineLimits.MultiLine(), cursorBrush = SolidColor(if (ink == Crayon.Ink) Crayon.Blue else ink),
        decorator = { field ->
            Box(Modifier.padding(padding)) {
                if (state.text.isEmpty()) Txt(placeholder, style, color = if (ink == Crayon.Ink) Crayon.Faint else ink.copy(alpha = .5f), lines = if (single) 1 else 3)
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

/** 52dp 줄 안에 44dp 선택 칸도 들어가게 위아래로 4dp씩 둔다. */
@Composable
fun Line(label: String, modifier: Modifier = Modifier, trailing: @Composable () -> Unit = {}, content: @Composable () -> Unit) =
    Row(modifier.fillMaxWidth().dashedLine().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
        Txt(label, hand(16.0, 1.2), Modifier.widthIn(min = 84.dp, max = 110.dp).padding(end = 8.dp), color = Crayon.Blue)
        Box(Modifier.weight(1f).padding(vertical = 4.dp)) { content() }
        trailing()
    }

/** 문항 번호 */
@Composable
fun Number(n: Int, modifier: Modifier = Modifier, art: Color = Crayon.Yellow, size: Dp = 26.dp) {
    val fill = if (art == Crayon.Blue) Crayon.FixedBlue else art
    Box(modifier.size(size).drawBehind {
        // 가로로 넘기는 줄에서도 테두리가 잘리지 않게 칸 안쪽에 그린다.
        val line = 2.5.dp.toPx()
        val at = Offset(line / 2, line / 2)
        val oval = Size(this.size.width - line, this.size.height - line)
        drawOval(fill, at, oval); drawOval(Crayon.FixedInk, at, oval, style = Stroke(line))
    }, Alignment.Center) { FitTxt("$n", written(size.value * .58, 1.0), color = if (fill == Crayon.FixedBlue) Crayon.Cream else Crayon.FixedInk) }
}
