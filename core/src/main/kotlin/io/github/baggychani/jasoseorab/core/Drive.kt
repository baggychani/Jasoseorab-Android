package io.github.baggychani.jasoseorab.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder
import java.security.MessageDigest
import java.time.Instant
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

// 구글 드라이브로 PC와 글을 주고받는다. PC의 자료 폴더는 읽기만 하고, 핸드폰에서 고친 글은 옆의 폴더에 매번 새 파일로 올린다.
// 있는 파일을 고치거나 지우는 요청은 이 앱 어디에도 없다.

/** 드라이브와 글을 주고받지 못한 까닭. 화면은 이것을 보고 무엇을 하면 되는지 알려 준다. */
class DriveTrouble(val why: Why, val detail: String = "", cause: Throwable? = null) : IOException("$why $detail", cause) {
    enum class Why {
        /** 인터넷에 닿지 않는다. */ Offline,
        /** 구글이 잠시 바쁘다. */ Busy,
        /** 구글에 다시 로그인해야 한다. */ Login,
        /** 구글 화면을 그냥 닫았다. */ Closed,
        /** 드라이브를 봐도 된다는 허락을 받지 못했다. */ Permission,
        /** 구글 클라우드에서 Drive API를 켜지 않았다. */ ApiOff,
        /** 구글 클라우드에 등록한 앱 정보가 이 앱과 다르다. */ Setup,
        /** 드라이브가 가득 찼다. */ Full,
        /** 내 드라이브에 PC 자소서랍의 폴더가 없다. */ NoFolder,
        /** 이어 둔 폴더가 아니라 다른 폴더만 있다. */ OtherFolder,
        /** PC가 아직 올리는 중이거나 같은 이름의 파일이 겹쳐 있다. */ Unsettled,
        /** 그 밖의 일 */ Other,
    }
}

/** 구글 드라이브에 말을 거는 창구. 쓰는 곳에서 기다리므로 화면 스레드에서 부르지 않는다. */
class Drive(private val token: String, private val host: String = "https://www.googleapis.com") {
    internal class Item(json: JsonObject) {
        val id = json.text("id")
        val name = json.text("name")
        val isFolder = json.text("mimeType") == FOLDER
        val parent = json.texts("parents").firstOrNull().orEmpty()
        val md5 = json.text("md5Checksum").takeIf(MD5::matches)
        val size = json.text("size").toLongOrNull() ?: 0
        val created = json.text("createdTime")
        val modified = runCatching { Instant.parse(json.text("modifiedTime")).toEpochMilli() }.getOrDefault(0)
    }

    /** 조건에 맞는 것을 하나도 빠뜨리지 않고 모두 찾는다. 다 찾지 못했으면 일부만 돌려주지 않고 그만둔다. */
    internal fun find(query: String): List<Item> {
        val out = mutableListOf<Item>()
        var page = ""
        do {
            val answer = parse(get("/drive/v3/files", "q" to query, "pageSize" to "1000", "pageToken" to page, "spaces" to "drive",
                "fields" to "nextPageToken,incompleteSearch,files(id,name,mimeType,parents,md5Checksum,size,createdTime,modifiedTime)"))
            if ((answer["incompleteSearch"] as? JsonPrimitive)?.content == "true" || answer["files"] !is JsonArray) throw DriveTrouble(DriveTrouble.Why.Busy, "목록을 다 받지 못함")
            answer.objects("files").mapTo(out, ::Item)
            page = answer.text("nextPageToken")
        } while (page.isNotEmpty())
        return out.distinctBy { it.id }
    }

    /** 여러 폴더 속을 한꺼번에 본다. */
    internal fun inside(folders: List<Item>) = folders.chunked(25).flatMap { some -> find("(${some.joinToString(" or ") { "'${it.id}' in parents" }}) and trashed = false") }

    /** 목록에서 본 그대로의 내용만 돌려준다. 그 사이에 바뀌었으면 처음부터 다시 본다. */
    internal fun read(item: Item): ByteArray {
        val bytes = get("/drive/v3/files/${item.id}", "alt" to "media")
        if (md5(bytes) != item.md5) throw DriveTrouble(DriveTrouble.Why.Unsettled, "받는 사이에 바뀜: ${item.name}")
        return bytes
    }

