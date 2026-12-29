package io.github.baggychani.jasoseorab.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import io.github.baggychani.jasoseorab.core.ProjectStatus

@Composable
internal fun StatusLine(current: ProjectStatus, choose: (ProjectStatus) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    Line("진행 상태", Modifier.press(label = "진행 상태 변경") {
        focus.clearFocus()
        open = true
    }) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Txt(current.label, plain(16.0, 1.4))
                val ink = Crayon.Soft
                Canvas(Modifier.size(20.dp)) {
                    val y = if (open) .62f else .38f
                    val tip = Offset(center.x, size.height * (1f - y))
                    for (x in listOf(.24f, .76f)) {
                        drawLine(ink, Offset(size.width * x, size.height * y), tip, 1.8.dp.toPx(), StrokeCap.Round)
                    }
                }
            }
            if (open) {
                // 새 창에서도 종이의 글자 배율과 칸 너비를 그대로 쓴다.
                val paperDensity = LocalDensity.current
                val width = maxWidth
                Popup(StatusMenuPosition, onDismissRequest = { open = false }, properties = PopupProperties(focusable = true)) {
                    CompositionLocalProvider(LocalDensity provides paperDensity) {
                        StatusOptions(current, Modifier.width(width + 12.dp)) { status ->
                            open = false
                            if (status != current) choose(status)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusOptions(current: ProjectStatus, modifier: Modifier, choose: (ProjectStatus) -> Unit) {
    Column(modifier.padding(6.dp).shadow(6.dp, RoundedCornerShape(10.dp)).background(WritingColors.Paper)
        .semantics { paneTitle = "진행 상태" }.selectableGroup()
        .verticalScroll(rememberScrollState()).padding(vertical = 4.dp)) {
        for (status in ProjectStatus.entries) {
            val selected = status == current
            val ink = if (selected) Crayon.Blue else Crayon.Ink
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .background(if (selected) WritingColors.Selected else Color.Transparent)
                .selectable(selected, role = Role.RadioButton) { choose(status) }.padding(horizontal = 16.dp),
                Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Txt(status.label, plain(16.0, 1.4), color = ink)
                if (selected) Canvas(Modifier.size(18.dp)) {
                    val mid = Offset(size.width * .38f, size.height * .73f)
                    drawLine(ink, Offset(size.width * .12f, center.y), mid, 2.dp.toPx(), StrokeCap.Round)
                    drawLine(ink, mid, Offset(size.width * .88f, size.height * .23f), 2.dp.toPx(), StrokeCap.Round)
                }
            }
        }
    }
}

/** 평소에는 현재 값 아래에, 아래쪽이 좁으면 위에 펼친다. */
private object StatusMenuPosition : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize,
    ): IntOffset {
        val maxY = (windowSize.height - popupContentSize.height).coerceAtLeast(0)
        val below = windowSize.height - anchorBounds.bottom
        val y = if (below >= popupContentSize.height || below >= anchorBounds.top) anchorBounds.bottom
            else anchorBounds.top - popupContentSize.height
        return IntOffset(anchorBounds.center.x - popupContentSize.width / 2, y.coerceIn(0, maxY))
    }
}
