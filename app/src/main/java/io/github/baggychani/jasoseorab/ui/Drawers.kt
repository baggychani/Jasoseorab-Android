package io.github.baggychani.jasoseorab.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.baggychani.jasoseorab.Desk
import io.github.baggychani.jasoseorab.PcLink
import io.github.baggychani.jasoseorab.R
import io.github.baggychani.jasoseorab.core.Deadline
import io.github.baggychani.jasoseorab.core.Material
import io.github.baggychani.jasoseorab.core.Project
import io.github.baggychani.jasoseorab.core.ProjectStatus
import io.github.baggychani.jasoseorab.core.Spec
import io.github.baggychani.jasoseorab.core.SpecKind
import io.github.baggychani.jasoseorab.core.newId

// 서랍 속에 든 것들. 닫힌 서랍에서는 종이가 한자리에 겹쳐 있다가 당기는 만큼 펼쳐진다(Cabinet.fold).

private fun Modifier.fold(c: Cabinet, d: Drawer, state: LazyListState, index: Int, top: Dp) = graphicsLayer {
    val at = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }?.offset ?: return@graphicsLayer
    translationY = c.fold(d, index, at + top.toPx())
}

private fun Modifier.fold(c: Cabinet, d: Drawer, state: LazyGridState, index: Int, top: Dp) = graphicsLayer {
    val at = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }?.offset?.y ?: return@graphicsLayer
    translationY = c.fold(d, index, at + top.toPx())
}

private fun Modifier.ink(c: Cabinet, d: Drawer) = graphicsLayer { alpha = c.inkShown(d) }

/** 다 닫히면 다음에 열 때 맨 위부터 보이게 한다. */
@Composable
private fun RewindWhenShut(c: Cabinet, d: Drawer, rewind: suspend () -> Unit) {
    val shut = !c.open && c.p == 0f || c.active != d
    LaunchedEffect(shut) { if (shut) rewind() }
}

@DrawableRes
private fun tagArt(p: Project, days: Int?) = when {
    // 떨어진 곳은 진행 중인 곳과 한눈에 갈리게 한다.
    p.status == ProjectStatus.Failed -> R.drawable.tag_red
    p.status.isSubmitted -> R.drawable.tag_yellow
    days != null && days in 0..3 -> R.drawable.tag_orange
    else -> R.drawable.tag_yellow
}

/** 지원서 오른쪽 위에 붙는 쪽지 */
@Composable
fun DueTag(p: Project, modifier: Modifier = Modifier) {
    if (p.isArchived) return Tag("보관 중", modifier, R.drawable.tag_blue)
    val days = Deadline.daysLeft(p.deadline, today())
    val text = when (p.status) {
        ProjectStatus.Submitted -> "제출함"; ProjectStatus.Passed -> "합격"; ProjectStatus.Failed -> "불합격"; ProjectStatus.Hold -> "보류"
        ProjectStatus.Writing -> days?.let(Deadline::label) ?: return
    }
    Tag(text, modifier, tagArt(p, days))
}

