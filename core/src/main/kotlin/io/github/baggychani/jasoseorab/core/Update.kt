package io.github.baggychani.jasoseorab.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.security.MessageDigest

// 새 버전을 알아보고 받는다. 새 버전은 공개 저장소의 GitHub 릴리스에 APK와 소식 파일(update.json)로 올려 둔다.
// 받기만 하고 아무것도 보내지 않는다. 설치해도 되는 파일인지는 여기서 한 번, 핸드폰이 서명으로 한 번 더 본다.

/** 새로워진 점 하나 */
data class News(val title: String, val text: String)

/** 릴리스에 올려 둔 버전 */
data class Release(val version: String, val code: Int, val size: Long, val sha256: String, val news: List<News> = emptyList()) {
    val file get() = "Jasoseorab-$version.apk"
}

/** 새 버전을 받지 못한 까닭 */
class UpdateTrouble(val why: Why, val detail: String = "", cause: Throwable? = null) : IOException("$why $detail", cause) {
    enum class Why {
        /** 인터넷에 닿지 않거나 받다가 끊겼다. */ Offline,
        /** GitHub이 파일을 주지 않는다. */ Busy,
        /** 받은 파일이 올려 둔 것과 다르거나 우리 앱이 아니다. */ Broken,
        /** 핸드폰에 남은 공간이 모자란다. */ Full,
        /** 설치 전에 쓰던 글부터 안전하게 남겨야 한다. */ Unsaved,
        /** 이 핸드폰에서 설치 화면을 열 수 없다. */ Blocked,
    }
}

private val VERSION = Regex("^\\d{1,4}\\.\\d{1,4}\\.\\d{1,4}$")
private val SHA256 = Regex("^[0-9a-f]{64}$")
private const val MAX_APK = 200L * 1024 * 1024
private const val MAX_NOTE = 256L * 1024

private fun readNews(json: JsonObject) = json.objects("items").map { News(it.text("title"), it.text("text")) }.filter { it.title.isNotBlank() }

/** 앱에 넣어 둔 바뀐 점(changes.json) 가운데 [after] 뒤에 나온 것. 새것이 먼저다. */
fun newsAfter(changes: String, after: Int): List<News> =
    (parseJson(changes) as JsonArray).filterIsInstance<JsonObject>().filter { it.number("code") > after }.sortedByDescending { it.number("code") }.flatMap(::readNews)

class Updates(private val host: String = "https://github.com") {
    private val releases = "$host/baggychani/Jasoseorab-Android/releases"

    /** 가장 새 버전. 아직 올려 둔 것이 없으면 null이다. */
    fun latest(): Release? {
        val link = open("$releases/latest/download/update.json") ?: return null
        val bytes = link.body(MAX_NOTE) { it.readBytes() }
        val json = runCatching { parseJson(bytes.toString(Charsets.UTF_8)) as JsonObject }.getOrElse { throw UpdateTrouble(UpdateTrouble.Why.Broken, "소식 파일을 읽을 수 없음", it) }
        val release = Release(json.text("version"), json.number("code").toInt(), json.number("size"), json.text("sha256"), readNews(json))
        if (json.text("app") != "Jasoseorab-Android" || !VERSION.matches(release.version) || release.code < 1 || release.size !in 1..MAX_APK || !SHA256.matches(release.sha256))
            throw UpdateTrouble(UpdateTrouble.Why.Broken, "소식 파일의 모양이 다름")
        return release
    }

    /** [dir]에 이미 다 받아 둔 파일. 내용까지 맞을 때만 돌려준다. */
    fun kept(release: Release, dir: File): File? = File(dir, release.file).takeIf { it.isFile && it.length() == release.size && sha256(it) == release.sha256 }

