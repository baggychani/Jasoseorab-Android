package io.github.baggychani.jasoseorab.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import java.security.SecureRandom
import java.time.Instant
import java.time.ZoneId
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

private val random = SecureRandom()

/** PC판과 같은 모양의 ID (16진수 12자리) */
fun newId(): String = ByteArray(6).also(random::nextBytes).joinToString("") { "%02x".format(it) }

private val ID = Regex("^[A-Za-z0-9_-]{1,64}$")
fun isSafeId(id: String) = ID.matches(id)

enum class ProjectStatus(val key: String, val label: String) {
    Writing("writing", "작성 중"), Submitted("submitted", "제출 완료"), Passed("passed", "서류 합격"), Failed("failed", "불합격"), Hold("hold", "보류");

    val isSubmitted get() = this == Submitted || this == Passed || this == Failed
}

/** 분량을 고칠 때 PC에서 더한 칸과 사용자가 바꾸지 않은 단위는 그대로 남긴다. */
private fun Limit.editedJson(raw: JsonObject?, previous: Limit? = null): JsonObject {
    if (raw == null) return toJson()
    val keepUnit = unit == (previous ?: Limit.from(raw)).unit && raw.text("unit").isNotEmpty()
    val changes = if (keepUnit) toJson() - "unit" else toJson()
    return JsonObject(raw + changes)
}

/** 지원서의 문항 하나 */
@JvmInline
value class Question(val json: JsonObject) {
    val id get() = json.text("id")
    val title get() = json.text("title")
    val prompt get() = json.text("prompt")
    val content get() = json.text("content")
    val memo get() = json.text("memo")
    val updatedAt get() = json.number("updatedAt")
    val isEmpty get() = content.isBlank()
    val limitJson get() = json["limit"] as? JsonObject

    /** 답변을 바꾼다. PC판과 같은 규칙으로 첨삭 위치도 함께 맞춘다. */
    fun write(text: String, now: Long): Question {
        if (text == content) return this
        return Question(json.with(
            "content" to text,
            "updatedAt" to now,
            "comments" to if (json.objects("comments").isEmpty()) json["comments"] else moveComments(json.objects("comments"), content, text),
        ))
    }

    fun edit(title: String = this.title, prompt: String = this.prompt, limit: Limit? = null, memo: String = this.memo,
             previousLimit: Limit? = null) = Question(
        json.with("title" to title, "prompt" to prompt, "memo" to memo,
            "memoRich" to if (memo == this.memo) json["memoRich"] else JsonNull,
            "limit" to (limit?.editedJson(limitJson, previousLimit) ?: json["limit"])))

    companion object {
        fun new(title: String, limit: Limit, prompt: String = "") = Question(obj(
            "id" to newId(), "title" to title, "prompt" to prompt, "content" to "", "memo" to "", "memoRich" to null,
            "materialIds" to emptyList<String>(), "comments" to emptyList<String>(), "limit" to limit.toJson(), "updatedAt" to 0))
    }
}

