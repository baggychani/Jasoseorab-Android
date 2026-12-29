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
private fun amountPattern(digits: String) = """(?:(최소|최대)\s*:?\s*)?($digits)\s*(글?자(?!격|기|료)|바이트|bytes?)\s*(이상|이내|이하|미만|초과|까지)?"""
private val AMOUNT = Regex(amountPattern("""\d+"""), I)
private val SPACES = Regex("(?:공백|띄어쓰기|스페이스)\\s*(?:을|를|:)?\\s*(미포함|불포함|제외|포함)")

private fun normalizeLimit(text: String) = Normalizer.normalize(text, Normalizer.Form.NFKC)
    .replace(Regex("(\\d),(?=\\d{3}(?!\\d))"), "$1").replace(Regex("\\s+"), " ")

fun parseLimit(text: String, base: Limit): Limit {
    val s = normalizeLimit(text)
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

private val NOTE = Regex("""(?:\([^()]*\)|（[^（）]*）|\[[^\[\]]*]|【[^【】]*】)(?:\s*\(${SPACES.pattern}\))?""")
private val BRACKETS = Regex("""[()（）\[\]【】]""")
private val END_AMOUNT = Regex("""(?:^|\s)""" + amountPattern("""\d[\d,]*""") + "$", I)

/** 두 조건 모두 같은 단위이고, 설명이나 예시가 섞이지 않은 경우에만 접는다. */
private fun isBoundPair(text: String): Boolean {
    val first = AMOUNT.matchAt(text, 0) ?: return false
    val rest = text.substring(first.range.last + 1).trimStart(' ', ',', '·', '/')
    val second = AMOUNT.matchEntire(rest) ?: return false
    val (low, _, a, lower) = first.destructured
    val (high, _, b, upper) = second.destructured
    if (a.endsWith("자") != b.endsWith("자")) return false
    return low != "최대" && (lower == "이상" || lower == "초과" || (low == "최소" && lower.isEmpty())) &&
        high != "최소" && (upper in listOf("이내", "이하", "미만", "까지") || (high == "최대" && upper.isEmpty()))
}

/** 원문 전체로 먼저 분량을 정하고, 실제 적용한 조건만 새로 넣는 문항에서 분리한다. */
fun PastedQuestion.asApplicationQuestion(base: Limit): Question {
    val limit = parseLimit(title + "\n" + prompt, base)
    fun applied(note: String): Boolean {
        val normalized = normalizeLimit(note).trim()
        val amount = normalized.replace(SPACES, "").trim(' ', ',', '·', '/')
        val pair = !AMOUNT.matches(amount) && !RANGE.matches(amount)
        if (pair && !isBoundPair(amount)) return false
        // 기본 분량과 우연히 같아도 조건을 읽지 못한 경우에는 내용을 지우지 않는다.
        val parsed = parseLimit(normalized, base.copy(min = 0, max = 0))
        if (pair && (parsed.min <= 0 || parsed.max < parsed.min)) return false
        return (parsed.min > 0 || parsed.max > 0) && parsed == limit
    }
    fun withoutLimit(line: String): String {
        if (line.isBlank() || line.none(Char::isDigit)) return line
        val body = line.trimEnd('.', '。').trimEnd()
        val punctuation = line.substring(body.length).trimStart()
        if (applied(body)) return ""
        for (note in NOTE.findAll(body)) {
            if (note.range.first != 0 && note.range.last != body.lastIndex) continue
            if (applied(note.value.replace(BRACKETS, " "))) {
                val rest = body.removeRange(note.range).trim()
                return if (rest.isBlank()) "" else rest + punctuation
            }
        }
        val tail = END_AMOUNT.find(body) ?: return line
        if (tail.groupValues[1].isEmpty() && tail.groupValues[4].isEmpty()) return line
        return if (applied(tail.value)) body.take(tail.range.first).trimEnd() + punctuation else line
    }
    val subject = withoutLimit(title).ifBlank { title }
    val details = prompt.lineSequence().map(::withoutLimit).filter(String::isNotBlank).joinToString("\n")
    return Question.new(subject, limit, details)
}