    /** 새 버전을 받는다. 올려 둔 파일과 한 글자라도 다르면 지우고 그만둔다. */
    fun download(release: Release, dir: File, progress: (done: Long, all: Long) -> Unit = { _, _ -> }): File {
        kept(release, dir)?.let { return it }
        dir.mkdirs()
        dir.listFiles().orEmpty().forEach(File::delete)
        if (dir.usableSpace < release.size * 3) throw UpdateTrouble(UpdateTrouble.Why.Full)
        val link = open("$releases/download/v${release.version}/${release.file}") ?: throw UpdateTrouble(UpdateTrouble.Why.Busy, "올려 둔 파일이 없음")
        val part = File(dir, release.file + ".part")
        val hash = MessageDigest.getInstance("SHA-256")
        var done = 0L
        try {
            link.body(release.size) { input ->
                part.outputStream().use { out ->
                    val room = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(room)
                        if (n < 0) break
                        done += n
                        if (done > release.size) throw UpdateTrouble(UpdateTrouble.Why.Broken, "크기가 다름")
                        try { out.write(room, 0, n) } catch (e: IOException) { throw UpdateTrouble(UpdateTrouble.Why.Full, "", e) }
                        hash.update(room, 0, n)
                        progress(done, release.size)
                    }
                }
            }
            if (done < release.size) throw UpdateTrouble(UpdateTrouble.Why.Offline, "받다가 끊김")
            if (hash.digest().hex() != release.sha256) throw UpdateTrouble(UpdateTrouble.Why.Broken, "내용이 다름")
            val file = File(dir, release.file)
            if (!part.renameTo(file)) throw UpdateTrouble(UpdateTrouble.Why.Full, "이름을 바꾸지 못함")
            return file
        } finally { part.delete() }
    }

    // ---------- 받기 ----------
    /** GitHub은 파일을 다른 주소로 넘겨준다. GitHub의 주소로 넘길 때만 따라간다. 올려 둔 것이 없으면 null이다. */
    private fun open(address: String): HttpURLConnection? {
        var at = URI(address)
        repeat(6) {
            val link = at.toURL().openConnection() as HttpURLConnection
            val code = try {
                link.connectTimeout = 15_000
                link.readTimeout = 30_000
                link.useCaches = false
                link.instanceFollowRedirects = false
                link.setRequestProperty("User-Agent", "Jasoseorab-updater")
                link.responseCode
            } catch (e: IOException) { link.disconnect(); throw UpdateTrouble(UpdateTrouble.Why.Offline, "", e) }
            if (code == 200) return link
            val next = link.getHeaderField("Location")
            link.disconnect()
            if (code == 404) return null
            if (code !in listOf(301, 302, 303, 307, 308) || next == null) throw UpdateTrouble(UpdateTrouble.Why.Busy, "$code")
            at = runCatching { at.resolve(next) }.getOrElse { throw UpdateTrouble(UpdateTrouble.Why.Busy, "주소가 이상함", it) }
            if (!trusted(at)) throw UpdateTrouble(UpdateTrouble.Why.Broken, "모르는 곳: ${at.host}")
        }
        throw UpdateTrouble(UpdateTrouble.Why.Busy, "주소를 계속 넘김")
    }

    private fun trusted(at: URI) = "${at.scheme}://${at.authority}" == host || (at.scheme == "https" && at.port == -1 && (at.host == "github.com" || at.host.orEmpty().endsWith(".githubusercontent.com")))

    private fun <T> HttpURLConnection.body(max: Long, read: (java.io.InputStream) -> T): T = try {
        if (contentLengthLong > max) throw UpdateTrouble(UpdateTrouble.Why.Broken, "크기가 다름")
        inputStream.use(read)
    } catch (e: UpdateTrouble) { throw e } catch (e: IOException) { throw UpdateTrouble(UpdateTrouble.Why.Offline, "", e) } finally { disconnect() }

    private fun sha256(file: File): String {
        val hash = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input -> val room = ByteArray(64 * 1024); while (true) { val n = input.read(room); if (n < 0) break; hash.update(room, 0, n) } }
        return hash.digest().hex()
    }

    private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }
}
