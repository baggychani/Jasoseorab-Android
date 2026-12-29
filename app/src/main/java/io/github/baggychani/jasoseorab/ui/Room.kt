package io.github.baggychani.jasoseorab.ui

import android.Manifest
import android.content.Context
import android.os.Build
import android.provider.Settings
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.core.content.edit
import androidx.core.view.WindowCompat
import io.github.baggychani.jasoseorab.Bell
import io.github.baggychani.jasoseorab.Desk
import io.github.baggychani.jasoseorab.PcLink
import io.github.baggychani.jasoseorab.R
import io.github.baggychani.jasoseorab.Toast
import io.github.baggychani.jasoseorab.Update
import io.github.baggychani.jasoseorab.core.Deadline
import io.github.baggychani.jasoseorab.core.Project
import io.github.baggychani.jasoseorab.core.tracksDeadline
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.min
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

val LocalBell = compositionLocalOf<Bell> { error("알림이 없음") }

/** 서랍장이 있는 방. 벽과 바닥, 서랍장, 뽑아 놓은 종이까지 화면 전부다. */
@Composable
fun Room(desk: Desk, art: Art, link: PcLink, update: Update, bell: Bell) {
    val context = LocalContext.current
    val display = remember(context) { Appearance(context) }
    val night = display.mode.isDark(isSystemInDarkTheme())
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val outside = LocalDensity.current
        val rem = min(constraints.maxWidth.toFloat(), 440 * outside.density) / 39
        val frame = Frame(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat(), rem, WindowInsets.statusBars.getTop(outside).toFloat(), WindowInsets.navigationBars.getBottom(outside).toFloat())
        // 여기부터 10.dp는 시안의 1rem이다. 글씨는 핸드폰의 글자 크기 설정을 따르되, 종이를 벗어나지 않을 만큼만 키운다.
        CompositionLocalProvider(
            LocalDensity provides Density(rem / 10, outside.fontScale.coerceIn(.9f, 1.3f)),
            LocalArt provides art,
            LocalBell provides bell,
            LocalAppearance provides display,
            LocalNight provides night,
            LocalInk provides if (night) Crayon.NightInk else Crayon.FixedInk,
            LocalTextSelectionColors provides if (night) TextSelectionColors(Color(0xFFAFCBFF), Color(0x66597DC8))
                else TextSelectionColors(Crayon.FixedBlue, Crayon.Yellow.copy(alpha = .55f)),
        ) {
            if (desk.failed) Failed(desk)
            else {
                val shown by animateFloatAsState(if (art.ready && desk.ready) 1f else 0f, tween(250), label = "방")
                if (art.ready && desk.ready) Box(Modifier.alpha(shown)) { Inside(desk, link, update, bell, frame) }
            }
        }
    }
}

