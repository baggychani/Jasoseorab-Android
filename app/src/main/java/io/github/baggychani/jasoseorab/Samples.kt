package io.github.baggychani.jasoseorab

import io.github.baggychani.jasoseorab.core.Limit
import io.github.baggychani.jasoseorab.core.LimitUnit
import io.github.baggychani.jasoseorab.core.Material
import io.github.baggychani.jasoseorab.core.Project
import io.github.baggychani.jasoseorab.core.ProjectStatus
import io.github.baggychani.jasoseorab.core.Question
import io.github.baggychani.jasoseorab.core.QuestionStatus
import io.github.baggychani.jasoseorab.core.Shelf
import io.github.baggychani.jasoseorab.core.Spec
import io.github.baggychani.jasoseorab.core.SpecKind
import io.github.baggychani.jasoseorab.core.withId
import java.time.LocalDate

/** 둘러보기용 예시. 회사와 내용은 모두 지어낸 것이고, 마감은 여는 날에 맞춘다. */
object Samples {
    fun owns(id: String) = id.startsWith("ex_")

    private class Qa(val title: String, val max: Int, val text: String)
    private fun project(id: String, name: String, role: String, due: Long, vararg qa: Qa): Project {
        val limit = Limit(LimitUnit.Chars, max = 700)
        val questions = qa.mapIndexed { i, q ->
            Question.new(q.title, limit.copy(max = q.max)).withId("ex_${id}_$i").write(q.text, 1)
                .let { if (q.text.isNotEmpty() && due < 0) it.edit(status = QuestionStatus.Done) else it }
        }
        return Project.new(name, role, LocalDate.now().plusDays(due).toString(), limit, questions).withId("ex_$id")
            .let { if (due < 0) it.edit(status = ProjectStatus.Submitted) else it }
    }

    private fun note(id: String, title: String, text: String, vararg tags: String) = Material.new(1).withId("ex_$id").edit(title, text, tags.toList(), 1)
    private fun spec(id: String, kind: SpecKind, vararg values: Pair<String, String>) = Spec.new(kind, 1).withId("ex_$id").edit(values.toMap(), 1)

