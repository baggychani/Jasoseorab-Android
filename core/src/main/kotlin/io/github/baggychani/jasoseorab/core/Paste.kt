package io.github.baggychani.jasoseorab.core

import java.text.Normalizer

// 채용 공고에서 복사한 문항을 나누고 분량 기준을 읽는다. PC판 writing.js의 parseQuestions, parseLimit과 같은 규칙이다.

data class PastedQuestion(val title: String, val prompt: String)

private val I = RegexOption.IGNORE_CASE
private val HEADINGS = listOf(
    Regex("^\\[?\\s*(?:Q\\.?|문항|질문)?\\s*\\d{1,2}\\s*(?:번\\s*[.)\\]:：]?|[.)\\]:：])\\s*(.*)$", I),
    Regex("^(?:Q\\.?|문항|질문)\\s*\\d{1,2}(?:\\s+|$)(.*)$", I),
    Regex("^[①-⑳]\\s*(.*)$"),
)
private val LIMIT_LINE = Regex("^[(\\[]?\\s*(?:(?:최소|최대)\\s*:?\\s*\\d|공백\\s*(?:포함|제외)|\\d[\\d,]*\\s*(?:글?자|바이트|bytes?))", I)

fun parseQuestions(text: String): List<PastedQuestion> {
    val lines = text.split(Regex("\r\n?|\n")).map(String::trim).filter(String::isNotEmpty)
    val out = mutableListOf<PastedQuestion>()
    fun addLine(line: String) { val last = out.last(); out[out.lastIndex] = last.copy(prompt = if (last.prompt.isEmpty()) line else last.prompt + "\n" + line) }
    for (line in lines) {
        val match = HEADINGS.firstNotNullOfOrNull { it.find(line) }
        when {
            match != null -> out += PastedQuestion(match.groupValues[1].trim(), "")
            out.isEmpty() -> Unit
            out.last().title.isEmpty() -> out[out.lastIndex] = PastedQuestion(line, "")
            else -> addLine(line)
        }
    }
    if (out.isEmpty()) for (line in lines) if (out.isNotEmpty() && LIMIT_LINE.containsMatchIn(line)) addLine(line) else out += PastedQuestion(line, "")
    return out.filter { it.title.isNotEmpty() }
}

private val RANGE = Regex("(\\d+)\\s*(글?자|바이트|bytes?)?\\s*(?:[~∼–—-]|부터|에서)\\s*(\\d+)\\s*(글?자|바이트|bytes?)", I)
private val AMOUNT = Regex("(?:(최소|최대)\\s*:?\\s*)?(\\d+)\\s*(글?자(?!격|기|료)|바이트|bytes?)\\s*(이상|이내|이하|미만|초과|까지)?", I)
private val SPACES = Regex("(?:공백|띄어쓰기|스페이스)\\s*(?:을|를|:)?\\s*(미포함|불포함|제외|포함)")

fun parseLimit(text: String, base: Limit): Limit {
    val s = Normalizer.normalize(text, Normalizer.Form.NFKC).replace(Regex("(\\d),(?=\\d{3}(?!\\d))"), "$1").replace(Regex("\\s+"), " ")
        .replace(Regex("(?<!\\d)1\\s*글?자\\s*(?:당|는|[=:])?\\s*[1-4]\\s*(?:바이트|bytes?)", I), " ") // '한글 1자 = 3바이트' 같은 안내
    var min: Int? = null; var max: Int? = null; var suffix = ""
    val range = RANGE.find(s)
    if (range != null) {
        min = range.groupValues[1].toIntOrNull(); max = range.groupValues[3].toIntOrNull(); suffix = range.groupValues[4]
    } else for (m in AMOUNT.findAll(s)) {
        val (prefix, digits, unit, bound) = m.destructured
        val amount = digits.toIntOrNull() ?: continue
        if (prefix.isEmpty() && bound.isEmpty() && digits.length == 1) continue
        if (suffix.isNotEmpty() && suffix.endsWith("자") != unit.endsWith("자")) continue
        suffix = unit
        if (bound == "이상" || bound == "초과" || prefix == "최소") min = amount + if (bound == "초과") 1 else 0
        else if (prefix.isNotEmpty() || bound.isNotEmpty() || max == null) max = amount - if (bound == "미만") 1 else 0
    }
    val spaces = SPACES.find(s)?.groupValues?.get(1)
    val letters = if (spaces == "포함") LimitUnit.Chars else LimitUnit.CharsNoSpace
    if (suffix.isEmpty()) return if (spaces != null && (base.unit == LimitUnit.Chars || base.unit == LimitUnit.CharsNoSpace)) base.copy(unit = letters) else base
    val unit = when {
        !suffix.endsWith("자") -> LimitUnit.Bytes
        spaces != null -> letters
        base.unit == LimitUnit.CharsNoSpace -> LimitUnit.CharsNoSpace
        else -> LimitUnit.Chars
    }
    return base.copy(unit = unit, min = min ?: if (unit == base.unit && max != null && base.min <= max) base.min else 0, max = max ?: 0)
}
