package io.github.baggychani.jasoseorab.core

import kotlinx.serialization.json.JsonObject
import java.text.NumberFormat
import java.util.Locale

enum class LimitUnit(val key: String, val label: String) {
    Bytes("bytes", "바이트"),
    Chars("chars", "글자 수"),
    CharsNoSpace("charsNoSpace", "글자 수 (공백 제외)"),
    None("none", "제한 없음"),
}

/** 분량 기준. PC판과 같은 방법으로 센다. */
data class Limit(
    val unit: LimitUnit = LimitUnit.Bytes,
    val min: Int = 0,
    val max: Int = 1000,
    val enc: String = "utf8",
    val nl: Int = 1,
) {
    val suffix get() = if (unit == LimitUnit.Bytes) "바이트" else "자"

    fun measure(text: String): Int {
        val s = text.replace(NEWLINE, "\n")
        return when (unit) {
            LimitUnit.Chars, LimitUnit.None -> s.codePointCount(0, s.length)
            LimitUnit.CharsNoSpace -> s.codePoints().filter { !isSpace(it) }.count().toInt()
            LimitUnit.Bytes -> s.codePoints().map {
                when {
                    it == '\n'.code -> nl
                    it < 0x80 -> 1
                    enc == "euckr" -> 2
                    it < 0x800 -> 2
                    it < 0x10000 -> 3
                    else -> 4
                }
            }.sum()
        }
    }

    fun isOver(text: String) = max > 0 && unit != LimitUnit.None && measure(text) > max

    fun measuredText(text: String) = "${format(measure(text))}$suffix"

    /** "312 / 700자"처럼 지금 분량을 한 줄로 */
    fun progress(text: String): String {
        val now = format(measure(text))
        return when {
            unit == LimitUnit.None -> "$now$suffix"
            min > 0 && max > 0 -> "$now / ${format(min)}~${format(max)}$suffix"
            min > 0 -> "$now / ${format(min)}$suffix 이상"
            max > 0 -> "$now / ${format(max)}$suffix"
            else -> "$now$suffix"
        }
    }

    /** "최대 700자 · 공백 제외"처럼 기준을 한 줄로 */
    fun describe(): String {
        if (unit == LimitUnit.None) return "분량 제한 없음"
        val size = listOfNotNull(
            min.takeIf { it > 0 }?.let { "최소 ${format(it)}$suffix" },
            max.takeIf { it > 0 }?.let { "최대 ${format(it)}$suffix" },
        ).joinToString(" · ").ifEmpty { "제한 없음" }
        return size + when (unit) {
            LimitUnit.Bytes -> " · 한글 ${if (enc == "euckr") 2 else 3}바이트"
            LimitUnit.CharsNoSpace -> " · 공백 제외"
            else -> ""
        }
    }

    fun toJson(): JsonObject = obj("unit" to unit.key, "min" to min, "max" to max, "enc" to enc, "nl" to nl)

    companion object {
        private val NEWLINE = Regex("\r\n?")

        // 자바스크립트의 \s와 같은 문자들
        private fun isSpace(c: Int) = c in 0x09..0x0D || c == 0x20 || c == 0xA0 || c == 0x1680 || c in 0x2000..0x200A ||
            c == 0x2028 || c == 0x2029 || c == 0x202F || c == 0x205F || c == 0x3000 || c == 0xFEFF

        fun from(json: JsonObject?, base: Limit = Limit()): Limit {
            if (json == null) return base
            return Limit(
                unit = LimitUnit.entries.find { it.key == json.text("unit") } ?: base.unit,
                min = if ("min" in json) json.number("min").toInt() else base.min,
                max = if ("max" in json) json.number("max").toInt() else base.max,
                enc = json.text("enc").ifEmpty { base.enc },
                nl = json.number("nl").toInt().takeIf { it > 0 } ?: base.nl,
            )
        }
    }
}

fun format(n: Int): String = NumberFormat.getIntegerInstance(Locale.KOREA).format(n)
