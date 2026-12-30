package io.github.baggychani.jasoseorab.ui

import android.content.Context
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import io.github.baggychani.jasoseorab.BuildConfig
import io.github.baggychani.jasoseorab.R

internal enum class ScreenMode(val key: String, val label: String) {
    Light("light", "라이트"), Dark("dark", "다크"), Auto("auto", "자동");

    fun isDark(systemDark: Boolean) = this == Dark || this == Auto && systemDark
}

/** 화면 모드는 이 핸드폰에만 기억한다. 지원서와 PC 연동 데이터에는 쓰지 않는다. */
internal class Appearance(context: Context) {
    private val preferences = context.getSharedPreferences("room", Context.MODE_PRIVATE)
    var mode by mutableStateOf(ScreenMode.entries.find { it.key == preferences.getString("mode", null) } ?: ScreenMode.Auto)
        private set

    fun choose(value: ScreenMode) {
        mode = value
        preferences.edit { putString("mode", value.key) }
    }
}

internal val LocalAppearance = staticCompositionLocalOf<Appearance> { error("화면 모드가 없음") }

@Composable
internal fun ColumnScope.AppearancePage() {
    val display = LocalAppearance.current
    val choose = LocalModeChoice.current
    val pages = LocalPages.current
    val sheet = LocalSheet.current
    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.SpaceEvenly, horizontalAlignment = Alignment.CenterHorizontally) {
        Grab { Txt("화면 모드", hand(25.0), Modifier.align(Alignment.CenterHorizontally).semantics { heading() }) }
        Row(Modifier.fillMaxWidth().padding(horizontal = 22.dp).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            for (mode in ScreenMode.entries) {
                val chosen = mode == display.mode
                val icon = remember { Place() }
                // 색이 이전 표시를 지나간 뒤 새 체크와 밑줄이 나타난다.
                val emphasis = animateFloatAsState(
                    if (chosen) 1f else 0f, if (chosen) tween(160, delayMillis = 120) else tween(55),
                    label = "화면 모드 선택",
                )
                Column(Modifier.weight(1f).height(112.dp).semantics { selected = chosen }.press { choose(mode, icon.rect.center) },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically)) {
                    val outline = if (LocalNight.current) ivory else pen
                    Canvas(Modifier.size(52.dp).place(icon)) {
                        design(64f, 64f) {
                            when (mode) {
                                ScreenMode.Light -> sun(outline)
                                ScreenMode.Dark -> moon(outline)
                                ScreenMode.Auto -> cycle(outline)
                            }
                        }
                    }
                    Box(contentAlignment = Alignment.Center) {
                        FitTxt(mode.label, plain(15.0, 1.3, 500))
                        Canvas(Modifier.align(Alignment.CenterStart).offset(x = (-17).dp).size(13.dp).graphicsLayer { alpha = emphasis.value }) {
                            design(16f, 16f) { sketch(checkMark, line = outline, w = 2.2f) }
                        }
                    }
                    val underline = Crayon.Blue
                    Canvas(Modifier.size(60.dp, 5.dp).graphicsLayer { scaleX = emphasis.value; alpha = emphasis.value }) {
                        design(60f, 5f) { sketch(chosenLine, line = underline, w = 3f) }
                    }
                }
            }
        }
        Column(Modifier.padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            for (line in listOf("자소서랍 ${BuildConfig.VERSION_NAME}", "글꼴 히조이체, Pretendard (OFL)"))
                Txt(line, plain(11.0, 1.5, 435), color = Crayon.Soft.copy(alpha = .8f), lines = 1)
        }
    }
    Acts { Btn("닫기", R.drawable.btn_blue) { pages.close(sheet) } }
}

private val pen = Color(0xFF202444)
private val lapis = Color(0xFF405CB2)
private val gold = Color(0xFFFFCB53)
private val ivory = Color(0xFFFFFAEC)
private val steel = Color(0xFFBDCCE0)

private fun stroke(data: String) = PathParser().parsePathString(data).toPath()

