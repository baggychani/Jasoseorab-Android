package io.github.baggychani.jasoseorab.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.dp
import io.github.baggychani.jasoseorab.Desk
import io.github.baggychani.jasoseorab.PcLink
import io.github.baggychani.jasoseorab.R
import io.github.baggychani.jasoseorab.core.Ask
import io.github.baggychani.jasoseorab.core.Deadline
import io.github.baggychani.jasoseorab.core.Limit
import io.github.baggychani.jasoseorab.core.Material
import io.github.baggychani.jasoseorab.core.ProjectStatus
import io.github.baggychani.jasoseorab.core.SpecKind
import io.github.baggychani.jasoseorab.core.TrashKind
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

// PC와 핸드폰에서 다르게 고친 글을 나란히 보고 고르는 종이

private val NAMES = mapOf("name" to "회사 · 기관", "role" to "직무", "deadline" to "마감", "url" to "공고 주소", "status" to "진행 상태", "defaultLimit" to "분량 기준", "memo" to "메모",
    "title" to "제목", "prompt" to "질문 원문", "content" to "답변", "limit" to "분량 기준", "materialIds" to "고른 소재", "notes" to "메모", "tags" to "태그", "kind" to "분류", "period" to "기간") + Material.OLD_FIELDS

internal val Ask.label get() = when {
    field.isEmpty() -> "PC에서는 버린 글"
    kind == TrashKind.Material && field == "notes" -> "소재 글"
    else -> specKind?.fields?.find { it.key == field }?.label ?: NAMES[field] ?: "그 밖의 내용"
}

private fun Ask.words(value: JsonElement, desk: Desk): String = when (value) {
    JsonNull -> ""
    is JsonPrimitive -> value.content.let { v ->
        when (field) { "deadline" -> Deadline.describe(v); "status" -> ProjectStatus.entries.find { it.key == v }?.label ?: v; "kind" -> SpecKind.entries.find { it.key == v }?.label ?: v; else -> v }
    }
    is JsonObject -> if (field == "limit" || field == "defaultLimit") Limit.from(value).describe() else "$value"
    is JsonArray -> value.map { (it as? JsonPrimitive)?.content.orEmpty() }.let { list ->
        if (field == "materialIds") list.joinToString("\n") { id -> desk.shelf.materials.find { it.id == id }?.name ?: "지운 소재" } else list.joinToString(" ") { "#$it" }
    }
}.trim()

/** 두 글에서 서로 다른 가운데 부분에 노란 색연필을 긋는다. */
private fun differing(text: String, other: String) = buildAnnotatedString {
    append(text)
    var head = text.commonPrefixWith(other).length
    var tail = text.commonSuffixWith(other).length.coerceAtMost(minOf(text.length, other.length) - head)
    while (head > 0 && !text[head - 1].isWhitespace()) head--
    while (tail > 0 && !text[text.length - tail].isWhitespace()) tail--
    if (head < text.length - tail && head + tail > 0) addStyle(SpanStyle(color = Crayon.FixedInk, background = Color(0xFFFFD873)), head, text.length - tail)
}

@Composable
fun ColumnScope.ChoosePage(desk: Desk, link: PcLink, key: String) {
    val pages = LocalPages.current
    val ask = link.standing.choosing.find { it.key == key } ?: return Gone()
    val gone = ask.reason == Ask.Reason.Gone; val locked = ask.locked
    Grab {
        Txt(if (gone) "핸드폰의 글을 살릴까요?" else "어느 글로 할까요?", hand(27.0), Modifier.semantics { heading() })
        Txt(listOf(ask.name, ask.question, ask.label).filter(String::isNotBlank).joinToString(" · "),
            plain(15.0, 1.5), Modifier.padding(top = TitleInfoGap), lines = 3)
    }
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 26.dp)) {
        when (ask.reason) {
            Ask.Reason.Submitted -> "제출한 지원서라 PC의 글을 바꾸지 않았어요. 핸드폰 글로 하려면 ‘정보 고치기’에서 진행 상태를 ‘작성 중’으로 바꿔 주세요."
            Ask.Reason.Photo -> "핸드폰의 글에는 PC에서 넣은 사진이 빠져 있어요."
            Ask.Reason.Gone -> if (locked) "제출한 지원서에는 문항을 추가할 수 없어요. ‘정보 고치기’에서 ‘작성 중’으로 바꾸고 PC와 맞춘 뒤에 이 문항을 살릴 수 있어요."
                else "PC에는 없는 글이 핸드폰에 남아 있어요."
            Ask.Reason.Both -> null
        }?.let { Txt(it, plain(15.0), Modifier.padding(bottom = 6.dp), color = Crayon.Over) }
        val pc = remember(ask) { ask.words(ask.pc, desk) }; val phone = remember(ask) { ask.words(ask.phone, desk) }
        if (!gone) Side("PC에 있는 글", pc, phone, R.drawable.tag_blue)
        Side("핸드폰에 있는 글", phone, if (gone) "" else pc, R.drawable.tag_yellow)
        Txt(if (gone) "버려도 핸드폰의 휴지통이나 지난 글에 남아요." else "고르지 않은 글도 지난 글이나 휴지통에 남아요.", plain(14.0), Modifier.padding(vertical = 10.dp), color = Crayon.Soft)
    }
    fun pick(phone: Boolean) { link.pick(ask, phone); pages.close() }
    Acts {
        Btn(if (gone) "버리기" else "PC 글로", if (gone) R.drawable.btn_cream else R.drawable.btn_blue) { pick(false) }
        if (!locked) Btn(if (gone) "살리기" else "핸드폰 글로", if (gone) R.drawable.btn_blue else R.drawable.btn_yellow) { pick(true) } else Btn("나중에") { pages.close() }
    }
}

@Composable
private fun Side(title: String, text: String, other: String, art: Int) = Column(Modifier.fillMaxWidth().dashedLine().padding(vertical = 10.dp)) {
    Tag(title, Modifier.padding(bottom = 8.dp), art, 136.dp, 36.dp)
    if (text.isEmpty()) Txt("비어 있어요.", plain(16.0), color = Crayon.Faint) else Prose(remember(text, other) { differing(text, other) }, plain(16.0, 1.75))
}