/** 지원서 한 건 */
@JvmInline
value class Project(val json: JsonObject) {
    val id get() = json.text("id")
    /** 적어 둔 그대로의 이름. 비어 있을 수 있다. */
    val title get() = json.text("name")
    val name get() = title.ifBlank { "이름 없는 지원서" }
    val role get() = json.text("role")
    val url get() = json.text("url")
    val deadline get() = json.text("deadline")
    val year: Int? get() = Deadline.date(deadline)?.year ?: json.number("createdAt").takeIf { it > 0 }
        ?.let { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).year }
    val pinned get() = json.flag("pinned")
    val archivedAt get() = json.number("archivedAt").takeIf { it > 0 }
    val isArchived get() = archivedAt != null

    fun pin(value: Boolean) = Project(json.with("pinned" to value))
    fun archive(at: Long?): Project {
        require(at == null || at in 1..8_640_000_000_000_000L)
        return Project(json.with("archivedAt" to (at ?: JsonNull)))
    }
    val updatedAt get() = json.number("updatedAt")
    val status get() = ProjectStatus.entries.find { it.key == json.text("status") } ?: ProjectStatus.Writing
    val defaultLimit get() = Limit.from(json["defaultLimit"] as? JsonObject)
    val questions get() = json.objects("questions").map(::Question)

    fun limitOf(q: Question) = Limit.from(q.limitJson, defaultLimit)
    fun question(id: String) = questions.find { it.id == id }
    fun withQuestions(list: List<Question>) = Project(json.with("questions" to list.map { it.json }))
    fun replace(q: Question) = withQuestions(questions.map { if (it.id == q.id) q else it })
    fun edit(name: String = this.title, role: String = this.role, deadline: String = this.deadline, status: ProjectStatus = this.status, limit: Limit = defaultLimit, url: String = this.url): Project {
        // PC판에만 있는 상태나 기준은 핸드폰에서 다른 칸을 고쳐도 바꾸지 않는다.
        val updated = json.with("name" to name, "role" to role, "deadline" to deadline, "url" to url,
            "status" to if (status == this.status) json["status"] ?: status.key else status.key)
        val base = defaultLimit
        if (limit == base) return Project(updated)
        val changed = updated.with("defaultLimit" to limit.editedJson(json["defaultLimit"] as? JsonObject, base))
        // 새 기준은 앞으로 추가할 문항에만 쓴다. 예전 기본값을 물려받은 문항은 그 기준을 직접 적어 둔다.
        val original = json["questions"] as? JsonArray ?: return Project(changed)
        val existing = original.map { q ->
            if (q !is JsonObject) return@map q
            val raw = q["limit"] as? JsonObject
            val previous = Limit.from(raw, base)
            if (previous == Limit.from(raw, limit)) q
            else q.with("limit" to previous.editedJson(raw, previous))
        }
        return Project(if (existing == original) changed else changed.with("questions" to existing))
    }

    companion object {
        fun new(name: String, role: String, deadline: String, limit: Limit, questions: List<Question>) = Project(obj(
            "id" to newId(), "name" to name, "role" to role, "deadline" to deadline, "url" to "", "memo" to "", "memoRich" to null,
            "status" to "writing", "pinned" to false, "defaultLimit" to limit.toJson(), "questions" to questions.map { it.json }))
    }
}

/** 소재 창고의 메모 한 장 */
@JvmInline
value class Material(val json: JsonObject) {
    val id get() = json.text("id")
    val title get() = json.text("title")
    val notes get() = json.text("notes")
    val tags get() = json.texts("tags")
    val updatedAt get() = json.number("updatedAt")

    /** 제목이 비어 있으면 글의 첫 줄로 부른다. */
    val name: String get() = title.trim().ifEmpty {
        (listOf(notes) + OLD_FIELDS.map { json.text(it.first) }).asSequence().flatMap { it.lineSequence() }
            .filterNot(EMBED::matches).map { it.replace(BULLET, "").trim() }.firstOrNull(String::isNotEmpty)?.take(40) ?: "제목 없는 소재"
    }

    /** 카드에 보여 줄 글. 제목으로 쓴 첫 줄은 뺀다. */
    val preview: String get() {
        val body = notes.lineSequence().filterNot(EMBED::matches).joinToString("\n").trim()
        return (if (title.isNotBlank()) body else body.substringAfter('\n', "")).trim()
            .ifEmpty { OLD_FIELDS.map { json.text(it.first).trim() }.firstOrNull(String::isNotEmpty)?.takeIf { it.lineSequence().first().trim() != name } ?: "" }
    }

    /** 예전 PC 화면에서 나눠 쓰던 칸. 내용이 있는 것만 */
    val oldFields get() = OLD_FIELDS.mapNotNull { (key, label) -> json.text(key).takeIf(String::isNotBlank)?.let { Triple(key, label, it) } }
    val isBlank get() = title.isBlank() && notes.isBlank() && tags.isEmpty() && oldFields.isEmpty()

    fun edit(title: String, notes: String, tags: List<String>, now: Long, old: Map<String, String> = emptyMap()): Material {
        if (title == this.title && notes == this.notes && tags == this.tags && old.all { json.text(it.key) == it.value }) return this
        val changes = mutableListOf<Pair<String, Any?>>("title" to title, "notes" to notes, "tags" to tags, "updatedAt" to now)
        // PC에서 넣은 굵은 글씨 같은 서식은 글이 그대로일 때만 맞는다.
        if (notes != this.notes) changes += "notesRich" to null
        for ((key, value) in old) if (json.text(key) != value) { changes += key to value; changes += key + "Rich" to null }
        return Material(json.with(*changes.toTypedArray()))
    }

    companion object {
        val OLD_FIELDS = listOf("situation" to "상황 · 배경", "action" to "내가 한 일", "result" to "결과 · 수치", "lesson" to "배운 점 · 연결 가치관")
        internal val EMBED = Regex("^\\[\\[(사진|파일): (.+?)(?:\\|(\\d{1,3})%)?]]$")
        private val BULLET = Regex("^\\s*- ")

        fun new(now: Long) = Material(obj("id" to newId(), "title" to "", "period" to "", "role" to "", "tags" to emptyList<String>(), "situation" to "",
            "action" to "", "result" to "", "lesson" to "", "notes" to "", "createdAt" to now, "updatedAt" to now))
    }
}

