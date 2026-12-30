package io.github.baggychani.jasoseorab

import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import io.github.baggychani.jasoseorab.core.Ask
import io.github.baggychani.jasoseorab.core.Drive
import io.github.baggychani.jasoseorab.core.DriveTrouble
import io.github.baggychani.jasoseorab.core.DriveTrouble.Why
import io.github.baggychani.jasoseorab.core.ImportResult
import io.github.baggychani.jasoseorab.core.PcDrive
import io.github.baggychani.jasoseorab.core.PcFile
import io.github.baggychani.jasoseorab.core.PcFolder
import io.github.baggychani.jasoseorab.core.Standing
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 구글 드라이브로 PC와 글을 맞춘다. 앱을 열 때, 종이를 덮을 때, 그리고 켜 두는 동안 2분마다 맞춘다.
 * 종이에 쓰는 동안에는 PC의 글을 넣지 않는다. 쓰던 글 밑에서 글이 바뀌면 서로 덮을 수 있기 때문이다.
 */
class PcLink(private val context: Context, private val desk: Desk, private val scope: CoroutineScope, internal var login: Login = Google(context)) {
    var linked by mutableStateOf(false); private set
    /** 지금 하고 있는 일 */
    var doing by mutableStateOf<String?>(null); private set
    var trouble by mutableStateOf<DriveTrouble?>(null); private set
    /** 드라이브에 자소서랍 폴더가 여럿이면 사용자가 고른다. */
    var choices by mutableStateOf<List<PcFolder>>(emptyList()); private set
    var standing by mutableStateOf(Standing()); private set
    /** 핸드폰의 글을 받을 줄 아는 PC판이 이 폴더를 쓰고 있다. */
    var pcListens by mutableStateOf(false); private set
    /** 고치는 종이가 펼쳐져 있는지. 화면이 알려 준다. 화면이 알려 주기 전에는 펼쳐져 있다고 본다. 쓰던 종이를 되펼치는 사이에 그 밑의 글이 바뀌면 안 된다. */
    var editing: () -> Boolean = { true }
    internal var host: String? = null

    private val prefs = context.getSharedPreferences("link", Context.MODE_PRIVATE)
    var account by mutableStateOf(prefs.getString("account", null)?.takeIf { it.isNotBlank() }); private set
    /** PC와 마지막으로 끝까지 주고받은 때. 앱을 다시 열어도 남는다. */
    var syncedAt by mutableLongStateOf(prefs.getLong("syncedAt", 0L)); private set
    /** 앱을 처음 열었을 때 잇기를 권한 적이 있다. */
    var greeted get() = prefs.getBoolean("greeted", false); set(value) = prefs.edit { putBoolean("greeted", value) }

    /** PC에서 소재와 스펙에 넣어 둔 사진과 파일. 열쇠는 mat_<소재 ID>나 spec_<스펙 ID>다. */
    var files by mutableStateOf<Map<String, List<PcFile>>>(emptyMap()); private set
    private val list = File(context.filesDir, "pc-files.json")
    private val shown = File(context.cacheDir, "files")
    private val getting = Mutex()

    private val cache = File(context.cacheDir, "drive")
    private val turn = Mutex()
    private var token = ""
    /** 마지막으로 넣은 PC의 글. 그대로면 다시 넣지 않는다. */
    private var seen: String? = null
    /** 드라이브에 있는 것을 확인한 글 */
    private val there = HashSet<String>()
    private var clock: Job? = null
    /** 맞추는 사이에 또 맞출 일이 생겼다. */
    private var again = false

    suspend fun open() {
        linked = desk.connection() != null
        if (linked) { standing = desk.standing(); files = withContext(Dispatchers.IO) { runCatching { PcFile.read(list.readText()) }.getOrDefault(emptyMap()) } }
    }

    /** 백업을 넣는 사이에 연결이 바뀌어도, 앞 폴더에서 읽은 글과 새 쪽지를 섞지 않는다. */
    suspend fun importBackup(file: File): Result<ImportResult> = takeTurn {
        withContext(NonCancellable) {
            val before = desk.connection()
            val result = desk.importBackup(file)
            if (result.isSuccess) {
                val after = desk.connection()
                seen = null
                if (before != after) {
                    clearLink()
                    linked = after != null
                    if (linked) greeted = true
                }
                if (linked) standing = desk.standing()
            }
            result
        }
    }

    // ---------- 때에 맞춰 ----------
    fun awake() {
        clock?.cancel()
        clock = scope.launch { while (true) { sync(); delay(120_000) } }
    }