@Composable
private fun BoxScope.Failed(desk: Desk) {
    val scope = rememberCoroutineScope()
    Column(Modifier.align(Alignment.Center).padding(30.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Txt("글을 불러오지 못했어요", hand(24.0), color = onWall())
        Txt("글은 핸드폰에 그대로 있어요.", plain(15.0), Modifier.padding(top = TitleInfoGap), color = onWall())
        Row { Btn("다시 열기", R.drawable.btn_yellow) { scope.launch { desk.open() } } }
    }
}

@Composable
private fun onWall() = if (LocalNight.current) Crayon.Night else Crayon.Ink

@Composable
private fun Inside(desk: Desk, link: PcLink, update: Update, bell: Bell, frame: Frame) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val view = LocalView.current
    val calm = remember { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
    val cabinet = rememberSaveable(saver = listSaver<Cabinet, Any>({ listOf(it.active.name, it.open) }, { Cabinet(scope, Drawer.valueOf(it[0] as String), it[1] as Boolean) })) { Cabinet(scope) }
    val pages = rememberSaveable(saver = listSaver<Pages, String>({ p -> p.stack.filterNot { it.leaving }.mapNotNull { it.page.note() } }, { notes ->
        Pages(scope).apply { notes.mapNotNull(Page::read).forEach { stack += Sheet(it, null, shown = true) } }
    })) { Pages(scope) }
    cabinet.frame = frame
    cabinet.calm = calm; pages.calm = calm
    pages.locked = { desk.receiving }
    RestoreAnswers(desk, pages)
    cabinet.onBump = { view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }

    BackHandler(cabinet.open || pages.top != null) { if (desk.receiving) return@BackHandler; if (pages.top != null) pages.close() else cabinet.go(cabinet.active, false) }
    val front = pages.top?.page
    val light = !LocalNight.current
    val lightBackground = light && (front?.edits == true || !cabinet.open && front == null)
    BarColors(lightBackground, lightBackground || (light && front is Page.App))
    // 종이에 쓰는 동안에는 PC의 글을 넣지 않고, 다 덮으면 맞춘다.
    SideEffect { link.editing = { pages.stack.any { it.page.edits } } }
    val editing = pages.stack.any { it.page.edits }
    var edited by remember { mutableStateOf(false) }
    LaunchedEffect(editing) { if (editing) edited = true else if (edited) { edited = false; link.nudge() } }
    // 쓰던 종이가 되펼쳐져 있는지 알고 난 다음에 첫 글을 받는다.
    LaunchedEffect(link.linked) { if (link.linked) link.sync() }
    // 처음 열면 PC와 잇는 종이부터 보여 준다. 새 버전 소식은 서랍장 앞에 있을 때만 펼치고, 쓰는 중에는 끼어들지 않는다.
    LaunchedEffect(Unit) { if (!link.greeted && !link.linked) { delay(500); if (pages.stack.isEmpty()) pages.open(Page.Drive) } else if (update.news.isNotEmpty()) { delay(500); if (pages.stack.isEmpty() && !cabinet.open) pages.open(Page.News) } }
    LaunchedEffect(update.knocks) { if (update.knocks > 0 && (link.greeted || link.linked)) { delay(700); if (pages.stack.isEmpty() && !cabinet.open && update.news.isEmpty()) pages.open(Page.Update) } }
    // 마감이 바뀌면 알림도 다시 잡는다. 알려도 되는지는 알릴 마감이 생긴 뒤, 서랍장 앞에 있을 때 한 번만 묻는다.
    // 이름이나 마감이 같아도 보관한 지원서의 기존 알림은 바로 거둔다.
    val dues = desk.shelf.projects.filterNot { it.isArchived }.map { listOf(it.id, it.name, it.status, it.deadline) }
    LaunchedEffect(dues) { bell.tick() }
    val allow = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { bell.tick() }
    val free = pages.stack.isEmpty() && (link.greeted || link.linked)
    LaunchedEffect(dues, free) { if (free && Build.VERSION.SDK_INT >= 33 && bell.shouldAsk()) { delay(700); bell.nowAsked(); allow.launch(Manifest.permission.POST_NOTIFICATIONS) } }
    // 마감 알림을 누르면 그 지원서를 펼친다. 쓰던 글은 저장하고 덮는다.
    LaunchedEffect(bell.opening) {
        val id = bell.opening ?: return@LaunchedEffect
        snapshotFlow { desk.receiving }.first { !it }
        bell.opening = null
        if (desk.project(id)?.isArchived == false && pages.top?.page != Page.App(id)) { pages.closeAll(); cabinet.go(Drawer.Apps, true); pages.open(Page.App(id)) }
    }
    // 서랍을 한 번도 열어 보지 않았으면, 첫 칸이 한 번 달싹여 당길 수 있다고 알려 준다.
    val hints = remember { context.getSharedPreferences("room", Context.MODE_PRIVATE) }
    LaunchedEffect(Unit) { delay(900); if (!calm && !hints.getBoolean("opened", false) && cabinet.p == 0f && !cabinet.open && pages.stack.isEmpty()) cabinet.go(Drawer.Apps, false, 1.5f) }
    LaunchedEffect(cabinet.open) { if (cabinet.open) hints.edit { putBoolean("opened", true) } }

    CompositionLocalProvider(LocalPages provides pages) {
        val busy = pages.stack.any { !it.leaving }
        ModeSurface(enabled = !calm && front == Page.Appearance && busy) {
            Box(Modifier.fillMaxSize().graphicsLayer { behind(pages.stack, frame.w, frame.h) }.then(if (busy) Modifier.clearAndSetSemantics { } else Modifier)) {
                // 서랍장 위의 바로가기는 크기가 정해져 있어 글씨를 조금만 키운다.
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(1.1f))) { Stage(desk, link, update, cabinet, pages) }
                for (d in Drawer.entries) DrawerBox(d, desk, link, cabinet, Modifier.zIndex(if (d == cabinet.active) 5f else 1f))
                Head(desk, cabinet, Modifier.zIndex(6f))
            }
            val dim by animateFloatAsState(if (busy) .6f else 0f, tween(250), label = "어둡게")
            if (busy || dim > 0) Box(Modifier.fillMaxSize().drawBehind { drawRect(Crayon.Scrim, alpha = dim) }
                .then(if (busy) Modifier.pointerInput(Unit) { awaitEachGesture { awaitFirstDown().consume(); pages.close() } } else Modifier))
            PageStack(pages, frame.w, frame.h) { PageContent(it, desk, link, update) }
            Ball(pages, frame)
            CompositionLocalProvider(LocalNeat provides (pages.top?.neat == true)) { Notice(desk, frame) }
            if (desk.receiving) Box(Modifier.fillMaxSize().pointerInput(Unit) { })
        }
    }
}

