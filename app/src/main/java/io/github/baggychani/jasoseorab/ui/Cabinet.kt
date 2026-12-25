package io.github.baggychani.jasoseorab.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** slot은 서랍장 구멍의 위치, y는 닫힌 앞판의 위치, h는 앞판의 높이(rem). 지원서 칸은 로고처럼 살짝 열려 있다. */
enum class Drawer(val label: String, val slot: Float, val y: Float, val h: Float) {
    Apps("지원서", 21.9f, 25.1f, 13.4f),
    Notes("소재 창고", 39.6f, 39.6f, 9.8f),
    Specs("자격·스펙", 50.4f, 50.4f, 9.8f),
}

/** 화면의 크기(px). rem은 시안의 1rem이다. */
data class Frame(val w: Float, val h: Float, val rem: Float, val top: Float, val bottom: Float) {
    /** 낮은 화면에서는 서랍장 전체를 줄인다. */
    val k = min(1f, (h - top - bottom) / (72 * rem))
    val oy = top + (h - top - bottom - 72 * rem * k) / 2
    /** 서랍을 열었을 때 위에 내려오는 서랍장 윗판의 아랫선 */
    val head = top + 7.4f * rem
}

private const val OPEN = 1.16f
fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

/**
 * 서랍장의 움직임. p가 0이면 닫힌 것이고 1이면 다 연 것이다.
 * 손을 떼면 용수철처럼 목표까지 가고, 닫힐 때는 턱 하고 부딪힌다. 수치는 HTML 시안과 같다.
 */
@Stable
class Cabinet(private val scope: CoroutineScope, active: Drawer = Drawer.Apps, open: Boolean = false) {
    var frame by mutableStateOf(Frame(1f, 1f, 1f, 0f, 0f))
    var active by mutableStateOf(active); private set
    var open by mutableStateOf(open); private set
    var p by mutableFloatStateOf(if (open) 1f else 0f); private set
    var calm = false
    var onBump: () -> Unit = {}
    private var speed = 0f
    private var job: Job? = null

    fun go(drawer: Drawer, to: Boolean, velocity: Float = 0f) {
        if (drawer != active) { active = drawer; p = 0f; speed = 0f }
        open = to; speed = velocity
        job?.cancel()
        if (calm) { p = goal; speed = 0f; return }
        job = scope.launch {
            var last = withFrameNanos { it }
            while (!settled()) withFrameNanos { now -> step(min(.032f, (now - last) / 1e9f)); last = now }
            p = goal; speed = 0f
        }
    }

    private val goal get() = if (open) 1f else 0f
    private fun settled() = abs(p - goal) < .0008f && abs(speed) < .02f
    private fun step(dt: Float) = repeat(4) {
        speed += (-230 * (p - goal) - 24 * speed) * dt / 4
        p += speed * dt / 4
        if (p < 0) { if (speed < -1.2f) onBump(); p = 0f; speed *= -.22f }
    }

    /** 손으로 잡는다. 다른 서랍이 열려 있으면 잡을 수 없다. */
    fun grab(drawer: Drawer): Boolean {
        if (drawer != active) { if (p > .01f) return false; active = drawer }
        job?.cancel(); speed = 0f
        return true
    }
    fun drag(to: Float) { p = if (to > 1) 1 + (to - 1) * .18f else max(0f, to) }
    fun release(from: Float, velocity: Float) = go(active, if (abs(velocity) > .7f) velocity > 0 else p > (if (from > .5f) .72f else .28f), velocity.coerceIn(-6f, 6f))

    /** 손가락이 이만큼 움직이면 끝까지 열린다. */
    fun span(d: Drawer) = max(26 * frame.rem, end(d) - frame.oy - d.y * frame.rem * frame.k)

    // ---------- 자리 ----------
    private val q get() = max(0f, p)
    val headShown get() = min(1f, q)
    val zoom get() = lerp(1f, 1.18f, q)
    val roomY get() = lerp(0f, frame.head - slot(active) * 1.18f, q)
    private fun slot(d: Drawer) = frame.oy + d.slot * frame.rem * frame.k
    private fun end(d: Drawer) = frame.h - d.h * OPEN * frame.rem + .8f * frame.rem

    fun frontY(d: Drawer): Float { val home = frame.oy + d.y * frame.rem * frame.k; return if (d == active) lerp(home, end(d), p) else roomY + zoom * home }
    fun frontScale(d: Drawer) = if (d == active) lerp(frame.k, OPEN, p) else frame.k * zoom
    fun frontShade(d: Drawer) = if (d == active) min(1f, q * 3) else 0f

    fun insideSeen(d: Drawer) = d == Drawer.Apps || d == active && q > .002f
    fun insideY(d: Drawer) = if (d == active) lerp(slot(d), frame.head, q) else roomY + zoom * slot(d)
    fun insideScale(d: Drawer) = if (d == active) lerp(frame.k * .825f, 1f, q) else frame.k * zoom * .825f
    /** 앞판에 가려지지 않는 높이 */
    fun insideHeight(d: Drawer) = max(0f, (frontY(d) + 3 * frame.rem - insideY(d)) / insideScale(d))

    /** 닫혀 있을 때 종이는 앞판 뒤에 모두 숨어 있고, 당기는 만큼 올라오며 펼쳐진다. at은 목록에서 n번째 종이가 놓인 자리 */
    fun fold(d: Drawer, n: Int, at: Float): Float {
        val f = if (d == active) 1 - min(1f, q / .88f) else 1f
        return if (f == 0f) 0f else f * ((5.2f + min(n, 3) * .5f) * frame.rem - at)
    }
    /** 종이가 겹쳐 있는 동안에는 글을 비워 둔다. 글자가 다음 종이에 잘려 보이지 않게, 거의 다 펼쳐진 다음 나타난다. */
    fun inkShown(d: Drawer) = if (d == active) ((q - .5f) / .35f).coerceIn(0f, 1f) else 0f
    /** 벽에 붙은 것들. 윗판이 내려와 덮기 전에 먼저 비켜 준다. */
    val wallShown get() = (1 - q * 3.2f).coerceIn(0f, 1f)
}

/** 위에서부터 정해진 높이만 보이게 자른다. */
class TopSlice(private val height: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density) = Outline.Rectangle(Rect(0f, 0f, size.width, height.coerceAtMost(size.height)))
}