enum class FieldType { Text, Date, Month }
data class SpecField(val key: String, val label: String, val hint: String = "", val type: FieldType = FieldType.Text)

/** 자격·스펙의 분류와 칸. PC판 specs.js의 SPEC_KINDS와 같다. */
enum class SpecKind(val key: String, val label: String, val notes: String, val fields: List<SpecField>) {
    Cert("cert", "자격증", "시험 과목, 취득 과정, 갱신 방법 등", listOf(
        SpecField("name", "자격증명", "예) 정보처리기사"), SpecField("grade", "등급"), SpecField("issuer", "발급 기관", "예) 한국산업인력공단"),
        SpecField("number", "자격 번호"), SpecField("date", "취득일", type = FieldType.Date), SpecField("expires", "만료일", type = FieldType.Date))),
    Lang("lang", "어학", "세부 점수(LC/RC 등), 응시 지역 등", listOf(
        SpecField("name", "시험명", "예) TOEIC, OPIc, JLPT"), SpecField("language", "언어", "예) 영어"), SpecField("score", "점수 · 등급", "예) 905 / IH / N2"),
        SpecField("date", "응시일", type = FieldType.Date), SpecField("expires", "만료일", type = FieldType.Date), SpecField("number", "수험 · 등록 번호"),
        SpecField("issuer", "주관 기관", "예) YBM, ACTFL"))),
    Award("award", "수상", "대회 규모, 수상 내용, 팀원 등", listOf(
        SpecField("name", "대회 · 상 이름", "예) 교내 창업 아이디어 경진대회"), SpecField("grade", "상 등급", "예) 최우수상"),
        SpecField("issuer", "수여 기관", "예) ○○대학교 총장"), SpecField("date", "수상일", type = FieldType.Date))),
    Edu("edu", "교육 · 연수", "배운 내용, 수료 프로젝트 등", listOf(
        SpecField("name", "과정명", "예) 빅데이터 분석 실무 과정"), SpecField("issuer", "교육 기관", "예) 한국생산성본부"),
        SpecField("date", "시작일", type = FieldType.Date), SpecField("end", "종료일", type = FieldType.Date), SpecField("hours", "이수 시간", "예) 120시간"))),
    Activity("activity", "경력 · 활동", "맡은 일, 성과", listOf(
        SpecField("name", "기관 · 활동명", "예) ○○재단 대학생 봉사단"), SpecField("grade", "역할 · 직무", "예) 팀장, 사무 보조"),
        SpecField("issuer", "구분", "예) 인턴 / 봉사 / 동아리 / 아르바이트"), SpecField("date", "시작", type = FieldType.Month),
        SpecField("end", "종료", type = FieldType.Month), SpecField("hours", "시간 · 횟수", "예) 주 2회, 총 96시간"))),
    School("school", "학력", "복수전공, 졸업 논문, 주요 과목 등", listOf(
        SpecField("name", "학교", "예) ○○대학교"), SpecField("grade", "주전공", "예) 경영학과"), SpecField("issuer", "학위 · 상태", "예) 학사 졸업 / 재학 / 졸업 예정"),
        SpecField("major2", "복수전공", "예) 경제학과"), SpecField("minor", "부전공", "예) 통계학"), SpecField("date", "입학", type = FieldType.Month),
        SpecField("end", "졸업", type = FieldType.Month), SpecField("score", "학점", "예) 3.85 / 4.5"))),
}