@Composable
private fun BarColors(lightStatus: Boolean, lightNavigation: Boolean) {
    val window = LocalActivity.current?.window ?: return
    val view = LocalView.current
    SideEffect {
        WindowCompat.getInsetsController(window, view).let {
            it.isAppearanceLightStatusBars = lightStatus
            it.isAppearanceLightNavigationBars = lightNavigation
        }
    }
}

// ---------- 벽과 서랍장 ----------

private fun DrawScope.tile(image: ImageBitmap, top: Float, width: Float, height: Float) {
    val s = 440.dp.toPx() / image.width
    translate(0f, top) { scale(s, Offset.Zero) { drawRect(ShaderBrush(ImageShader(image, TileMode.Repeated, TileMode.Repeated)), Offset(-width * .3f / s, 0f), Size(width * 1.6f / s, height / s)) } }
}

@Composable
private fun Stage(desk: Desk, link: PcLink, update: Update, c: Cabinet, pages: Pages) {
    val f = c.frame
    val art = LocalArt.current
    val night = LocalNight.current
    val wall = art[if (night) R.drawable.wall_night else R.drawable.wall]
    val floor = art[if (night) R.drawable.floor_night else R.drawable.floor]
    val below = if (night) Color(0xFF533F31) else Color(0xFFE2B472)
    val idle = !c.open
    Box(Modifier.fillMaxSize().graphicsLayer { translationY = c.roomY; scaleX = c.zoom; scaleY = c.zoom; transformOrigin = TransformOrigin(.5f, 0f) }.drawBehind {
        tile(wall, 0f, size.width, size.height)
        val top = f.oy + 66 * f.rem * f.k
        drawRect(below, Offset(-size.width * .3f, top), Size(size.width * 1.6f, size.height))
        tile(floor, top, size.width, 300.dp.toPx())
    }.then(if (idle) Modifier else Modifier.clearAndSetSemantics { })) {
        Box(Modifier.align(Alignment.TopCenter).size(390.dp, 720.dp).graphicsLayer { translationY = f.oy; scaleX = f.k; scaleY = f.k; transformOrigin = TransformOrigin(.5f, 0f) }) {
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = c.wallShown }) {
                Row(Modifier.offset(18.dp, 10.dp).size(292.dp, 54.dp).press(idle) { pages.open(Page.Find, it) }.art(R.drawable.strip_search).padding(start = 18.dp, end = 12.dp),
                    Arrangement.spacedBy(11.dp), Alignment.CenterVertically) {
                    Pic(R.drawable.search, Modifier.size(30.dp))
                    Txt("답변과 소재 찾기", plain(16.0), Modifier.weight(1f), color = Crayon.Soft, lines = 1)
                }
                LinkPic(link, idle, pages.calm, Modifier.offset(317.dp, 8.dp)) { pages.open(Page.Drive, it) }
                HomeActions(desk, pages, idle, Modifier.offset(x = 18.dp))
            }
            Box(Modifier.offset(0.dp, 178.dp).size(390.dp, 520.dp).art(R.drawable.cab))
            val junk = desk.shelf.trash.size
            Box(Modifier.offset(101.dp, 603.dp).size(90.dp, 90.dp).semantics { contentDescription = if (junk > 0) "휴지통, ${junk}개" else "휴지통" }.press(idle) { pages.open(Page.Trash, it) }) {
                Pic(if (junk > 0) R.drawable.bin else R.drawable.bin_empty, Modifier.size(90.dp))
            }
            Txt(if (junk > 0) "휴지통 $junk" else "휴지통", hand(16.0, 1.0), Modifier.offset(101.dp, 695.dp).width(90.dp).clearAndSetSemantics { }, color = onWall(), lines = 1, align = TextAlign.Center)
            Box(Modifier.offset(200.dp, 603.dp).size(90.dp, 90.dp).semantics { contentDescription = "백업" }.press(idle) { pages.open(Page.Tools, it) }) { Pic(R.drawable.backup, Modifier.size(90.dp)) }
            Txt("백업", hand(16.0, 1.0), Modifier.offset(200.dp, 695.dp).width(90.dp).clearAndSetSemantics { }, color = onWall(), lines = 1, align = TextAlign.Center)
            Wrench(idle, f) { pages.open(Page.Appearance, it) }
            if (update.found != null) Box(Modifier.offset(12.dp, 680.dp).graphicsLayer { alpha = c.wallShown }.press(idle, "새 버전 보기") { pages.open(Page.Update, it) }.padding(4.dp)) { Tag("새 버전", art = R.drawable.tag_yellow, width = 92.dp, height = 36.dp) }
        }
    }
}

