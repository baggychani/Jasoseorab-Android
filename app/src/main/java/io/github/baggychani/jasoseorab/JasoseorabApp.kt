package io.github.baggychani.jasoseorab

import android.app.Application
import io.github.baggychani.jasoseorab.core.Store
import io.github.baggychani.jasoseorab.ui.Art
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

/** 화면이 돌아가거나 다시 만들어져도 책상은 하나다. */
class JasoseorabApp : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    lateinit var desk: Desk private set
    lateinit var art: Art private set
    lateinit var link: PcLink private set
    lateinit var update: Update private set
    lateinit var bell: Bell private set
    /** 글을 다 읽었다. */
    lateinit var opened: Job private set

    override fun onCreate() {
        super.onCreate()
        desk = Desk(Store(File(filesDir, "data"), private = Samples::owns), scope)
        art = Art(resources)
        link = PcLink(this, desk, scope)
        update = Update(this, desk, scope).also { it.open() }
        bell = Bell(this, desk)
        opened = scope.launch { desk.open(); link.open(); bell.tick() }
        scope.launch { art.load() }
    }
}