@JvmInline
value class Spec(val json: JsonObject) {
    val id get() = json.text("id")
    val kind get() = SpecKind.entries.find { it.key == json.text("kind") } ?: SpecKind.Cert
    val name get() = json.text("name").ifBlank { "이름 없음" }
    val notes get() = json.text("notes")
    val updatedAt get() = json.number("updatedAt")
    operator fun get(key: String) = json.text(key)

    /** PC에서 ‘만료 없음’으로 해 둔 스펙. 핸드폰은 보여 주기만 한다. */
    val noExpiry get() = json.flag("noExpiry")

    /** 카드 오른쪽에 크게 보여 줄 값 */
    val headline get() = sequenceOf("score", "grade", "hours").map { json.text(it).trim() }.firstOrNull(String::isNotEmpty) ?: ""
    val isBlank get() = notes.isBlank() && kind.fields.all { json.text(it.key).isBlank() }

    fun edit(values: Map<String, String>, now: Long): Spec {
        val changed = values.filter { json.text(it.key) != it.value }
        if (changed.isEmpty()) return this
        val rich = if ("notes" in changed) arrayOf<Pair<String, Any?>>("notesRich" to null) else emptyArray()
        return Spec(json.with(*changed.toList().toTypedArray(), *rich, "updatedAt" to now))
    }

    companion object {
        fun new(kind: SpecKind, now: Long) = Spec(obj("id" to newId(), "kind" to kind.key,
            *kind.fields.map { it.key to "" }.toTypedArray(), "notes" to "", "createdAt" to now, "updatedAt" to now))
    }
}

// ---------- 글 사이의 사진과 파일 ----------
/** 소재 글의 한 도막. PC에서 넣은 사진과 파일은 글에 [[사진: 이름|60%]] 한 줄로 적혀 있다. */
sealed interface Part {
    /** spare: 사진으로 끝나는 글 밑에 이어 쓰라고 둔 빈 자리 */
    data class Words(val text: String, val spare: Boolean = false) : Part
    data class Embed(val line: String, val name: String, val isPhoto: Boolean, val percent: Int) : Part
}

fun partsOf(text: String): List<Part> {
    val out = mutableListOf<Part>(); val rows = mutableListOf<String>()
    fun flush() { if (rows.isNotEmpty()) out += Part.Words(rows.joinToString("\n")); rows.clear() }
    for (row in text.split('\n')) {
        val m = Material.EMBED.matchEntire(row)
        if (m == null) rows += row
        else { flush(); out += Part.Embed(row, m.groupValues[2], m.groupValues[1] == "사진", m.groupValues[3].toIntOrNull()?.coerceIn(10, 100) ?: 100) }
    }
    flush()
    if (out.last() is Part.Embed) out += Part.Words("", spare = true)
    return out
}

/** [partsOf]를 거꾸로 한다. 손대지 않았으면 처음 글과 똑같다. */
fun textOf(parts: List<Part>) = parts.filterNot { it is Part.Words && it.spare && it.text.isEmpty() }.joinToString("\n") { when (it) { is Part.Words -> it.text; is Part.Embed -> it.line } }

// ---------- 마감 ----------
/** 마감을 알려 줄 때 하나 */
data class Reminder(val projectId: String, val name: String, val deadline: String, val daysLeft: Int, val at: LocalDateTime) { val key get() = "$projectId|$deadline|$daysLeft" }

val Project.tracksDeadline get() = !isArchived && status == ProjectStatus.Writing

fun remindersOf(projects: List<Project>): List<Reminder> = projects.filter { it.tracksDeadline }.flatMap { p ->
    Deadline.schedule(p.deadline).map { (left, at) -> Reminder(p.id, p.name, p.deadline, left, at) }
}

/** 마감은 빈 글, 2026-12-31, 2026-12-31T18:00 셋 중 하나다. */
object Deadline {
    /** 시간이 따로 없으면 그날 끝까지 쓸 수 있다. */
    private fun end(value: String): LocalDateTime? = if ('T' in value) {
        runCatching { LocalDateTime.parse(value) }.getOrNull()
    } else date(value)?.atTime(java.time.LocalTime.MAX)