/** 왼쪽에서는 쓰기로 바로 가고, 오른쪽에서는 가장 가까운 마감의 지원서를 펼친다. */
@Composable
private fun HomeActions(desk: Desk, pages: Pages, enabled: Boolean, modifier: Modifier) {
    val now = currentMinute()
    val all = desk.shelf.projects
    val active = pages.answers.layout.active
    val last = remember(all, active) {
        // 직접 열었던 문항은 아직 한 글자도 쓰지 않았어도 다른 답변보다 먼저 보여 준다.
        val open = active?.let { tab -> all.find { it.id == tab.pid && !it.isArchived } }
        val question = active?.let { open?.question(it.qid) }
        if (open != null && question != null) open to question
        else all.asSequence().filter { it.tracksDeadline }.flatMap { p -> p.questions.asSequence().filterNot { it.isEmpty }.map { p to it } }
            .maxByOrNull { it.second.updatedAt }
    }
    val near = remember(all, now) { Deadline.next(all, now) }
    // 검색창과 서랍장 사이에서 카드의 중심은 그대로 둔다.
    val cardHeight = 100.dp
    Row(modifier.offset(y = 120.dp - cardHeight / 2).size(354.dp, cardHeight).art(R.drawable.card),
        verticalAlignment = Alignment.CenterVertically) {
        val resume = last?.let { (p, q) -> Page.Answer(p.id, q.id) }
        val half = Modifier.weight(1f).height(cardHeight)
        HomeAction(if (resume == null) "새 지원서 쓰기" else "이어서 쓰기",
            last?.first?.name ?: "지원 정보와 문항 입력",
            last?.let { (p, q) ->
                val number = p.questions.indexOfFirst { it.id == q.id } + 1
                "${number}번 문항 · ${p.limitOf(q).measuredText(q.content)}"
            }.orEmpty(),
            half.press(enabled) { pages.open(resume ?: Page.NewApp, it) }.padding(start = 24.dp, end = 12.dp), paired = near != null)
        if (near == null) {
            PaperFlight(Modifier.weight(1f).padding(end = 16.dp))
        } else {
            val rule = Crayon.Line
            Box(Modifier.size(1.dp, 56.dp).drawBehind { drawRect(rule) })
            val day = Deadline.label(requireNotNull(Deadline.daysLeft(near.deadline, now.toLocalDate())))
            val words = shortDeadline(near.deadline).split(' ')
            val date = words.take(2).joinToString(" ")
            // 왼쪽과 같은 지원서면 이름을 또 적지 않고 날짜를 크게 보여 준다.
            val same = near.id == last?.first?.id
            HomeAction("마감 $day", if (same) date else near.name, if (same) words.drop(2).joinToString(" ") else "$date ${shortTime(near.deadline)}".trimEnd(),
                half.press(enabled, label = "${near.name} 열기") { pages.open(Page.App(near.id), it) }.padding(start = 18.dp, end = 24.dp), paired = true)
        }
    }
}

