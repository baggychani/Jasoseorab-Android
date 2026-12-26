package io.github.baggychani.jasoseorab

import android.accounts.Account
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.ClearTokenRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Task
import io.github.baggychani.jasoseorab.core.DriveTrouble
import io.github.baggychani.jasoseorab.core.DriveTrouble.Why
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** 드라이브를 여는 한 시간짜리 열쇠를 받아 오는 곳 */
interface Login {
    sealed interface Answer {
        class Key(val token: String) : Answer
        /** 계정을 고르거나 허락하는 구글 화면을 먼저 보여 줘야 한다. */
        class Ask(val screen: PendingIntent) : Answer
    }
    /** pick이 참이면 이미 허락한 계정이 있어도 어느 계정으로 할지 다시 묻는다. */
    suspend fun ask(account: String?, pick: Boolean = false): Answer
    /** 구글 화면에서 돌아온 답 */
    fun read(data: Intent?): Answer.Key
    /** 더는 통하지 않는 열쇠를 버린다. */
    suspend fun forget(token: String)
}

/**
 * 구글 계정으로 로그인한다. PC의 글은 보기만 하고(drive.readonly) 이 앱이 만든 파일만 쓸 수 있는(drive.file) 권한을 받는다.
 * 구글은 패키지 이름과 서명으로 이 앱을 알아보므로 앱 안에 적어 둘 비밀값이 없다. 받은 열쇠도 저장하지 않는다.
 */
class Google(private val context: Context) : Login {
    private val client get() = Identity.getAuthorizationClient(context)

    override suspend fun ask(account: String?, pick: Boolean): Login.Answer {
        val request = AuthorizationRequest.builder().setRequestedScopes(SCOPES.map(::Scope))
        if (pick) request.setPrompt(AuthorizationRequest.Prompt.SELECT_ACCOUNT)
        else if (!account.isNullOrEmpty()) request.setAccount(Account(account, "com.google"))
        val result = client.authorize(request.build()).wait()
        return result.pendingIntent?.takeIf { result.hasResolution() }?.let { Login.Answer.Ask(it) } ?: result.key()
    }

    override fun read(data: Intent?): Login.Answer.Key = try { client.getAuthorizationResultFromIntent(data).key() } catch (e: ApiException) { throw e.trouble() }

    override suspend fun forget(token: String) { runCatching { client.clearToken(ClearTokenRequest.builder().setToken(token).build()).wait() } }

    private fun AuthorizationResult.key(): Login.Answer.Key {
        if (!grantedScopes.containsAll(SCOPES)) throw DriveTrouble(Why.Permission, "일부만 허락함")
        return Login.Answer.Key(accessToken ?: throw DriveTrouble(Why.Login, "열쇠를 받지 못함"))
    }

    private suspend fun <T> Task<T>.wait(): T = suspendCancellableCoroutine { go ->
        addOnSuccessListener { go.resume(it) }
        addOnFailureListener { go.resumeWithException((it as? ApiException)?.trouble() ?: DriveTrouble(Why.Other, it.javaClass.simpleName, it)) }
        addOnCanceledListener { go.cancel() }
    }

    private fun ApiException.trouble() = DriveTrouble(when (statusCode) {
        CommonStatusCodes.DEVELOPER_ERROR -> Why.Setup
        CommonStatusCodes.CANCELED -> Why.Closed
        CommonStatusCodes.NETWORK_ERROR, CommonStatusCodes.TIMEOUT -> Why.Offline
        CommonStatusCodes.SIGN_IN_REQUIRED, CommonStatusCodes.INVALID_ACCOUNT, CommonStatusCodes.RESOLUTION_REQUIRED -> Why.Login
        else -> Why.Other
    }, "구글 $statusCode", this)

    private companion object {
        val SCOPES = listOf("https://www.googleapis.com/auth/drive.readonly", "https://www.googleapis.com/auth/drive.file")
    }
}