    /** 사진이나 파일을 [to]에 내려받는다. 다 받아 지문까지 맞아야 그 자리에 둔다. */
    fun save(file: PcFile, to: File) {
        val tmp = File(to.absoluteFile.parentFile.apply { mkdirs() }, "${to.name}.${newId()}.tmp")
        try {
            val sum = MessageDigest.getInstance("MD5")
            open("/drive/v3/files/${file.id}?alt=media") { input ->
                tmp.outputStream().use { out -> val part = ByteArray(65536); while (true) { val n = input.read(part); if (n < 0) break; sum.update(part, 0, n); out.write(part, 0, n) } }
            }
            if (sum.digest().joinToString("") { "%02x".format(it) } != file.md5) throw DriveTrouble(DriveTrouble.Why.Unsettled, "받는 사이에 바뀜: ${file.name}")
            if (!tmp.renameTo(to)) throw IOException("파일을 둘 수 없음")
        } finally { tmp.delete() }
    }

    internal fun makeFolder(name: String): Item =
        Item(parse(post("/drive/v3/files?fields=id,name,mimeType,createdTime", "application/json; charset=UTF-8", obj("name" to name, "mimeType" to FOLDER).stringify().toByteArray())))

    /** 새 파일을 올린다. 같은 이름이 있어도 덮어쓰지 않고 하나가 더 생긴다. */
    internal fun add(name: String, folder: Item, text: String) {
        val edge = "jasoseorab-" + newId()
        val body = "--$edge\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n${obj("name" to name, "parents" to listOf(folder.id)).stringify()}\r\n" +
            "--$edge\r\nContent-Type: application/json\r\n\r\n$text\r\n--$edge--\r\n"
        post("/upload/drive/v3/files?uploadType=multipart&fields=id", "multipart/related; boundary=$edge", body.toByteArray())
    }

    /** 이 드라이브의 주인. 어느 계정과 이었는지 핸드폰 화면에 보여 줄 때만 쓴다. */
    fun owner(): String = parse(get("/drive/v3/about", "fields" to "user(emailAddress)")).let { (it["user"] as? JsonObject)?.text("emailAddress").orEmpty() }

    // ---------- 주고받기 ----------
    private fun parse(bytes: ByteArray) = runCatching { parseJson(bytes.toString(Charsets.UTF_8)) as JsonObject }.getOrElse { throw DriveTrouble(DriveTrouble.Why.Busy, "읽을 수 없는 답", it) }

    /** 읽기는 여러 번 해도 달라지는 것이 없으므로 잠시 막히면 다시 해 본다. */
    private fun get(path: String, vararg query: Pair<String, String>): ByteArray {
        val url = path + query.filter { it.second.isNotEmpty() }.joinToString("&", "?") { (k, v) -> k + "=" + URLEncoder.encode(v, "UTF-8") }
        for (wait in longArrayOf(400, 1500)) {
            try { return send(url, null, null) } catch (e: DriveTrouble) { if (e.why != DriveTrouble.Why.Busy && e.why != DriveTrouble.Why.Offline) throw e }
            Thread.sleep(wait)
        }
        return send(url, null, null)
    }

    private fun post(path: String, type: String, body: ByteArray) = send(path, type, body)

    private fun send(path: String, type: String?, body: ByteArray?): ByteArray { var out = ByteArray(0); open(path, type, body) { out = it.readBytes() }; return out }