    fun asleep() {
        clock?.cancel()
        // 앱을 닫아도, 인터넷이 없어도, 나중에 이어서 올린다.
        if (linked && account != null) scope.launch { runCatching { if (desk.notes().any { it.id !in there }) SendJob.plan(context) } }
    }

    /** 종이를 덮었다. 곧바로 다른 종이를 펼 수 있으니 조금 기다린다. */
    fun nudge() = scope.launch { delay(1200); sync() }

    fun sync() {
        if (!linked || account == null || editing()) return
        if (turn.isLocked) again = true else work { exchange(key()) }
    }

    // ---------- 버튼 ----------
    /** 구글 계정을 고르고 잇는다. 구글 화면이 필요하면 ask로 띄우고, 돌아오면 [answered]로 이어 간다. */
    fun link(ask: (PendingIntent) -> Unit) = work("구글 계정을 확인하고 있어요") {
        when (val answer = login.ask(account, pick = !linked || account == null)) { is Login.Answer.Ask -> ask(answer.screen); is Login.Answer.Key -> begin(answer.token) }
    }

    fun answered(data: Intent?) = work("구글 계정을 확인하고 있어요") { begin(login.read(data).token) }

    fun choose(folder: PcFolder) = work { choices = emptyList(); exchange(token, folder) }

    /** 다르게 고친 글 가운데 하나를 고르고, 곧바로 PC에 알린다. */
    fun pick(ask: Ask, phone: Boolean) = scope.launch { desk.choose(ask, phone); standing = desk.standing(); sync() }

    /** 사진이나 파일을 받아 둔 곳. 한 번 받은 것은 인터넷이 없어도 보인다. */
    suspend fun fetch(file: PcFile): File = getting.withLock {
        val to = File(shown, "${file.md5}.${file.name.substringAfterLast('.', "bin").lowercase()}")
        withContext(Dispatchers.IO) {
            if (to.isFile) to.setLastModified(System.currentTimeMillis())
            else {
                val key = key()
                try { drive(key).save(file, to) } catch (e: DriveTrouble) { if (e.why != Why.Login) throw e; login.forget(key); drive(key()).save(file, to) }
                // 오래 보지 않은 것부터 비워 300MB를 넘지 않게 한다.
                var room = 300L * 1024 * 1024
                shown.listFiles().orEmpty().sortedByDescending { it.lastModified() }.forEach { room -= it.length(); if (room < 0 && it != to) it.delete() }
            }
        }
        to
    }

    fun unlink() = work("연결을 끊고 있어요") {
        desk.disconnect()
        clearLink()
    }

    private suspend fun clearLink() {
        linked = false; seen = null; there.clear(); syncedAt = 0; standing = Standing(); account = null; files = emptyMap()
        token = ""; choices = emptyList(); trouble = null; pcListens = false
        prefs.edit { remove("account"); remove("syncedAt") }
        withContext(Dispatchers.IO) { list.delete(); shown.deleteRecursively() }
    }

    // ---------- 하는 일 ----------
    private suspend fun <T> takeTurn(block: suspend () -> T): T {
        val result = turn.withLock { block() }
        if (again) { again = false; sync() }
        return result
    }

    private fun work(what: String = "PC와 동기화하고 있어요", block: suspend () -> Unit) = scope.launch {
        if (turn.isLocked) return@launch
        takeTurn {
            doing = what
            try {
                block()
                trouble = null
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                trouble = e as? DriveTrouble ?: DriveTrouble(Why.Other, e.message.orEmpty(), e)
            } finally {
                doing = null
            }
        }
    }

    /** 이미 허락한 계정의 열쇠. 다시 허락해야 하면 사용자가 버튼을 누를 때까지 기다린다. */
    private suspend fun key(): String {
        val owner = account ?: throw DriveTrouble(Why.Login)
        return (login.ask(owner) as? Login.Answer.Key)?.token ?: throw DriveTrouble(Why.Login)
    }

    private suspend fun begin(key: String) {
        val owner = withContext(Dispatchers.IO) { drive(key).owner() }
        if (owner.isBlank()) throw DriveTrouble(Why.Login)
        exchange(key)
        // 복원한 핸드폰에서 다른 계정을 골랐다면 저장하지 않고 다시 고르게 한다.
        account = owner
        prefs.edit { putString("account", owner) }
    }

    private fun drive(key: String) = host?.let { Drive(key, it) } ?: Drive(key)

