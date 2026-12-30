package io.github.baggychani.jasoseorab.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import io.github.baggychani.jasoseorab.R
import io.github.baggychani.jasoseorab.core.Project

@Composable
internal fun ConfirmProjectTrash(project: Project, dismiss: () -> Unit, confirm: () -> Unit) {
    val name = listOf(project.name, project.role).filter(String::isNotBlank).joinToString(" · ")
    ConfirmRemoval("이 지원서를 버릴까요?", name, "휴지통에서 되돌릴 수 있어요.", "버리기", dismiss, confirm)
}

@Composable
internal fun ConfirmQuestionDelete(name: String, dismiss: () -> Unit, confirm: () -> Unit) {
    ConfirmRemoval("이 문항을 삭제할까요?", name, "질문과 답변이 함께 삭제돼요.", "삭제", dismiss, confirm)
}

@Composable
internal fun ConfirmUnlink(account: String, unsent: Int, dismiss: () -> Unit, confirm: () -> Unit) {
    ConfirmRemoval("PC와 연동을 해제할까요?", account, if (unsent > 0) "글은 그대로 남아요. 아직 올리지 못한 글 ${unsent}개는 핸드폰에만 있어요." else "글은 핸드폰과 PC에 그대로 남아요.", "해제", dismiss, confirm)
}

@Composable
internal fun ConfirmRestore(file: String, dismiss: () -> Unit, confirm: () -> Unit) {
    ConfirmRemoval("이 백업을 되살릴까요?", file, "핸드폰에서 고친 글은 그대로 남아요.", "되살리기", dismiss, confirm)
}

@Composable
private fun ConfirmRemoval(
    title: String, name: String, detail: String, action: String, dismiss: () -> Unit, confirm: () -> Unit,
) {
    Dialog(onDismissRequest = dismiss) {
        Column(Modifier.width(340.dp).art(R.drawable.card).verticalScroll(rememberScrollState())) {
            Column(Modifier.padding(start = 22.dp, top = 20.dp, end = 22.dp, bottom = 10.dp)) {
                Txt(title, plain(19.0, 1.4, 600), Modifier.semantics { heading() })
                if (name.isNotEmpty()) Txt(name, plain(16.0, 1.4), Modifier.padding(top = 12.dp), lines = 3)
                Txt(detail, plain(14.0, 1.4), Modifier.padding(top = 6.dp), color = Crayon.Soft)
            }
            Acts {
                Btn("취소", onClick = dismiss)
                Btn(action, R.drawable.btn_blue, onClick = confirm)
            }
        }
    }
}