    private fun open(path: String, type: String? = null, body: ByteArray? = null, take: (InputStream) -> Unit) {
        val link = URI(host + path).toURL().openConnection() as HttpURLConnection
        try {
            link.connectTimeout = 15_000
            link.readTimeout = 30_000
            link.useCaches = false
            link.instanceFollowRedirects = false
            link.setRequestProperty("Authorization", "Bearer $token")
            if (body != null) {
                link.requestMethod = "POST"
                link.doOutput = true
                link.setRequestProperty("Content-Type", type)
                link.setFixedLengthStreamingMode(body.size)
                link.outputStream.use { it.write(body) }
            }
            val code = link.responseCode
            if (code in 200..299) return link.inputStream.use(take)
            throw refused(code, link.errorStream?.use { it.readBytes() }?.toString(Charsets.UTF_8).orEmpty())
        } catch (e: DriveTrouble) { throw e } catch (e: IOException) {
            link.disconnect() // 잘 끝났을 때는 끊지 않는다. 다음 요청이 이어서 쓴다.
            throw DriveTrouble(DriveTrouble.Why.Offline, cause = e)
        }
    }

    private fun refused(code: Int, answer: String): DriveTrouble {
        val error = (runCatching { parseJson(answer) }.getOrNull() as? JsonObject)?.get("error") as? JsonObject
        val reasons = error?.objects("errors").orEmpty().map { it.text("reason") } + error?.objects("details").orEmpty().map { it.text("reason") }
        fun has(vararg names: String) = reasons.any(names::contains)
        val why = when {
            code == 401 -> DriveTrouble.Why.Login
            has("accessNotConfigured", "SERVICE_DISABLED") -> DriveTrouble.Why.ApiOff
            has("rateLimitExceeded", "userRateLimitExceeded", "sharingRateLimitExceeded") || code == 408 || code == 429 || code >= 500 -> DriveTrouble.Why.Busy
            has("storageQuotaExceeded", "teamDriveFileLimitExceeded", "activeItemCreationLimitExceeded", "numChildrenInNonRootLimitExceeded") -> DriveTrouble.Why.Full
            code == 403 -> DriveTrouble.Why.Permission
            code == 404 -> DriveTrouble.Why.Unsettled // 목록을 본 뒤에 옮기거나 지웠다
            else -> DriveTrouble.Why.Other
        }
        return DriveTrouble(why, "$code ${reasons.joinToString()}")
    }

    internal companion object {
        const val FOLDER = "application/vnd.google-apps.folder"
        val MD5 = Regex("[0-9a-f]{32}")
        fun md5(bytes: ByteArray) = MessageDigest.getInstance("MD5").digest(bytes).joinToString("") { "%02x".format(it) }
    }
}

/** PC에서 소재나 스펙에 넣어 둔 사진이나 파일 하나 */
data class PcFile(val name: String, val id: String, val md5: String, val size: Long) {
    val isPhoto get() = PHOTO.containsMatchIn(name)
    companion object {
        // PC판 note-editor.js의 PHOTO와 같다.
        private val PHOTO = Regex("\\.(png|jpe?g|gif|webp|bmp)$", RegexOption.IGNORE_CASE)
        /** 핸드폰에 적어 두는 목록. 열쇠는 mat_<소재 ID>나 spec_<스펙 ID>다. */
        fun write(all: Map<String, List<PcFile>>) = JsonObject(all.mapValues { (_, list) -> json(list.map { obj("name" to it.name, "id" to it.id, "md5" to it.md5, "size" to it.size) }) }).stringify()
        fun read(text: String): Map<String, List<PcFile>> = (parseJson(text) as JsonObject).let { all -> all.keys.associateWith { k -> all.objects(k).map { PcFile(it.text("name"), it.text("id"), it.text("md5"), it.number("size")) } } }
    }
}

/** 드라이브에서 찾은 PC 자소서랍의 자료 폴더. id는 PC판이 폴더 안에 적어 둔 식별 번호다. */
class PcFolder internal constructor(val id: String, val name: String, val changed: Long, internal val items: List<Drive.Item>)