    private suspend fun exchange(key: String, chosen: PcFolder? = null) {
        try { talk(key, chosen) } catch (e: DriveTrouble) {
            if (e.why != Why.Login) throw e
            login.forget(key)
            talk(key(), chosen)
        }
    }

    private suspend fun talk(key: String, chosen: PcFolder?) {
        token = key
        val pc = PcDrive(drive(key), cache)
        val link = desk.connection()
        // 목록을 띄운 사이에 폴더가 바뀔 수 있으므로 눌렀을 때도 식별 번호를 확인한다.
        val folders = withContext(Dispatchers.IO) { pc.folders() }
        if (folders.isEmpty()) throw DriveTrouble(Why.NoFolder)
        val selected = link?.folderId ?: chosen?.id
        if (selected == null && folders.size > 1) { choices = folders; return }
        val folder = if (selected == null) folders.single() else folders.find { it.id == selected }
            ?: throw DriveTrouble(if (link == null) Why.Unsettled else Why.OtherFolder)
        doing = "PC의 글을 보고 있어요"
        val copy = withContext(Dispatchers.IO) { pc.read(folder, seen) { done, all -> doing = "PC의 글을 받고 있어요  $done/$all" } }
        if (copy != null) {
            if (link == null) desk.connect(folder.id)
            linked = true; greeted = true
            val result = desk.receive(copy, editing)
            if (result != null) {
                seen = copy.mark; pcListens = copy.takesNotes
                if (result.returned.isNotEmpty()) desk.toast = Toast("PC에서 그 뒤에 고친 글이라 버리지 않았어요\n${result.returned.joinToString(", ")}")
                else if (result.removed > 0) desk.toast = Toast("PC에서 지운 글 ${result.removed}개를 휴지통으로 옮겼어요")
                else if (link != null && result.added + result.updated > 0) desk.toast = Toast("PC의 새 글을 넣었어요")
            }
        }
        send(pc, folder.id)
        val found = withContext(Dispatchers.IO) { pc.files(folder).also { if (it != files) list.writeText(PcFile.write(it)) } }
        files = found
        syncedAt = System.currentTimeMillis()
        prefs.edit { putLong("syncedAt", syncedAt) }
    }

    private suspend fun send(pc: PcDrive, folderId: String) {
        try {
            val open = desk.notes()
            // 처리 결과보다 본문이나 지난 글의 표시가 늦게 오면 다음에 같은 파일도 다시 대조해 대기 기한을 확인한다.
            if (open.isNotEmpty()) seen = null
            val notes = open.filter { it.folderId.isNotBlank() && it.id !in there }
            if (notes.any { it.folderId != folderId }) throw DriveTrouble(Why.OtherFolder)
            if (notes.isNotEmpty()) doing = "핸드폰에서 고친 글을 올리고 있어요"
            for (some in notes.chunked(20)) {
                val sent = HashSet<String>()
                try { withContext(Dispatchers.IO) { pc.send(some) { sent += it.id } } } finally { there += sent; desk.markSent(sent) }
            }
        } finally {
            standing = desk.standing()
            if (standing.waiting.isNotEmpty()) seen = null
        }
    }

    /** 화면 없이 올리기만 한다. PC의 글은 다음에 앱을 열 때 받는다. 나중에 다시 해 봐야 하면 거짓이다. */
    suspend fun sendOnly(): Boolean = takeTurn {
        val link = desk.connection() ?: return@takeTurn true
        if (account == null) return@takeTurn true
        try {
            val pc = PcDrive(drive(key()), cache)
            val folders = withContext(Dispatchers.IO) { pc.folders() }
            if (folders.none { it.id == link.folderId }) throw DriveTrouble(Why.OtherFolder)
            send(pc, link.folderId)
            true
        } catch (e: DriveTrouble) {
            e.why != Why.Offline && e.why != Why.Busy
        } finally { doing = null }
    }
}

/** 앱을 닫은 뒤에도 인터넷이 닿으면 핸드폰에서 고친 글을 올린다. */
class SendJob : JobService() {
    private var job: Job? = null
    override fun onStartJob(params: JobParameters): Boolean {
        val app = application as JasoseorabApp
        job = app.scope.launch { val done = runCatching { app.link.sendOnly() }.getOrDefault(false); jobFinished(params, !done) }
        return true
    }
    override fun onStopJob(params: JobParameters): Boolean { job?.cancel(); return true }

    companion object {
        fun plan(context: Context) {
            context.getSystemService(JobScheduler::class.java).schedule(JobInfo.Builder(1, ComponentName(context, SendJob::class.java)).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).build())
        }
    }
}
