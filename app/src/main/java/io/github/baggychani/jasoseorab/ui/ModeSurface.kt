package io.github.baggychani.jasoseorab.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.hypot
import kotlin.math.max

internal val LocalModeChoice = compositionLocalOf<(ScreenMode, Offset) -> Unit> { error("화면 모드 선택") }

/** 모드 창이 떠 있을 때만 서랍장과 종이를 한 장으로 그린다. 글을 쓰는 동안에는 레이어를 두지 않는다. */
@Composable
internal fun ModeSurface(enabled: Boolean, content: @Composable BoxScope.() -> Unit) {
    val display = LocalAppearance.current
    val systemDark = isSystemInDarkTheme()
    val reveal = if (enabled) {
        val layer = rememberGraphicsLayer()
        val scope = rememberCoroutineScope()
        remember(layer, scope) { ModeReveal(layer, scope) }
    } else null
    val choose = remember(display, reveal, systemDark) {
        { next: ScreenMode, center: Offset ->
            if (reveal == null) display.choose(next)
            else reveal.select(display, next, center, systemDark)
        }
    }
    CompositionLocalProvider(LocalModeChoice provides choose) {
        Box(Modifier.fillMaxSize().then(reveal?.surface ?: Modifier), content = content)
    }
}

private class ModeReveal(private val layer: GraphicsLayer, private val scope: CoroutineScope) {
    private var change: Job? = null
    private var previous by mutableStateOf<ImageBitmap?>(null)
    private var origin = Offset.Zero
    private val progress = Animatable(0f)
    private val circle = Path()

    fun select(display: Appearance, next: ScreenMode, center: Offset, systemDark: Boolean) {
        change?.cancel()
        if (next.isDark(systemDark) == display.mode.isDark(systemDark)) {
            previous = null
            display.choose(next)
            return
        }
        change = scope.launch {
            val image = try {
                layer.toImageBitmap()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                null
            }
            progress.snapTo(0f)
            origin = center
            previous = image
            display.choose(next)
            if (image != null) {
                try {
                    progress.animateTo(1f, tween(420, easing = CubicBezierEasing(.24f, .04f, .22f, 1f)))
                } finally {
                    if (previous === image) previous = null
                }
            }
        }
    }

    val surface = Modifier.drawWithContent {
        layer.record { this@drawWithContent.drawContent() }
        drawLayer(layer)
        val old = previous ?: return@drawWithContent
        if (old.width != size.width.toInt() || old.height != size.height.toInt()) return@drawWithContent
        val radius = hypot(max(origin.x, size.width - origin.x), max(origin.y, size.height - origin.y))
        circle.reset()
        circle.addOval(Rect(origin, radius * progress.value))
        clipPath(circle, ClipOp.Difference) { drawImage(old) }
    }
}