/** 드라이브에 있는 PC의 글을 읽고, 핸드폰에서 고친 글을 올린다. [cache]에는 이미 받은 파일을 두어 바뀐 것만 다시 받는다. */
class PcDrive(private val drive: Drive, private val cache: File) {
    /** 내 드라이브 바로 아래에서 PC의 자료 폴더를 찾는다. 이름만 보지 않고 PC판이 적어 둔 식별 번호까지 확인한다. */
    fun folders(): List<PcFolder> {
        val found = drive.find("'root' in parents and (${NAMES.joinToString(" or ") { "name = '$it'" }}) and mimeType = '${Drive.FOLDER}' and trashed = false")
        if (found.isEmpty()) return emptyList()
        val inside = drive.inside(found).groupBy { it.parent }
        val folders = found.mapNotNull { folder ->
            val items = inside[folder.id].orEmpty()
            val markers = items.filter { it.name in MARKERS && !it.isFolder }
            if (markers.isEmpty()) return@mapNotNull null
            val marker = markers.singleOrNull() ?: throw DriveTrouble(DriveTrouble.Why.Unsettled, "식별 정보가 둘임")
            val json = runCatching { parseJson(fetch(marker).toString(Charsets.UTF_8)) as JsonObject }.getOrElse { if (it is DriveTrouble) throw it; JsonObject(emptyMap()) }
            if (json.text("app") !in APPS || json.number("version") != 1L || json.text("id").isBlank()) throw DriveTrouble(DriveTrouble.Why.Unsettled, "식별 정보를 읽을 수 없음")
            PcFolder(json.text("id"), folder.name, items.maxOf { it.modified }, items)
        }
        if (folders.distinctBy { it.id }.size < folders.size) throw DriveTrouble(DriveTrouble.Why.Unsettled, "같은 폴더가 둘임")
        return folders
    }

    /** 폴더에 든 글을 모두 읽는다. 하나라도 받지 못하면 아무것도 돌려주지 않는다. [seen]에서 달라진 것이 없으면 null이다. */
    fun read(folder: PcFolder, seen: String? = null, progress: (done: Int, all: Int) -> Unit = { _, _ -> }): PcCopy? {
        fun dir(name: String) = folder.items.filter { it.isFolder && it.name == name }.also { if (it.size > 1) throw DriveTrouble(DriveTrouble.Why.Unsettled, "$name 폴더가 둘임") }
        val files = folder.items.filter { !it.isFolder && it.name in LISTS }.map { "data/${it.name}" to it }.toMutableList()
        drive.inside(dir("projects")).filter { !it.isFolder && it.name.endsWith(".json") }.mapTo(files) { "data/projects/${it.name}" to it }
        files.groupBy { it.first }.values.find { it.size > 1 }?.let { throw DriveTrouble(DriveTrouble.Why.Unsettled, "같은 이름이 둘임: ${it[0].first}") }
        val past = drive.inside(dir("history")).filter { it.isFolder }.associateBy { it.id }
        val journals = drive.inside(past.values.toList())
        journals.filter { !it.isFolder && it.name.endsWith(".jsonl") }.mapTo(files) { "data/history/${past.getValue(it.parent).name}/${it.name}" to it }
        val marks = journals.filter { it.isFolder && it.name == "marks" }
        if (marks.distinctBy { it.parent }.size != marks.size) throw DriveTrouble(DriveTrouble.Why.Unsettled, "지난 글의 표시 폴더가 둘임")
        val owners = marks.associate { it.id to past.getValue(it.parent).name }
        val seenMarks = HashSet<String>()
        for (item in drive.inside(marks)) if (!item.isFolder && item.name.endsWith(".json")) {
            val path = "data/history/${owners.getValue(item.parent)}/marks/${item.name}"
            if (!seenMarks.add(path)) throw DriveTrouble(DriveTrouble.Why.Unsettled, "지난 글의 표시 파일이 둘임")
            files += path to item
        }
        val binned = drive.inside(dir("trash")).mapNotNullTo(HashSet()) { BINNED.matchEntire(it.name)?.groupValues?.get(1) }

        val wanted = files.filter { isEntry(it.first) }
        val mark = Drive.md5((wanted.map { (name, item) -> "$name ${item.md5}" }.sorted() + binned.sorted()).joinToString("\n").toByteArray())
        if (mark == seen) return null
        download(wanted.map { it.second }, progress)
        return readCopy(wanted.asSequence().map { (name, item) -> Entry(name, item.size) { fetch(item) } }, binned, mark)
            .also { tidy(folder.items + wanted.map { it.second }) }
    }

