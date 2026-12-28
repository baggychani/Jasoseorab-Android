package io.github.baggychani.jasoseorab

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import androidx.core.content.edit
import io.github.baggychani.jasoseorab.core.News
import io.github.baggychani.jasoseorab.core.Release
import io.github.baggychani.jasoseorab.core.UpdateTrouble
import io.github.baggychani.jasoseorab.core.UpdateTrouble.Why
import io.github.baggychani.jasoseorab.core.Updates
import io.github.baggychani.jasoseorab.core.newsAfter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

/**
 * 새 버전을 알아보고, 받아서, 안드로이드의 설치 화면까지 데려다준다. 앱을 켤 때와 켜 두는 동안 1시간마다 알아본다.
 * 설치는 늘 덮어쓰기라 글은 그대로 남는다. 서명이 다르면 안드로이드도 설치해 주지 않는다.
 */
class Update(private val context: Context, private val desk: Desk, private val scope: CoroutineScope) {
    /** 지금 앱보다 새 버전 */
    var found by mutableStateOf<Release?>(null); private set
    /** 받은 만큼. 받지 않을 때는 null이다. */
    var done by mutableStateOf<Long?>(null); private set
    /** 다 받아서 설치만 남은 파일 */
    var ready by mutableStateOf<File?>(null); private set
    var trouble by mutableStateOf<UpdateTrouble?>(null); private set
    /** 올라갈 때마다 첫 화면이 비어 있으면 '새 버전이 나왔어요'를 펼친다. */
    var knocks by mutableIntStateOf(0); private set
    /** 업데이트한 뒤 처음 열었을 때 한 번 보여 줄 바뀐 점 */
    var news by mutableStateOf<List<News>>(emptyList()); private set

    // 개발판은 이름이 달라 정식판으로 업데이트할 수 없다.
    internal var on = !BuildConfig.DEBUG
    internal var updates = Updates()
    /** 받은 파일이 이 앱의 새 버전인지 */
    internal var fits: (File, Release) -> Boolean = ::isOurs
    internal var apkUri: (File) -> Uri = { FileProvider.getUriForFile(context, "${context.packageName}.files", it) }
    internal var current = BuildConfig.VERSION_CODE
    private val dir = File(context.cacheDir, "update")
    private val prefs = context.getSharedPreferences("update", Context.MODE_PRIVATE)
    private var clock: Job? = null
    private var work: Job? = null

    /** 업데이트하고 처음 열었는지 본다. */
    fun open() {
        // 0.1.0에는 이 기록이 없었다. 처음 설치한 것이 아니면 그 버전에서 온 것이다.
        val seen = prefs.getInt("seen", if (cameFromOlder()) 1 else 0)
        if (seen == current) return
        prefs.edit { putInt("seen", current) }
        if (seen in 1..<current) news = runCatching { newsAfter(context.resources.openRawResource(R.raw.changes).use { it.readBytes() }.toString(Charsets.UTF_8), seen) }.getOrDefault(emptyList())
        scope.launch(Dispatchers.IO) { dir.deleteRecursively() } // 설치를 마친 파일
    }

    fun awake() {
        clock?.cancel()
        if (on) clock = scope.launch { while (true) { look(); delay(HOUR) } }
    }

    fun asleep() { clock?.cancel() }

    /** 새 버전이 있는지만 본다. 인터넷이 없거나 GitHub이 바쁘면 조용히 넘어가고 다음에 다시 본다. */
    private suspend fun look() {
        val latest = try { withContext(Dispatchers.IO) { updates.latest() } } catch (_: UpdateTrouble) { return }
        val next = latest?.takeIf { it.code > current }
        if (next != found && done == null) { found = next; ready = null; trouble = null }
        val told = prefs.getInt("later", 0) == next?.code && System.currentTimeMillis() - prefs.getLong("laterAt", 0) in 0..DAY
        if (next != null && !told) knocks++
    }

    /** 오늘은 다시 펼치지 않는다. 첫 화면의 이름표는 남아 있다. */
    fun later() { found?.let { prefs.edit { putInt("later", it.code); putLong("laterAt", System.currentTimeMillis()) } } }

    /** 받아서 확인한 다음 설치 화면을 연다. 이미 받아 두었으면 바로 연다. */
    fun start(show: (Intent) -> Unit) {
        val release = found ?: return
        if (work?.isActive == true) return
        work = scope.launch {
            trouble = null; done = 0
            try {
                val file = withContext(Dispatchers.IO) {
                    updates.download(release, dir) { got, _ -> done = got }.also { if (!fits(it, release)) { it.delete(); throw UpdateTrouble(Why.Broken, "이 앱의 새 버전이 아님") } }
                }
                ready = file
                // 설치하는 동안 앱이 꺼지므로 쓰던 글부터 모두 저장한다.
                if (!desk.ready || desk.receiving) throw UpdateTrouble(Why.Unsaved)
                desk.saveNow()
                if (desk.trouble) throw UpdateTrouble(Why.Unsaved)
                val uri = apkUri(file)
                // 설치 화면을 따로 띄워야, 이 앱이 바뀌는 동안에도 남아 있다가 끝나고 '열기'를 보여 준다.
                try { show(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)) }
                catch (e: ActivityNotFoundException) { throw UpdateTrouble(Why.Blocked, "", e) } catch (e: SecurityException) { throw UpdateTrouble(Why.Blocked, "", e) }
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                trouble = e as? UpdateTrouble ?: UpdateTrouble(Why.Blocked, e.javaClass.simpleName, e)
            } finally { done = null }
        }
    }

    fun read() { news = emptyList() }

    /** 같은 앱이고, 버전이 더 높고, 서명한 사람이 같은지 본다. 서명은 설치할 때 안드로이드가 다시 확인한다. */
    private fun isOurs(file: File, release: Release): Boolean {
        val packages = context.packageManager
        val new = packages.getPackageArchiveInfo(file.path, PackageManager.GET_SIGNING_CERTIFICATES) ?: return false
        val old = packages.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        return new.packageName == context.packageName && new.longVersionCode == release.code.toLong() && new.longVersionCode > old.longVersionCode && (new.signers().isEmpty() || new.signers() == old.signers())
    }

    private fun cameFromOlder() = context.packageManager.getPackageInfo(context.packageName, 0).let { it.lastUpdateTime > it.firstInstallTime }

    private fun PackageInfo.signers() = signingInfo?.apkContentsSigners.orEmpty().map { MessageDigest.getInstance("SHA-256").digest(it.toByteArray()).toList() }.toSet()

    private companion object { const val HOUR = 3_600_000L; const val DAY = 20 * HOUR }
}
