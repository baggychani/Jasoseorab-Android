package io.github.baggychani.jasoseorab.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import io.github.baggychani.jasoseorab.R
import io.github.baggychani.jasoseorab.core.Deadline

/** 터치 제스처와 낭독기·키보드의 실행 동작을 분리한다. */
@Composable
internal fun Modifier.openOnDoubleTap(label: String, open: (Rect) -> Unit): Modifier {
    val position = remember { Place() }
    val action by rememberUpdatedState(open)
    var focused by remember { mutableStateOf(false) }
    fun activate() = action(position.rect)
    return place(position).focusRing(focused)
        .semantics(mergeDescendants = true) {
            role = Role.Button
            onClick(label) { activate(); true }
        }
        .onFocusChanged { focused = it.isFocused }
        .onKeyEvent {
            if (it.key != Key.Enter && it.key != Key.NumPadEnter && it.key != Key.DirectionCenter && it.key != Key.Spacebar) false
            else {
                if (it.type == KeyEventType.KeyUp) activate()
                true
            }
        }
        .focusable()
        .pointerInput(Unit) { detectTapGestures(onDoubleTap = { activate() }) }
}

internal fun shortTime(value: String): String {
    val time = Deadline.time(value)
    return if (time.endsWith(":00")) "${time.take(2).removePrefix("0")}시" else time
}

internal fun shortDeadline(value: String): String {
    val date = Deadline.date(value) ?: return ""
    val day = "월화수목금토일"[date.dayOfWeek.value - 1]
    return "${date.monthValue}월 ${date.dayOfMonth}일 ($day) ${shortTime(value)}".trimEnd()
}

@Composable
internal fun DeadlineClock(deadline: String) {
    if (deadline.isEmpty() || !Deadline.isValid(deadline)) return
    var visible by remember(deadline) { mutableStateOf(false) }
    Box {
        Box(Modifier.size(44.dp).semantics { contentDescription = "마감 보기" }.press { visible = true }, Alignment.Center) {
            val ink = Crayon.Ink
            Canvas(Modifier.size(22.dp)) {
                val r = size.minDimension / 2
                drawCircle(Crayon.Yellow, r * .93f)
                drawCircle(Crayon.Cream, r * .71f)
                drawCircle(ink, r * .92f, style = Stroke(1.7.dp.toPx()))
                drawLine(Crayon.FixedInk, center, center - Offset(0f, r * .50f), 1.8.dp.toPx(), StrokeCap.Round)
                drawLine(Crayon.FixedInk, center, center + Offset(r * .36f, r * .21f), 1.8.dp.toPx(), StrokeCap.Round)
                drawCircle(Crayon.FixedInk, 1.25.dp.toPx())
            }
        }
        if (visible) {
            val days = Deadline.daysLeft(deadline, today()) ?: return
            val offset = with(LocalDensity.current) { IntOffset(0, 44.dp.roundToPx()) }
            Popup(alignment = Alignment.TopEnd, offset = offset, onDismissRequest = { visible = false },
                properties = PopupProperties(focusable = true)) {
                Column(Modifier.padding(6.dp)
                    .shadow(6.dp, RoundedCornerShape(10.dp)).art(R.drawable.card)
                    .padding(horizontal = 18.dp, vertical = 12.dp)) {
                    Txt(Deadline.label(days), plain(16.0, 1.3, 700), color = Crayon.Blue)
                    Txt(shortDeadline(deadline), plain(15.0, 1.4), Modifier.padding(top = 4.dp))
                }
            }
        }
    }
}
