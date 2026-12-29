package io.github.baggychani.jasoseorab.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.maxLengthReject
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.then
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.baggychani.jasoseorab.R
import io.github.baggychani.jasoseorab.core.Limit
import io.github.baggychani.jasoseorab.core.LimitUnit
import io.github.baggychani.jasoseorab.core.format

/** 기존 문항과 지원서 기본값은 숫자나 기준을 바꾸는 즉시 반영한다. */
@Composable
internal fun ColumnScope.EditLimitForm(
    title: String, limit: Limit, change: (Limit) -> Unit,
    hint: String? = null, trailing: @Composable () -> Unit = {},
    actions: @Composable () -> Unit = {}, fields: @Composable ColumnScope.() -> Unit,
) {
    val maximum = rememberTextFieldState(limit.max.takeIf { it > 0 }?.toString().orEmpty())
    val originalMin = remember { limit.min }
    val current by rememberUpdatedState(limit)
    fun update(unit: LimitUnit = current.unit, enc: String = current.enc) {
        val max = if (unit == LimitUnit.None) 0 else maximum.text.toString().toIntOrNull() ?: 0
        // 500을 700으로 고칠 때 중간에 입력한 '7' 때문에 기존 최소값까지 잃지 않는다.
        val min = if (unit == LimitUnit.None || max in 1..<originalMin) 0 else originalMin
        val next = current.copy(unit = unit, min = min, max = max, enc = enc)
        if (next != current) change(next)
    }
    OnEdit(maximum) { update() }
    LimitForm(title, limit, maximum, chooseUnit = { update(unit = it) }, chooseEncoding = { update(enc = it) },
        hint = hint, trailing = trailing, actions = actions, fields = fields)
}

private val DIGITS = InputTransformation.maxLengthReject(6).then { if (asCharSequence().any { !it.isDigit() }) revertAllChanges() }

/** 새 지원서와 두 편집 화면에서 스크롤 영역과 분량 기준을 똑같이 배치한다. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ColumnScope.LimitForm(
    title: String, limit: Limit, maximum: TextFieldState,
    chooseUnit: (LimitUnit) -> Unit, chooseEncoding: (String) -> Unit,
    hint: String? = null, trailing: @Composable () -> Unit = {},
    actions: @Composable () -> Unit = {}, fields: @Composable ColumnScope.() -> Unit,
) {
    val typing = WindowInsets.isImeVisible
    val pages = LocalPages.current
    val sheet = LocalSheet.current
    var byteOptions by rememberSaveable { mutableStateOf(false) }
    var editingMaximum by remember { mutableStateOf(false) }
    BackHandler(byteOptions && !typing && pages.top == sheet) { byteOptions = false }

    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
        val compact = maxHeight < 416.dp
        val short = maxHeight < 286.dp && !typing
        val headingHeight = if (compact) 46.dp else 58.dp
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                Column(Modifier.fillMaxSize().padding(bottom = if (typing) 0.dp else headingHeight)) {
                    if (!short) Top(title) {
                        // 최대 분량을 입력할 때는 숫자와 단위를 제목 옆에 놓고 부가 표시는 잠깐 접는다.
                        if (typing && editingMaximum) Spacer(Modifier.width(if (limit.unit == LimitUnit.Bytes) 168.dp else 136.dp))
                        else trailing()
                    }
                    Column(Modifier.weight(1f).fillMaxWidth().padding(bottom = if (compact) 8.dp else 16.dp)
                        .clipToBounds().verticalScroll(rememberScrollState()).padding(horizontal = 26.dp), content = fields)
                }
                if (!typing || editingMaximum) LimitHeading(limit, maximum, typing, headingHeight) { editingMaximum = it }
            }
            if (!typing) {
                LimitPanel(limit, byteOptions, chooseUnit = {
                    chooseUnit(it)
                    byteOptions = it == LimitUnit.Bytes
                }, chooseEncoding = chooseEncoding, back = { byteOptions = false })
                if (!short && hint != null) Txt(hint, plain(12.5, 1.45, 435),
                    Modifier.padding(horizontal = 26.dp).padding(top = if (compact) 6.dp else 12.dp, bottom = if (compact) 2.dp else 10.dp),
                    color = if (LocalNight.current) Crayon.Faint else Color(0xFF696F7D))
            }
        }
    }
    if (!typing) actions()
}

/** 숫자 키보드가 올라와도 같은 입력칸을 유지하고 위치만 제목 옆으로 옮긴다. */
@Composable
private fun BoxScope.LimitHeading(limit: Limit, maximum: TextFieldState, typing: Boolean, height: Dp, onFocus: (Boolean) -> Unit) {
    Column(Modifier.align(if (typing) Alignment.TopEnd else Alignment.BottomEnd)
        .padding(horizontal = 26.dp).height(if (typing) 56.dp else height)) {
        if (!typing) Box(Modifier.fillMaxWidth().height(1.dp).background(Crayon.Line))
        Row(Modifier.fillMaxHeight(), verticalAlignment = Alignment.CenterVertically) {
            if (!typing) Box(Modifier.weight(1f).padding(end = 6.dp)) {
                if (limit.min > 0 && limit.unit != LimitUnit.None) {
                    FitTxt("최소 ${format(limit.min)}${limit.suffix}", plain(15.0, 1.3), color = Crayon.Blue)
                } else Txt("분량 기준", hand(16.0), color = Crayon.Blue, lines = 1)
            }
            if (limit.unit != LimitUnit.None) {
                if (!typing) Txt("최대", plain(15.0, 1.3), color = Crayon.Soft)
                Paper(maximum, "없음", plain(17.0, 1.3, 600).copy(textAlign = TextAlign.Center),
                    Modifier.padding(horizontal = 10.dp).width(94.dp).dashedLine()
                        .onFocusChanged { onFocus(it.isFocused) },
                    label = "최대 분량", single = true,
                    keyboard = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                    input = DIGITS, padding = PaddingValues(vertical = 8.dp))
                if (maximum.text.isNotEmpty()) Txt(limit.suffix, plain(15.0, 1.3))
            }
        }
    }
}

