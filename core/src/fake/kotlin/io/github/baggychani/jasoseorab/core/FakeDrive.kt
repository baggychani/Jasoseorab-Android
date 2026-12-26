package io.github.baggychani.jasoseorab.core

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.security.MessageDigest
import java.time.Instant
import java.util.concurrent.Executors

/** 시험에 쓰는 가짜 구글 드라이브. 이 컴퓨터 안에서만 열리고, 앱이 쓰는 주소만 흉내 낸다. 글은 모두 지어낸 것이다. */
class FakeDrive : AutoCloseable {
    class File(val id: String, var name: String, val folder: Boolean, var parent: String, var bytes: ByteArray = ByteArray(0), val byApp: Boolean = false) {
        var trashed = false
        val created: Instant = Instant.ofEpochSecond(1_700_000_000L + id.filter(Char::isDigit).toLong())
        val text get() = bytes.toString(Charsets.UTF_8)
    }

    private val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
    private var count = 0
    val files = LinkedHashMap<String, File>()
    val requests = mutableListOf<String>()
    var token = "가짜 열쇠".hashCode().toString()
    /** 다음 요청에 이 답을 한다. 코드와 까닭. 끝낼 때까지 거듭한다. */
    @Volatile var refuse: ((method: String, path: String) -> Pair<Int, String>?)? = null
    /** 파일을 받는 바로 그 순간에 할 일 */
    @Volatile var onRead: ((File) -> Unit)? = null
    val host get() = "http://127.0.0.1:${server.address.port}"

    init {
        server.executor = Executors.newCachedThreadPool { Thread(it).apply { isDaemon = true } }
        server.createContext("/") { runCatching { answer(it) }.onFailure { e -> it.reply(599, "시험 드라이브 고장: ${e.stackTraceToString()}".toByteArray()) } }
        server.start()
    }

    override fun close() = server.stop(0)

    // ---------- PC와 사람이 하는 일 ----------
    fun put(path: String, text: String) = put(path, text.toByteArray())
    @Synchronized fun put(path: String, bytes: ByteArray): File {
        val parts = path.split('/')
        var at = "root"
        for (name in parts.dropLast(1)) at = (child(at, name) ?: add(File("d${++count}", name, true, at))).id
        return child(at, parts.last())?.also { it.bytes = bytes } ?: add(File("f${++count}", parts.last(), false, at, bytes))
    }
    @Synchronized fun at(path: String): File? = path.split('/').fold<String, File?>(null) { at, name -> child(at?.id ?: if (path.startsWith(name)) "root" else return null, name) ?: return null }
    @Synchronized fun remove(path: String) { at(path)?.let { files.remove(it.id) } }
    @Synchronized fun within(path: String): List<File> = at(path)?.let { d -> files.values.filter { it.parent == d.id && !it.trashed } }.orEmpty()
    @Synchronized fun add(file: File) = file.also { files[it.id] = it }
    fun twin(path: String, text: String) = at(path)!!.let { add(File("f${++count}", it.name, false, it.parent, text.toByteArray())) }
    private fun child(parent: String, name: String) = files.values.find { it.parent == parent && it.name == name && !it.trashed }

    // ---------- 드라이브가 하는 일 ----------
    private fun HttpExchange.reply(code: Int, body: ByteArray) { sendResponseHeaders(code, if (body.isEmpty()) -1 else body.size.toLong()); responseBody.use { it.write(body) } }
    private fun HttpExchange.reply(json: JsonObject) = reply(200, json.stringify().toByteArray())
    private fun File.json() = made("id" to id, "name" to name, "mimeType" to if (folder) "application/vnd.google-apps.folder" else "application/json", "parents" to listOf(parent), "createdTime" to created.toString(),
        "modifiedTime" to created.toString(), "size" to if (folder) null else "${bytes.size}", "md5Checksum" to if (folder) null else MessageDigest.getInstance("MD5").digest(bytes).joinToString("") { "%02x".format(it) })

