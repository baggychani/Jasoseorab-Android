package io.github.baggychani.jasoseorab.core

import java.text.Normalizer

enum class HitKind { Answer, Material, Spec }
data class Hit(val kind: HitKind, val id: String, val questionId: String, val title: String, val text: String)

private fun String.forSearch() = Normalizer.normalize(this, Normalizer.Form.NFC).lowercase()

/** 서랍을 모두 뒤진다. 띄어 쓴 말은 모두 들어 있는 것만 고른다. */
fun Shelf.search(query: String): List<Hit> {
    val words = query.forSearch().split(Regex("\\s+")).filter(String::isNotEmpty)
    if (words.isEmpty()) return emptyList()
    fun matches(vararg texts: String): Boolean { val all = texts.joinToString("\n").forSearch(); return words.all { it in all } }
    fun excerpt(text: String): String {
        val flat = text.replace(Regex("\\s+"), " ").trim()
        val at = flat.forSearch().indexOf(words[0]).coerceAtLeast(0).coerceAtMost(flat.length)
        val from = if (at > 24) at - 18 else 0
        return (if (from > 0) "…" else "") + flat.drop(from).take(90)
    }
    return projects.flatMap { p ->
        val prefix = if (p.isArchived) "보관 중 · " else ""
        val year = p.year?.toString().orEmpty()
        p.questions.filter { matches(p.name, year, p.role, it.title, it.prompt, it.content) }
            .map { q -> Hit(HitKind.Answer, p.id, q.id, "$prefix${p.name} · ${q.title}", excerpt(q.content.ifBlank { q.prompt })) }
    } + materials.filter { m -> matches(m.title, m.notes, m.tags.joinToString("\n"), m.oldFields.joinToString("\n") { it.third }) }
        .map { m -> Hit(HitKind.Material, m.id, "", m.name, excerpt(listOf(m.notes, m.oldFields.joinToString(" ") { it.third }).firstOrNull { matches(it) } ?: m.preview)) } +
        specs.filter { s -> matches(s.kind.label, s.notes, s.kind.fields.joinToString("\n") { f -> s[f.key] }) }
            .map { s -> Hit(HitKind.Spec, s.id, "", s.name, listOf(s.kind.label, s["issuer"], s.headline).filter(String::isNotBlank).joinToString(" · ")) }
}