// ---------- 지원서 ----------
@Composable
fun AppsDrawer(desk: Desk, link: PcLink, c: Cabinet, open: Boolean) {
    val state = rememberLazyListState()
    val pages = LocalPages.current
    val list = desk.shelf.projects.inOrder(today())
    val pad = 14.dp
    RewindWhenShut(c, Drawer.Apps) { state.scrollToItem(0) }
    LazyColumn(Modifier.fillMaxSize(), state, PaddingValues(start = 19.dp, end = 19.dp, top = pad, bottom = 150.dp), userScrollEnabled = open) {
        item(key = "new") {
            NewButton("새 지원서 쓰기", Modifier.fold(c, Drawer.Apps, state, 0, pad).padding(bottom = 10.dp),
                open, Modifier.ink(c, Drawer.Apps)) { pages.open(Page.NewApp, it) }
        }
        itemsIndexed(list, key = { _, p -> p.id }) { i, p ->
            // 맨 아래 것도 위의 것들과 같은 만큼만 보인다.
            Box(Modifier.fillMaxWidth().height(if (i == list.lastIndex) 116.dp else 96.dp).fold(c, Drawer.Apps, state, i + 1, pad)) {
                val blue = p.status.isSubmitted
                CompositionLocalProvider(LocalInk provides if (blue) Crayon.Cream else Crayon.Ink) {
                    Box(Modifier.wrapContentHeight(Alignment.Top, unbounded = true).size(352.dp, 116.dp)
                        .semantics { if (p.pinned) stateDescription = "맨 위에 고정됨" }
                        .press(open) { pages.open(Page.App(p.id), it) }
                        .art(if (blue) R.drawable.card_blue else R.drawable.card).ink(c, Drawer.Apps).padding(start = 22.dp, end = 17.dp, top = 17.dp)) {
                        if (p.pinned) PaperPin(Modifier.offset(x = (-15).dp, y = (-10).dp))
                        Column(Modifier.padding(top = 2.dp), Arrangement.spacedBy(TitleInfoGap)) {
                            Txt(p.name, hand(23.0), Modifier.padding(end = 80.dp), lines = 1)
                            val qs = p.questions
                            val style = plain(14.5, 1.5)
                            // 긴 직무명만 줄이고 답변 수는 항상 남긴다.
                            Row(Modifier.padding(end = 80.dp)) {
                                if (p.role.isNotBlank()) {
                                    Txt(p.role, style, Modifier.weight(1f, false), lines = 1)
                                    Txt(" · ", style)
                                }
                                Txt("답변 ${qs.count { !it.isEmpty }}/${qs.size}", style, lines = 1)
                            }
                        }
                        DueTag(p, Modifier.align(Alignment.TopEnd))
                        AppMenuButton(p, open, Modifier.align(Alignment.TopEnd).padding(top = 34.dp))
                    }
                }
            }
        }
        if (list.isEmpty()) item(key = "start") {
            val here = Modifier.fold(c, Drawer.Apps, state, 1, pad)
            if (desk.shelf.projects.isNotEmpty()) {
                EmptyWords("지원서를 모두 보관했어요.\n위의 보관함을 누르면 다시 볼 수 있어요.", here.ink(c, Drawer.Apps))
            } else Column(here) {
                if (!link.linked) StripButton("구글 드라이브로 PC와 연동", Modifier.padding(bottom = 10.dp), open, hint = "PC에서 쓴 글이 여기에 나타나요") { pages.open(Page.Drive, it) }
                if (!desk.hasSamples) StripButton("예시로 둘러보기", Modifier, open, hint = "지어낸 지원서와 소재를 넣어 봐요") { desk.addSamples() }
            }
        }
    }
}

// ---------- 소재 창고 ----------
/** 메모지는 대부분 크림색이고 넷 중 하나만 노랗다. ID로 정해 늘 같다. */
fun noteCard(id: String) = if ((id.fold(7) { h, ch -> h * 31 + ch.code } ushr 4) % 4 == 0) R.drawable.note_yellow else R.drawable.note_cream
private val TILT = floatArrayOf(-.7f, .6f, .4f, -.5f)