private val checkMark = stroke("M2 8 L6 12 L14 4")
private val chosenLine = stroke("M3 3 Q26 1 57 2")
private val toolShadow = stroke("M7 43 Q28 41 81 31 Q89 36 75 39 L11 49 Q6 49 7 43Z")
private val spanner = stroke("M11 -6 Q33 -5 56 -6 C61 -16 75 -19 83 -10 L70 -8 L67 0 L72 8 L85 7 C80 16 63 18 56 6 L10 7 Q2 5 4 -1 Q4 -5 11 -6Z")
private val grip = stroke("M7 -7 Q26 -8 48 -7 L48 7 L8 8 Q-1 5 2 -2 Q2 -6 7 -7Z")
private val gripGlint = stroke("M18 -3 Q30 -4 41 -3")
private val steelGlint = stroke("M60 -5 Q66 -13 74 -12")
private val sunRay = stroke("M32 5 L31.6 11")
private val sunDisc = stroke("M32 16 C53 16 54 48 32 48 C10 49 11 16 32 16Z")
private val sunGlint = stroke("M21 29 Q22 23 29 21")
private val crescent = stroke("M30 11 C20 32 36 47 54 36 C49 59 20 59 12 41 C4 24 18 11 30 11Z")
private val moonGlint = stroke("M15 31 Q14 24 21 19")
private val star = stroke("M43 6 L46 15 L55 18 L46 21 L43 30 L40 21 L32 18 L40 15Z")
private val cycleArrows = stroke("M37 10 Q51 12 53 24 L47 20 M53 24 L56 17 M27 54 Q13 53 11 40 L17 44 M11 40 L8 47")

private fun DrawScope.sketch(path: Path, fill: Color? = null, line: Color = pen, w: Float = 2.6f) {
    if (fill != null) drawPath(path, fill)
    drawPath(path, line, style = Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

private fun DrawScope.design(width: Float, height: Float, block: DrawScope.() -> Unit) {
    scale(size.width / width, size.height / height, pivot = Offset.Zero, block = block)
}

/** 서랍장 오른발 밑에 바닥을 조금 남긴다. 작은 화면에서는 터치 영역만 위로 넓힌다. */
@Composable
internal fun Wrench(enabled: Boolean, frame: Frame, open: (Rect) -> Unit) {
    val touch = (60f / frame.k.coerceAtLeast(.5f)).coerceIn(60f, 92f)
    Box(Modifier.offset(302.dp, (720f - touch).dp).size(83.dp, touch.dp)
        .semantics { contentDescription = "화면 모드와 버전" }.press(enabled, onClick = open)) {
        Canvas(Modifier.align(Alignment.BottomEnd).padding(end = 5.dp).size(74.dp, 37.dp)) {
            design(92f, 53f) {
                sketch(toolShadow, pen.copy(.18f), Color.Transparent)
                translate(0f, 28f) {
                    rotate(-6f, Offset(46f, 0f)) {
                        sketch(spanner, steel)
                        sketch(grip, lapis)
                        drawCircle(ivory, 3.5f, Offset(10f, .2f))
                        drawCircle(pen, 3.5f, Offset(10f, .2f), style = Stroke(1.5f))
                        sketch(gripGlint, line = ivory, w = 1.75f)
                        sketch(steelGlint, line = ivory, w = 2.3f)
                    }
                }
            }
        }
    }
}

private fun DrawScope.sun(outline: Color) {
    repeat(8) { i -> rotate(45f * i, Offset(32f, 32f)) { sketch(sunRay, line = outline, w = 3.2f) } }
    sketch(sunDisc, gold, outline)
    sketch(sunGlint, line = ivory, w = 3f)
}

private fun DrawScope.moon(outline: Color) {
    sketch(crescent, lapis, outline)
    sketch(moonGlint, line = steel)
    sketch(star, gold, outline, w = 2f)
}

private fun DrawScope.cycle(outline: Color) {
    scale(.60f, Offset.Zero) { sun(outline) }
    translate(24f, 24f) { scale(.64f, Offset.Zero) { moon(outline) } }
    sketch(cycleArrows, line = outline, w = 2.1f)
}
