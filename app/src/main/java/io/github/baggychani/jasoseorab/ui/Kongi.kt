package io.github.baggychani.jasoseorab.ui

import android.graphics.ImageDecoder
import android.graphics.drawable.Animatable2
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.widget.ImageView
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import io.github.baggychani.jasoseorab.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private class Moves(val idle: AnimatedImageDrawable, val play: AnimatedImageDrawable)

/** 연필을 든 콩이. 평소에는 가만히 숨 쉬고, 누르면 한 번 논다. 가려져 있을 때는 쉰다. */
@Composable
fun Kongi(modifier: Modifier, night: Boolean, awake: Boolean) {
    val context = LocalContext.current
    val moves by produceState<Moves?>(null, night) {
        value = withContext(Dispatchers.IO) {
            fun read(id: Int) = ImageDecoder.decodeDrawable(ImageDecoder.createSource(context.resources, id)) as? AnimatedImageDrawable
            runCatching { Moves(read(if (night) R.raw.kongi_idle_dark else R.raw.kongi_idle_light)!!, read(if (night) R.raw.kongi_click_dark else R.raw.kongi_click_light)!!) }.getOrNull()
        }?.apply { idle.repeatCount = AnimatedImageDrawable.REPEAT_INFINITE; play.repeatCount = 0 }
    }
    var playing by remember(moves) { mutableStateOf(false) }
    val seen = LocalLifecycleOwner.current.lifecycle.currentStateAsState().value.isAtLeast(Lifecycle.State.RESUMED) && awake
    LaunchedEffect(moves, playing, seen) {
        val m = moves ?: return@LaunchedEffect
        if (!seen) { m.idle.stop(); m.play.stop(); playing = false; return@LaunchedEffect }
        if (!playing) { m.idle.start(); return@LaunchedEffect }
        m.idle.stop()
        m.play.clearAnimationCallbacks()
        m.play.registerAnimationCallback(object : Animatable2.AnimationCallback() { override fun onAnimationEnd(drawable: Drawable?) { playing = false } })
        m.play.start()
    }
    Box(modifier.semantics { contentDescription = "콩이와 놀기" }.press(awake) { if (moves != null) playing = true }) {
        AndroidView({ ImageView(it).apply { scaleType = ImageView.ScaleType.FIT_CENTER } }, Modifier.fillMaxSize(), update = { it.setImageDrawable(if (playing) moves?.play else moves?.idle) })
    }
}