@Composable
fun NotesDrawer(desk: Desk, c: Cabinet, open: Boolean) {
    val state = rememberLazyGridState()
    val pages = LocalPages.current
    val pad = 18.dp
    RewindWhenShut(c, Drawer.Notes) { state.scrollToItem(0) }
    LazyVerticalGrid(GridCells.Fixed(2), Modifier.fillMaxSize(), state, PaddingValues(start = 20.dp, end = 20.dp, top = pad, bottom = 160.dp), userScrollEnabled = open,
        verticalArrangement = Arrangement.spacedBy(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        item(key = "new", span = { GridItemSpan(2) }) {
            NewButton("새 소재 쓰기", Modifier.fold(c, Drawer.Notes, state, 0, pad), open, Modifier.ink(c, Drawer.Notes)) { pages.open(Page.Note(newId(), fresh = true), it) }
        }
        itemsIndexed(desk.shelf.materials, key = { _, m -> m.id }) { i, m ->
            NoteCard(m, Modifier.fold(c, Drawer.Notes, state, i + 1, pad).graphicsLayer { rotationZ = TILT[i % 4] }, Modifier.ink(c, Drawer.Notes), open) { pages.open(Page.Note(m.id), it) }
        }
        if (desk.shelf.materials.isEmpty()) item(key = "empty", span = { GridItemSpan(2) }) { EmptyWords("위의 노란 버튼을 눌러 첫 소재를 적어 보세요.\n버스에서 떠오른 한 줄도 좋아요.", Modifier.fold(c, Drawer.Notes, state, 1, pad).ink(c, Drawer.Notes)) }
    }
}

@Composable
private fun NoteCard(m: Material, modifier: Modifier, inner: Modifier, open: Boolean, onClick: (Rect) -> Unit) {
    Column(modifier.size(170.dp).press(open, onClick = onClick).art(noteCard(m.id)).then(inner).padding(horizontal = 15.dp, vertical = 16.dp), Arrangement.spacedBy(TitleInfoGap)) {
        Txt(m.name, hand(19.0), color = Crayon.Ink, lines = 2)
        val preview = m.preview
        if (preview.isNotEmpty()) Prose(preview, plain(14.0, 1.5), color = Crayon.Ink, lines = 4)
        else Txt(m.tags.joinToString(" ") { "#$it" }, plain(14.0, 1.5), color = Crayon.Ink, lines = 4)
    }
}

// ---------- 자격·스펙 ----------
@DrawableRes
fun kindArt(kind: SpecKind) = when (kind) {
    SpecKind.Cert -> R.drawable.kind_cert; SpecKind.Lang -> R.drawable.kind_lang; SpecKind.Award -> R.drawable.kind_award
    SpecKind.Edu -> R.drawable.kind_edu; SpecKind.Activity -> R.drawable.kind_activity; SpecKind.School -> R.drawable.kind_school
}

@Composable
fun SpecsDrawer(desk: Desk, c: Cabinet, open: Boolean) {
    val state = rememberLazyListState()
    val pages = LocalPages.current
    val pad = 16.dp
    val list = remember(desk.shelf.specs) { desk.shelf.specs.sortedBy { it.kind } }
    RewindWhenShut(c, Drawer.Specs) { state.scrollToItem(0) }
    LazyColumn(Modifier.fillMaxSize(), state, PaddingValues(start = 19.dp, end = 19.dp, top = pad, bottom = 160.dp), userScrollEnabled = open, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item(key = "new") { NewButton("새 스펙 적기", Modifier.fold(c, Drawer.Specs, state, 0, pad), open, Modifier.ink(c, Drawer.Specs)) { pages.open(Page.PickKind, it) } }
        itemsIndexed(list, key = { _, s -> s.id }) { i, s -> SpecCard(s, Modifier.fold(c, Drawer.Specs, state, i + 1, pad), Modifier.ink(c, Drawer.Specs), open) { pages.open(Page.SpecCard(s.id), it) } }
        if (list.isEmpty()) item(key = "empty") { EmptyWords("위의 노란 버튼을 눌러 첫 스펙을 적어 보세요.\n자격증, 어학 점수, 수상, 학력을 모아 둬요.", Modifier.fold(c, Drawer.Specs, state, 1, pad).ink(c, Drawer.Specs)) }
    }
}

@Composable
private fun SpecCard(s: Spec, modifier: Modifier, inner: Modifier, open: Boolean, onClick: (Rect) -> Unit) =
    Row(modifier.fillMaxWidth().height(116.dp).press(open, onClick = onClick).art(R.drawable.card).then(inner).padding(start = 16.dp, end = 20.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        Pic(kindArt(s.kind), Modifier.size(66.dp))
        Column(Modifier.weight(1f), Arrangement.spacedBy(TitleInfoGap)) {
            Txt(s.name, hand(21.0), color = Crayon.Ink, lines = 2)
            Txt(s.kind.label, plain(14.0), color = Crayon.Soft, lines = 1)
        }
        if (s.headline.isNotEmpty()) Txt(s.headline, hand(22.0, 1.15), Modifier.padding(start = 2.dp).widthIn(max = 96.dp), color = Crayon.Blue, lines = 2)
    }

@Composable
private fun EmptyWords(text: String, modifier: Modifier) =
    Box(modifier.fillMaxWidth().padding(top = 10.dp, start = 12.dp, end = 12.dp), Alignment.Center) { Txt(text, hand(20.0, 1.4), color = Crayon.Cream, align = TextAlign.Center) }
