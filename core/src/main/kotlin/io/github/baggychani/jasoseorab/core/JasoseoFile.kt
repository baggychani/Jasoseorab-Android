package io.github.baggychani.jasoseorab.core

import kotlinx.serialization.json.JsonObject

/** PC판에서 '지원서 파일 가져오기'로 열 수 있는 .jasoseo 파일. 질문과 답변만 담고 메모와 첨삭은 넣지 않는다. */
object JasoseoFile {
    private val LINK = Regex("^https?://[^/\\\\\\s][^\\s\\\\]*$", RegexOption.IGNORE_CASE)

    fun write(p: Project): String {
        val link = p.url.takeIf { LINK.matches(it) && '@' !in it.substringAfter("//").substringBefore('/') }
        val project = LinkedHashMap<String, Any?>()
        project["name"] = p.name.take(1024)
        project["role"] = p.role.take(1024)
        project["deadline"] = p.deadline.takeIf(Deadline::isValid) ?: ""
        if (link != null) project["url"] = link
        project["defaultLimit"] = limit(p.defaultLimit)
        project["questions"] = p.questions.map { q -> obj("title" to q.title, "prompt" to q.prompt, "limit" to limit(p.limitOf(q)), "content" to q.content) }
        return obj("format" to "jasoseo", "version" to 1, "answers" to true, "project" to obj(*project.toList().toTypedArray())).stringify(2)
    }

    private fun limit(l: Limit): JsonObject {
        val open = l.unit == LimitUnit.None
        val max = if (open) 0 else l.max.coerceAtLeast(0)
        val min = if (open) 0 else l.min.coerceAtLeast(0).let { if (max in 1..<it) 0 else it }
        return l.copy(min = min, max = max).toJson()
    }
}
