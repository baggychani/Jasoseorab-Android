package io.github.baggychani.jasoseorab

import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import io.github.baggychani.jasoseorab.ui.Room

class MainActivity : ComponentActivity() {
    private val app get() = application as JasoseorabApp

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 좁은 핸드폰에서만 서랍장을 세운다. 큰 화면과 분할 창은 기기 방향 그대로 쓴다.
        requestedOrientation = if (isInMultiWindowMode || resources.configuration.smallestScreenWidthDp >= 600)
            ActivityInfo.SCREEN_ORIENTATION_USER else ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT
        val clear = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT)
        enableEdgeToEdge(clear, clear)
        window.isNavigationBarContrastEnforcedCompat = false
        setContent { Room(app.desk, app.art, app.link, app.update, app.bell) }
        if (savedInstanceState == null) opened(intent)
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); opened(intent) }
    /** 마감 알림을 눌러서 열렸다. */
    private fun opened(intent: Intent) { if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) intent.getStringExtra(Bell.OPEN)?.let { app.bell.opening = it } }

    override fun onStart() {
        super.onStart()
        app.bell.look()
        app.link.awake()
        app.update.awake()
    }

    /** 다른 앱으로 넘어가는 순간, 기다리던 글까지 모두 저장한다. */
    override fun onStop() {
        super.onStop()
        app.desk.saveNow()
        app.link.asleep()
        app.update.asleep()
    }
}

private var android.view.Window.isNavigationBarContrastEnforcedCompat: Boolean
    get() = android.os.Build.VERSION.SDK_INT >= 29 && isNavigationBarContrastEnforced
    set(value) { if (android.os.Build.VERSION.SDK_INT >= 29) isNavigationBarContrastEnforced = value }
