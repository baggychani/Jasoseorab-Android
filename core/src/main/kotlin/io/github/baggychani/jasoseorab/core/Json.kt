package io.github.baggychani.jasoseorab.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

// 저장된 JSON을 통째로 들고 다니며 필요한 칸만 바꾼다. 폰이 모르는 칸(첨삭, 서식 등)도 그대로 남아야
// PC판으로 돌아갔을 때 사라지는 것이 없다.

fun parseJson(text: String): JsonElement = Json.parseToJsonElement(text.removePrefix("\uFEFF"))

internal fun JsonObject.text(key: String): String =
    (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: ""

internal fun JsonObject.number(key: String): Long =
    (this[key] as? JsonPrimitive)?.takeIf { !it.isString }?.let { it.longOrNull ?: it.doubleOrNull?.toLong() } ?: 0L

internal fun JsonObject.flag(key: String): Boolean? =
    (this[key] as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull

internal fun JsonObject.objects(key: String): List<JsonObject> =
    (this[key] as? JsonArray)?.filterIsInstance<JsonObject>() ?: emptyList()

internal fun JsonObject.texts(key: String): List<String> =
    (this[key] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.content } ?: emptyList()

/** 몇 칸만 바꾼 새 객체. 값이 null이면 그 칸을 뺀다. 있던 칸의 순서는 유지한다. */
internal fun JsonObject.with(vararg changes: Pair<String, Any?>): JsonObject {
    val out = LinkedHashMap(this)
    for ((key, value) in changes) if (value == null) out.remove(key) else out[key] = json(value)
    return JsonObject(out)
}

internal fun obj(vararg pairs: Pair<String, Any?>): JsonObject =
    JsonObject(LinkedHashMap<String, JsonElement>().apply { for ((k, v) in pairs) put(k, json(v)) })

internal fun json(value: Any?): JsonElement = when (value) {
    null -> JsonNull
    is JsonElement -> value
    is String -> JsonPrimitive(value)
    is Number -> JsonPrimitive(value)
    is Boolean -> JsonPrimitive(value)
    is List<*> -> JsonArray(value.map(::json))
    else -> error("JSON으로 바꿀 수 없는 값: ${value::class}")
}

/** PC판의 JSON.stringify와 같은 모양으로 쓴다. indent가 0이면 한 줄이다. */
fun JsonElement.stringify(indent: Int = 0): String = StringBuilder().also { write(it, indent, 0) }.toString()

private fun JsonElement.write(out: StringBuilder, indent: Int, depth: Int) {
    fun line(d: Int) { if (indent > 0) { out.append('\n'); repeat(indent * d) { out.append(' ') } } }
    when (this) {
        is JsonNull -> out.append("null")
        is JsonPrimitive -> if (isString) quote(out, content) else out.append(content)
        is JsonArray -> {
            out.append('[')
            forEachIndexed { i, v -> if (i > 0) out.append(','); line(depth + 1); v.write(out, indent, depth + 1) }
            if (isNotEmpty()) line(depth)
            out.append(']')
        }
        is JsonObject -> {
            out.append('{')
            entries.forEachIndexed { i, (k, v) ->
                if (i > 0) out.append(',')
                line(depth + 1); quote(out, k); out.append(if (indent > 0) ": " else ":"); v.write(out, indent, depth + 1)
            }
            if (isNotEmpty()) line(depth)
            out.append('}')
        }
    }
}

private fun quote(out: StringBuilder, s: String) {
    out.append('"')
    s.forEachIndexed { i, c ->
        when {
            c == '"' -> out.append("\\\"")
            c == '\\' -> out.append("\\\\")
            c == '\n' -> out.append("\\n")
            c == '\r' -> out.append("\\r")
            c == '\t' -> out.append("\\t")
            c == '\b' -> out.append("\\b")
            c == '\u000C' -> out.append("\\f")
            c < ' ' || (c.isHighSurrogate() && s.getOrNull(i + 1)?.isLowSurrogate() != true) ||
                (c.isLowSurrogate() && s.getOrNull(i - 1)?.isHighSurrogate() != true) ->
                out.append("\\u").append(c.code.toString(16).padStart(4, '0'))
            else -> out.append(c)
        }
    }
    out.append('"')
}