@Composable
private fun HomeAction(title: String, name: String, detail: String, modifier: Modifier, paired: Boolean) {
    Column(modifier, verticalArrangement = Arrangement.Center) {
        Txt(title, hand(18.0, 1.3), color = Crayon.Blue, lines = 1)
        Txt(name, plain(if (detail.isBlank()) 13.5 else 16.0, 1.4, 500), Modifier.padding(top = TitleInfoGap),
            color = if (detail.isBlank()) Crayon.Soft else Crayon.Ink, lines = 1)
        // 양쪽에 글이 있을 때는 빈 부가 정보 한 줄의 높이도 잡아 제목을 나란히 놓는다.
        if (paired || detail.isNotBlank()) Txt(detail, plain(13.0, 1.4, 500), color = Crayon.Soft, lines = 1)
    }
}

/** 서랍을 열면 위에 내려오는 서랍장 윗판 */
@Composable
private fun BoxScope.Head(desk: Desk, c: Cabinet, modifier: Modifier) {
    val d = c.active
    val archived = desk.shelf.projects.count { it.isArchived }
    val count = when (d) { Drawer.Apps -> "${desk.shelf.projects.size - archived}곳"; Drawer.Notes -> "${desk.shelf.materials.size}장"; Drawer.Specs -> "${desk.shelf.specs.size}개" }
    val pages = LocalPages.current
    val top = with(LocalDensity.current) { c.frame.top.toDp() }
    Row(modifier.align(Alignment.TopCenter).width(440.dp).requiredHeight(top + 84.dp).graphicsLayer { translationY = -size.height * 1.01f * (1 - c.headShown) }
        .art(R.drawable.head).padding(start = 24.dp, end = 24.dp, top = top, bottom = 10.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        if (c.open || c.p > 0) {
            Txt(d.label, hand(28.0), Modifier.semantics { heading() }, color = Crayon.Cream)
            if (d == Drawer.Apps && c.open) {
                ArchiveBox(archived, Modifier.press { pages.open(Page.Archive, it) })
            }
            Txt(count, plain(15.0, weight = 600), color = Crayon.Cream)
        }
    }
}

// ---------- 서랍 한 칸 ----------
@Composable
private fun BoxScope.DrawerBox(d: Drawer, desk: Desk, link: PcLink, c: Cabinet, modifier: Modifier) {
    val f = c.frame
    val open = c.open && c.active == d
    Box(modifier.matchParentSize()) {
        val density = LocalDensity.current
        Box(Modifier.align(Alignment.TopCenter).width(390.dp).height(with(density) { (f.h - f.head).toDp() }).graphicsLayer {
            val s = c.insideScale(d)
            translationY = c.insideY(d); scaleX = s; scaleY = s; transformOrigin = TransformOrigin(.5f, 0f)
            alpha = if (c.insideSeen(d)) 1f else 0f
            shape = TopSlice(c.insideHeight(d)); clip = true
        }.inside().then(if (open) Modifier else Modifier.clearAndSetSemantics { })) {
            when (d) { Drawer.Apps -> AppsDrawer(desk, link, c, open); Drawer.Notes -> NotesDrawer(desk, c, open); Drawer.Specs -> SpecsDrawer(desk, c, open) }
        }
        Front(d, c)
    }
}

/** 서랍 속. 너비에 맞춘 그림 아래는 같은 남색으로 채운다. */
@Composable
private fun Modifier.inside(): Modifier {
    val image = LocalArt.current[R.drawable.inside]
    return drawBehind {
        drawRect(Color(0xFF31479F))
        scale(size.width / image.width, Offset.Zero) { drawImage(image) }
    }
}

@Composable
private fun BoxScope.Front(d: Drawer, c: Cabinet) {
    val open = c.open && c.active == d
    val paper = when (d) { Drawer.Apps -> R.drawable.front_a; Drawer.Notes -> R.drawable.front_b; Drawer.Specs -> R.drawable.front_c }
    val shade = remember { Brush.verticalGradient(listOf(Color(0x00101430), Color(0x88101430))) }
    val drop = remember { Brush.verticalGradient(listOf(Color(0x40101430), Color(0x00101430))) }
    val name = if (open) "서랍 닫기" else d.label
    Box(Modifier.align(Alignment.TopCenter).size(344.dp, (d.h * 10).dp).graphicsLayer {
        val s = c.frontScale(d)
        translationY = c.frontY(d); scaleX = s; scaleY = s; transformOrigin = TransformOrigin(.5f, 0f)
    }.drawBehind {
        translate(8.dp.toPx(), -16.dp.toPx()) { drawRect(shade, size = Size(size.width - 16.dp.toPx(), 22.dp.toPx()), alpha = c.frontShade(d)) }
        // 같은 색 앞판 위를 지날 때 어느 것이 앞인지 보이게 그림자를 떨어뜨린다.
        translate(12.dp.toPx(), size.height - 8.dp.toPx()) { drawRect(drop, size = Size(size.width - 24.dp.toPx(), 16.dp.toPx()), alpha = c.frontShade(d)) }
    }.semantics(mergeDescendants = true) { role = Role.Button; onClick(name) { c.go(d, !open); true } }
        .pointerInput(d) {
            awaitEachGesture {
                val down = awaitFirstDown()
                if (!c.grab(d)) return@awaitEachGesture
                val from = c.p
                val span = c.span(d)
                val pace = VelocityTracker()
                var y = 0f
                var moved = false
                while (true) {
                    val finger = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    // 앞판이 손가락을 따라 움직이므로, 앞판 위의 자리가 아니라 움직인 거리를 더해 간다.
                    y += (finger.position.y - finger.previousPosition.y) * c.frontScale(d)
                    pace.addPosition(finger.uptimeMillis, Offset(0f, y))
                    if (abs(y) > viewConfiguration.touchSlop) moved = true
                    if (moved) { finger.consume(); if (finger.pressed) c.drag(from + y / span) }
                    if (!finger.pressed) break
                }
                if (moved) c.release(from, pace.calculateVelocity().y / span) else c.go(d, from <= .5f)
            }
        }.art(paper)) {
        Box(Modifier.align(Alignment.TopCenter).padding(top = if (d == Drawer.Apps) 13.dp else 8.dp).size(150.dp, 42.dp).art(R.drawable.label).padding(horizontal = 8.dp), Alignment.Center) {
            FitTxt(name, hand(21.0, 1.0), color = Crayon.FixedInk)
        }
    }
}

// ---------- 던진 종이와 알림 ----------
@Composable
private fun BoxScope.Ball(pages: Pages, f: Frame) {
    if (pages.ball.value <= 0f) return
    Pic(R.drawable.ball, Modifier.align(Alignment.Center).width(92.dp).graphicsLayer {
        val t = pages.ball.value
        val a = min(1f, t / .4f); val b = ((t - .4f) / .6f).coerceIn(0f, 1f)
        translationX = lerp(lerp(0f, 30.dp.toPx(), a), 50.dp.toPx(), b)
        translationY = lerp(lerp(0f, -90.dp.toPx(), a), f.h * .62f, b * b)
        rotationZ = lerp(lerp(0f, 120f, a), 420f, b)
        val s = lerp(lerp(.9f, 1f, a), .7f, b); scaleX = s; scaleY = s
    })
}

@Composable
private fun BoxScope.Notice(desk: Desk, f: Frame) {
    val toast = desk.toast
    LaunchedEffect(toast) { if (toast != null) { delay(if (toast.undo != null) 5000 else 2200); if (desk.toast === toast) desk.toast = null } }
    val last = remember { arrayOfNulls<Toast>(1) }
    if (toast != null) last[0] = toast
    val bottom = with(LocalDensity.current) { f.bottom.toDp() }
    AnimatedVisibility(toast != null, Modifier.align(Alignment.BottomCenter).padding(bottom = 130.dp + bottom), fadeIn(tween(120)), fadeOut(tween(160))) {
        Row(Modifier.width(330.dp).height(56.dp).semantics { liveRegion = LiveRegionMode.Polite }.art(R.drawable.strip).padding(horizontal = 18.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Txt(last[0]?.text ?: "", plain(15.0, 1.3, 600), Modifier.weight(1f), color = Crayon.Ink, lines = 2)
            last[0]?.undo?.let { undo -> Link("되돌리기") { desk.toast = null; undo() } }
        }
    }
    if (desk.trouble) Box(Modifier.align(Alignment.TopCenter).padding(top = with(LocalDensity.current) { f.top.toDp() } + 4.dp).width(340.dp).height(50.dp).semantics { liveRegion = LiveRegionMode.Assertive }.art(R.drawable.tag_orange), Alignment.Center) {
        Txt("아직 저장하지 못했어요. 핸드폰의 남은 공간을 확인해 주세요", plain(13.5, 1.3, 700), color = Crayon.FixedInk, lines = 2)
    }
}

/** 마감과 알림은 분이 바뀌거나 앱으로 돌아왔을 때 다시 계산한다. */
@Composable
internal fun currentMinute(): LocalDateTime {
    val focused = LocalWindowInfo.current.isWindowFocused
    var minute by remember(focused) { mutableStateOf(LocalDateTime.now().truncatedTo(ChronoUnit.MINUTES)) }
    LaunchedEffect(focused) {
        while (focused) {
            delay(60_000L - System.currentTimeMillis() % 60_000L)
            minute = LocalDateTime.now().truncatedTo(ChronoUnit.MINUTES)
        }
    }
    return minute
}

/** 오늘. 자정을 넘기면 다시 센다. */
@Composable
fun today(): LocalDate {
    val day = remember { mutableStateOf(LocalDate.now()) }
    LaunchedEffect(Unit) { while (true) { day.value = LocalDate.now(); delay(60_000) } }
    return day.value
}

/** 고정한 지원서를 먼저 놓는다. 각 묶음 안에서는 마감이 가까운 것부터 보여 준다. */
fun List<Project>.inOrder(today: LocalDate): List<Project> = filterNot { it.isArchived }.sortedWith(compareBy({ !it.pinned }, { p ->
    val days = Deadline.daysLeft(p.deadline, today)
    when { p.status.isSubmitted -> 3; days == null -> 1; days < 0 -> 2; else -> 0 }
}, { p -> val days = Deadline.daysLeft(p.deadline, today); if (p.status.isSubmitted || days == null) 0 else abs(days) }))