    private fun answer(x: HttpExchange) {
        val body = x.requestBody.readBytes()
        val path = x.requestURI.path
        synchronized(requests) { requests += "${x.requestMethod} $path" }
        refuse?.invoke(x.requestMethod, path)?.let { (code, why) -> return x.reply(code, made("error" to made("code" to code, "errors" to listOf(made("reason" to why)))).stringify().toByteArray()) }
        if (x.requestHeaders.getFirst("Authorization") != "Bearer $token") return x.reply(401, "{}".toByteArray())
        val query = x.requestURI.rawQuery.orEmpty().split('&').filter { '=' in it }.associate { it.substringBefore('=') to URLDecoder.decode(it.substringAfter('='), "UTF-8") }
        when {
            x.requestMethod == "GET" && path == "/drive/v3/files" -> synchronized(this) {
                val test = Query(query.getValue("q")).read()
                // 한 번에 조금씩만 돌려줘서, 여러 장을 끝까지 넘겨 보는지도 시험한다.
                val found = files.values.filter(test); val from = query["pageToken"]?.toInt() ?: 0
                x.reply(made("files" to found.drop(from).take(PAGE).map { it.json() }, "incompleteSearch" to false).let { if (found.size > from + PAGE) JsonObject(it + ("nextPageToken" to JsonPrimitive("${from + PAGE}"))) else it })
            }
            x.requestMethod == "GET" && path == "/drive/v3/about" -> x.reply(made("user" to made("emailAddress" to "kongi@example.com")))
            x.requestMethod == "GET" && query["alt"] == "media" -> {
                val file = synchronized(this) { files[path.substringAfterLast('/')] } ?: return x.reply(404, "{}".toByteArray())
                onRead?.invoke(file)
                x.reply(200, file.bytes)
            }
            x.requestMethod == "POST" && path == "/drive/v3/files" -> make(parseJson(body.toString(Charsets.UTF_8)) as JsonObject, ByteArray(0)).let { x.reply(it.json()) }
            x.requestMethod == "POST" && path == "/upload/drive/v3/files" -> {
                val type = x.requestHeaders.getFirst("Content-Type")
                check(query["uploadType"] == "multipart" && type.startsWith("multipart/related; boundary="))
                val parts = body.toString(Charsets.UTF_8).split("--" + type.substringAfter("boundary=")).map { it.removePrefix("\r\n").removeSuffix("\r\n") }
                check(parts.size == 4 && parts[0].isEmpty() && parts[3] == "--") { "여러 부분으로 나뉘지 않음" }
                x.reply(make(parseJson(parts[1].substringAfter("\r\n\r\n")) as JsonObject, parts[2].substringAfter("\r\n\r\n").toByteArray()).json())
            }
            else -> x.reply(405, "{}".toByteArray()) // 고치거나 지우는 요청은 앱이 하면 안 된다.
        }
    }

    /** 앱은 자기가 만든 폴더에만 넣을 수 있다(drive.file). */
    @Synchronized private fun make(json: JsonObject, bytes: ByteArray): File {
        val parent = (json["parents"] as? JsonArray)?.firstOrNull()?.let { (it as JsonPrimitive).content } ?: "root"
        check(parent == "root" || files[parent]?.byApp == true) { "앱이 만들지 않은 폴더에 넣으려고 함" }
        return add(File("f${++count}", json.word("name"), json.word("mimeType").endsWith("folder"), parent, bytes, byApp = true))
    }

    /** 앱이 쓰는 만큼의 검색 말만 안다. 모르는 말이 나오면 시험이 멈춘다. */
    private class Query(text: String) {
        private val words = Regex("\\(|\\)|=|'(?:[^'\\\\]|\\\\.)*'|\\w+").findAll(text).map { it.value }.toList().also { check(it.joinToString("") == text.replace(" ", "")) { text } }
        private var i = 0
        private fun next() = words[i++]
        private fun quoted() = next().also { check(it.startsWith("'")) }.trim('\'')
        fun read(): (File) -> Boolean = both().also { check(i == words.size) }
        private fun both(): (File) -> Boolean { var a = one(); val how = words.getOrNull(i); while (words.getOrNull(i) in listOf("and", "or")) { check(next() == how) { "괄호 없이 and와 or를 섞음" }; val x = a; val y = one(); a = if (how == "and") { f -> x(f) && y(f) } else { f -> x(f) || y(f) } }; return a }
        private fun one(): (File) -> Boolean {
            if (words[i] == "(") { next(); return both().also { check(next() == ")") } }
            if (words[i].startsWith("'")) { val id = quoted(); check(next() == "in" && next() == "parents"); return { it.parent == id } }
            val key = next(); check(next() == "=")
            return when (key) {
                "name" -> quoted().let { v -> { it.name == v } }
                "mimeType" -> quoted().let { v -> check(v.endsWith("folder")); { it.folder } }
                "trashed" -> next().let { v -> { f -> f.trashed == (v == "true") } }
                else -> error("모르는 말: $key")
            }
        }
    }

    private companion object { const val PAGE = 7 }
}

// 화면 시험에서는 core의 안쪽 도구가 보이지 않아 필요한 만큼만 따로 둔다.
private fun value(v: Any?): JsonElement = when (v) { null -> JsonNull; is JsonElement -> v; is Number -> JsonPrimitive(v); is Boolean -> JsonPrimitive(v); is List<*> -> JsonArray(v.map(::value)); else -> JsonPrimitive("$v") }
private fun made(vararg pairs: Pair<String, Any?>) = JsonObject(pairs.associate { (k, v) -> k to value(v) })
private fun JsonObject.word(key: String) = (this[key] as? JsonPrimitive)?.content.orEmpty()

/** 폴더 하나를 통째로 드라이브에 올려 둔 모습으로 만든다. */
fun FakeDrive.upload(dir: java.io.File, to: String, pick: (String) -> Boolean = { true }) {
    val here = dir.walk().filter { it.isFile && !it.name.endsWith(".tmp") }.associateBy { it.relativeTo(dir).invariantSeparatorsPath }
    for ((path, file) in here) if (pick(path)) put("$to/$path", file.readBytes())
    // PC에서 휴지통으로 옮기거나 꺼낸 글은 있던 자리에서 사라진다.
    for (sub in listOf("projects", "trash")) for (old in within("$to/$sub")) "$sub/${old.name}".let { if (!old.folder && it !in here && pick(it)) remove("$to/$it") }
}