    /** 소재와 스펙에 넣어 둔 사진과 파일의 목록. 내용은 볼 때 받는다. */
    fun files(folder: PcFolder): Map<String, List<PcFile>> {
        val owners = drive.inside(folder.items.filter { it.isFolder && it.name == "files" }).filter { it.isFolder && OWNER.matches(it.name) }.associateBy { it.id }
        return drive.inside(owners.values.toList()).filter { !it.isFolder && it.md5 != null && it.name !in SKIP }.sortedBy { it.name }
            .groupBy({ owners.getValue(it.parent).name }) { PcFile(it.name, it.id, it.md5!!, it.size) }
    }

    /** 아직 드라이브에 없는 글만 새 파일로 올린다. 하나를 올릴 때마다 알려, 중간에 끊겨도 어디까지 올렸는지 안다. */
    fun send(notes: List<Note>, sent: (Note) -> Unit) {
        if (notes.isEmpty()) return
        val box = drive.find("'root' in parents and name = '$MAILBOX' and mimeType = '${Drive.FOLDER}' and trashed = false").minByOrNull { it.created } ?: drive.makeFolder(MAILBOX)
        for (some in notes.chunked(20)) {
            // 올렸지만 답을 듣지 못한 글이 있을 수 있어 먼저 있는지 본다.
            val there = drive.find("'${box.id}' in parents and trashed = false and (${some.joinToString(" or ") { "name = '${it.fileName}'" }})").mapTo(HashSet()) { it.name }
            for (note in some) { if (note.fileName !in there) drive.add(note.fileName, box, note.json.stringify(2)); sent(note) }
        }
    }

    // ---------- 받아 둔 파일 ----------
    private fun kept(item: Drive.Item) = File(cache, item.md5 ?: throw DriveTrouble(DriveTrouble.Why.Unsettled, "아직 다 올라오지 않음: ${item.name}"))

    private fun fetch(item: Drive.Item): ByteArray {
        val file = kept(item)
        file.takeIf { it.isFile }?.readBytes()?.let { if (Drive.md5(it) == item.md5) return it }
        val bytes = drive.read(item)
        val tmp = File(cache.apply { mkdirs() }, "${file.name}.${newId()}.tmp")
        try { tmp.writeBytes(bytes); tmp.renameTo(file) } finally { tmp.delete() }
        return bytes
    }

    private fun download(items: List<Drive.Item>, progress: (Int, Int) -> Unit) {
        val missing = items.filterNot { kept(it).isFile }.distinctBy { it.md5 }
        if (missing.isEmpty()) return
        val done = AtomicInteger()
        progress(0, missing.size)
        val pool = Executors.newFixedThreadPool(6)
        try {
            for (job in missing.map { item -> pool.submit(Callable { fetch(item); progress(done.incrementAndGet(), missing.size) }) }) job.get()
        } catch (e: ExecutionException) {
            throw e.cause ?: e
        } finally {
            pool.shutdownNow()
        }
    }

    private fun tidy(used: List<Drive.Item>) {
        val names = used.mapNotNullTo(HashSet()) { it.md5 }
        cache.listFiles().orEmpty().filter { it.name !in names }.forEach(File::delete)
    }

    private companion object {
        // PC판의 sync-storage.js, phone-notes.js와 같아야 한다.
        val NAMES = listOf("Jasoseorab", "자소서데이터")
        val MARKERS = listOf("jasoseorab.storage.json", "jasoseol.storage.json")
        val APPS = listOf("Jasoseorab", "Jasoseol")
        val LISTS = listOf("materials.json", "specs.json")
        val OWNER = Regex("^(mat|spec)_[A-Za-z0-9_-]{1,64}$")
        val SKIP = listOf("desktop.ini", "Thumbs.db", ".DS_Store")
        const val MAILBOX = "Jasoseorab-Phone"
        val BINNED = Regex("^project-([A-Za-z0-9_-]{1,64})-\\d{4}-\\d\\d-\\d\\dT[0-9-]+Z\\.json$")
    }
}