    fun make() = Shelf(
        projects = listOf(
            project("snail", "달팽이문고", "콘텐츠 기획 신입", 3,
                Qa("지원한 이유를 적어 주세요.", 700, "동네 도서관에서 여섯 달 동안 어린이 낭독 모임을 도왔습니다. 처음에는 책을 고르는 일이 전부라고 생각했는데, 아이들이 끝까지 듣는 책은 글보다 질문이 좋은 책이었습니다. 그때부터 책 옆에 놓일 질문지를 만들었고, 모임에 남는 아이가 절반에서 열에 아홉으로 늘었습니다.\n\n달팽이문고의 느린 읽기 꾸러미는 제가 손으로 만들던 질문지와 닮아 있었습니다. 한 권을 오래 읽게 하는 기획을 이곳에서 제대로 배우고 싶습니다."),
                Qa("함께 일하며 의견이 달랐던 경험을 적어 주세요.", 600, "교내 신문 특집호를 만들 때 사진을 크게 싣자는 편과 글을 살리자는 편이 갈렸습니다. 저는 두 시안을 모두 만들어 독자 스무 명에게 보여 주자고 했습니다. 표지는 사진이, 안쪽은 글이 좋다는 답이 많았고 그대로 나누어 실었습니다. 취향을 다투는 대신 읽을 사람에게 묻는 편이 빠르다는 걸 배웠습니다."),
                Qa("입사 후 만들고 싶은 책을 소개해 주세요.", 500, "")),
            project("bridge", "구름다리교육", "학습 콘텐츠 개발", 9,
                Qa("가르치거나 설명해 본 경험을 적어 주세요.", 800, "교육 봉사에서 분수를 어려워하는 학생을 만났습니다. 설명을 세 번 바꾸어도 통하지 않아, 설명을 멈추고 학생에게 저를 가르쳐 달라고 했습니다. 학생이 막히는 자리가 그제야 보였습니다. 이후 모든 수업을 학생이 먼저 설명하는 순서로 바꾸었고, 같은 방식을 정리한 안내문을 다음 봉사자에게 넘겼습니다."),
                Qa("스스로 부족하다고 느낀 점과 노력을 적어 주세요.", 600, "일을 혼자 끝까지 쥐고 있는 편이었습니다. 행사 준비 때 포스터를 늦게 공유해 인쇄가 하루 밀린 뒤로는, 반쯤 되었을 때 먼저 보여 주는 규칙을 세웠습니다. 덜 된 것을 보여 주는 일은 아직 부끄럽지만 고칠 시간이 생긴다는 걸 알게 되었습니다.")),
            project("tree", "느티나무재단", "청년 사업 지원", 16,
                Qa("우리 재단에 관심을 가진 계기를 적어 주세요.", 700, "골목 축제에서 안내를 맡았을 때 후원처 이름을 처음 눈여겨보았습니다. 무대보다 쉼터와 그늘막에 예산을 쓴 축제였습니다. 눈에 띄지 않는 곳을 먼저 챙기는 방식이 마음에 남아 재단이 하는 다른 일도 찾아보게 되었습니다."),
                Qa("맡고 싶은 사업과 이유를 적어 주세요.", 700, "")),
            project("wave", "물결상사", "해외 영업 지원", -4,
                Qa("낯선 환경에 적응한 경험을 적어 주세요.", 600, "교환 학생 첫 주에 기숙사 공용 부엌의 규칙을 몰라 곤란했습니다. 물어볼 곳이 마땅치 않아 제가 겪은 것을 그림으로 그려 냉장고에 붙였더니 다른 학생들이 한 줄씩 보탰습니다. 학기가 끝날 때는 여섯 나라 말로 적힌 부엌 안내문이 되었습니다."),
                Qa("실수를 바로잡은 경험을 적어 주세요.", 500, "행사 물품을 한 상자 덜 주문한 적이 있습니다. 바로 팀에 알리고 가까운 가게 네 곳에 전화해 두 시간 만에 채웠습니다. 그 뒤로 주문서에는 받는 사람이 세어 보는 칸을 따로 두었습니다.")),
        ),
        materials = listOf(
            note("ask", "낭독 모임 질문지", "아이들이 끝까지 듣는 책은 질문이 좋은 책이었다. 질문지를 만든 뒤 남는 아이가 절반에서 열에 아홉으로.", "기획"),
            note("board", "세 줄 판서", "판서를 세 줄로 줄이니 학생들이 받아 적는 대신 나를 봤다.", "수업"),
            note("two", "두 시안을 다 만들기", "의견이 갈리면 둘 다 만들어 읽을 사람에게 보여 준다. 스무 명에게 물었더니 답이 나왔다.", "협업"),
            note("fridge", "부엌 안내문", "교환 학생 때 냉장고에 붙인 그림. 여섯 나라 말로 늘어났다. 적응력 문항에 쓰기.", "적응"),
            note("tent", "골목 축제 천막", "비가 와서 안내소를 천막으로 옮겼다. 길 안내 종이를 다시 그려 삼십 분 만에 붙였다.", "순발력"),
            note("half", "반쯤 되면 보여 주기", "포스터를 늦게 공유해서 인쇄가 하루 밀렸다. 그 뒤로 세운 규칙.", "실수"),
        ),
        specs = listOf(
            spec("pc", SpecKind.Cert, "name" to "컴퓨터활용능력", "grade" to "1급", "number" to "00-K0-000000", "date" to "2025-03-14", "issuer" to "예시기관"),
            spec("toeic", SpecKind.Lang, "name" to "토익", "language" to "영어", "score" to "905", "date" to "2026-01-25", "expires" to "2028-01-25"),
            spec("korea", SpecKind.Cert, "name" to "한국사능력검정", "grade" to "1급", "number" to "00-000000", "date" to "2024-08-23", "issuer" to "예시기관"),
            spec("prize", SpecKind.Award, "name" to "교내 기획 공모전", "grade" to "장려상", "date" to "2024-11-08", "issuer" to "예시대학교"),
            spec("design", SpecKind.Edu, "name" to "편집 디자인 과정", "hours" to "40시간", "date" to "2025-07-01", "end" to "2025-07-26", "issuer" to "예시교육원"),
        ),
    )
}