@Composable
private fun LimitPanel(
    limit: Limit, byteOptions: Boolean,
    chooseUnit: (LimitUnit) -> Unit, chooseEncoding: (String) -> Unit, back: () -> Unit,
) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 26.dp), verticalAlignment = Alignment.CenterVertically) {
        if (byteOptions) {
            ChoiceStrip(listOf("utf8", "euckr"), limit.enc, Modifier.weight(1f), chooseEncoding) { enc, color ->
                FitTxt(if (enc == "utf8") "한글 3바이트" else "한글 2바이트", plain(15.0, 1.2), color = color)
            }
            Glyph(R.drawable.ic_undo, "분량 기준으로 돌아가기", Modifier.padding(start = 6.dp), onClick = back)
        } else {
            ChoiceStrip(LimitUnit.entries, limit.unit, Modifier.weight(1f), chooseUnit, label = {
                when (it) {
                    LimitUnit.Chars -> "공백 포함 글자 수"
                    LimitUnit.CharsNoSpace -> "공백 제외 글자 수"
                    else -> it.label
                }
            }) { unit, color -> Box(Modifier.clearAndSetSemantics { }) { UnitMark(unit, color) } }
        }
    }
}

/** 한 테두리 안의 선택지. 색을 구별하기 어려워도 밑줄로 선택한 칸이 보인다. */
@Composable
private fun <T> ChoiceStrip(
    items: List<T>, selected: T, modifier: Modifier, choose: (T) -> Unit,
    label: ((T) -> String)? = null, mark: @Composable (T, Color) -> Unit,
) {
    val outline = if (LocalNight.current) Color(0xFF8592B0) else Color(0xFF68718A)
    val shape = RoundedCornerShape(9.dp)
    Row(modifier.height(48.dp).padding(vertical = 2.dp).clip(shape).border(1.dp, outline, shape).selectableGroup()) {
        items.forEachIndexed { i, item ->
            if (i > 0) Box(Modifier.width(1.dp).fillMaxHeight().background(outline.copy(alpha = .65f)))
            val description = label?.invoke(item)
            val semantics = if (description == null) Modifier else Modifier.semantics { contentDescription = description }
            Segment(item == selected, { choose(item) }, semantics) { color -> mark(item, color) }
        }
    }
}

@Composable
private fun RowScope.Segment(
    chosen: Boolean, choose: () -> Unit, modifier: Modifier = Modifier, content: @Composable (Color) -> Unit,
) {
    Box(modifier.weight(1f).fillMaxHeight()
        .background(if (chosen) WritingColors.Selected else Color.Transparent)
        .selectable(chosen, role = Role.RadioButton, onClick = choose), Alignment.Center) {
        content(if (chosen) Crayon.Blue else Crayon.Ink)
        if (chosen) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp)
            .size(22.dp, 2.dp).background(Crayon.Blue, RoundedCornerShape(1.dp)))
    }
}

@Composable
private fun UnitMark(unit: LimitUnit, color: Color) {
    val style = plain(17.0, 1.2)
    when (unit) {
        LimitUnit.Bytes -> FitTxt("Byte", style, color = color)
        LimitUnit.Chars -> Row(verticalAlignment = Alignment.CenterVertically) {
            Txt("가", style, color = color)
            Canvas(Modifier.padding(start = 2.dp, end = 2.dp, top = 6.dp).size(10.dp, 4.dp)) {
                val w = 1.5.dp.toPx()
                drawLine(color, Offset.Zero, Offset(0f, size.height), w, StrokeCap.Round)
                drawLine(color, Offset(0f, size.height), Offset(size.width, size.height), w, StrokeCap.Round)
                drawLine(color, Offset(size.width, size.height), Offset(size.width, 0f), w, StrokeCap.Round)
            }
            Txt("나", style, color = color)
        }
        LimitUnit.CharsNoSpace -> FitTxt("가나", style, color = color)
        LimitUnit.None -> FitTxt("∞", plain(25.0, 1.1), color = color)
    }
}