    fun isUpcoming(value: String, now: LocalDateTime) = end(value)?.isAfter(now) == true

    fun next(projects: List<Project>, now: LocalDateTime): Project? = projects.asSequence()
        .filter { it.tracksDeadline }
        .mapNotNull { project -> end(project.deadline)?.takeIf { it > now }?.let { it to project } }
        .minByOrNull { it.first }?.second

    /** 예약과 화면에 같은 시각을 쓴다. 당일 정오 전 마감은 오전 7시, 그 외는 9시. */
    internal fun schedule(value: String): List<Pair<Int, LocalDateTime>> {
        val end = end(value) ?: return emptyList()
        return listOf(3, 1, 0).mapNotNull { left ->
            val at = end.toLocalDate().minusDays(left.toLong()).atTime(if (left == 0 && end.hour < 12) 7 else 9, 0)
            if (at < end) left to at else null
        }
    }

    fun upcomingReminderDays(value: String, now: LocalDateTime): List<Int> =
        schedule(value).filter { it.second > now }.map { it.first }

    fun date(value: String): LocalDate? = runCatching { LocalDate.parse(value.take(10)) }.getOrNull()
    fun time(value: String): String = if ('T' in value) value.substringAfter('T') else ""
    fun isValid(value: String) = value.isEmpty() || runCatching {
        if ('T' in value) LocalDateTime.parse(value).let { value.length == 16 } else LocalDate.parse(value).let { value.length == 10 }
    }.getOrDefault(false)

    fun daysLeft(value: String, today: LocalDate): Int? = date(value)?.let { ChronoUnit.DAYS.between(today, it).toInt() }
    fun label(days: Int) = when { days == 0 -> "D-DAY"; days > 0 -> "D-$days"; else -> "D+${-days}" }

    /** "12월 31일 목요일 18:00" */
    fun describe(value: String): String {
        val d = date(value) ?: return ""
        val day = "월화수목금토일"[d.dayOfWeek.value - 1]
        return listOf("${d.monthValue}월 ${d.dayOfMonth}일 ${day}요일", time(value)).filter(String::isNotEmpty).joinToString(" ")
    }
}

// ---------- 첨삭 위치 ----------
/** 글이 바뀐 만큼 첨삭 의견이 가리키는 자리를 옮긴다. PC판 moveComments에서 커서 정보를 뺀 규칙이다. */
internal fun moveComments(comments: List<JsonObject>, before: String, after: String): List<JsonObject> {
    var start = 0
    var end = before.length
    val delta = after.length - before.length
    while (start < before.length && start < after.length && before[start] == after[start]) start++
    while (end > start && end + delta > start && before[end - 1] == after[end + delta - 1]) end--
    return comments.map { c ->
        val a = c.number("start").toInt()
        val quote = c.text("quote")
        val b = a + quote.length
        when {
            a < 0 -> c
            !before.startsWith(quote, a) -> c.with("start" to -1)
            end <= a -> c.with("start" to a + delta)
            start >= b -> c
            start > a || end < b -> {
                val from = if (start < a) end + delta else a
                val to = if (end > b) start else b + delta
                val next = after.substring(from, maxOf(from, to))
                val original = c.text("originalQuote").ifEmpty { quote }
                c.with("start" to from, "quote" to next, "originalQuote" to original.takeIf { it != next })
            }
            else -> {
                val found = after.indexOf(quote)
                val sure = found >= 0 && before.indexOf(quote) == a && before.lastIndexOf(quote) == a && after.lastIndexOf(quote) == found
                c.with("start" to if (sure) found else -1)
            }
        }
    }
}

// ---------- 예시 ----------
/** 예시처럼 정해진 ID가 필요한 때만 쓴다. */
fun Question.withId(id: String) = Question(json.with("id" to id))
fun Project.withId(id: String) = Project(json.with("id" to id))
fun Material.withId(id: String) = Material(json.with("id" to id))
fun Spec.withId(id: String) = Spec(json.with("id" to id))
