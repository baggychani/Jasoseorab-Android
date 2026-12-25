package io.github.baggychani.jasoseorab.core

import com.sun.net.httpserver.HttpServer
import java.net.InetAddress
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.util.concurrent.Executors

/** 시험에 쓰는 가짜 GitHub 릴리스. 진짜처럼 파일을 다른 주소로 두 번 넘겨준다. */
class FakeHub : AutoCloseable {
    private val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
    val host get() = "http://127.0.0.1:${server.address.port}"
    val requests = mutableListOf<String>()
    /** 올려 둔 파일. 태그/이름 → 내용 */
    val assets = LinkedHashMap<String, ByteArray>()
    var latest: String? = null
    /** 파일을 이 주소로 넘긴다. */
    var elsewhere: String? = null
    /** 이만큼만 주고 끊는다. */
    var cut: Int? = null

    init {
        server.executor = Executors.newCachedThreadPool { Thread(it).apply { isDaemon = true } }
        server.createContext("/") { x ->
            val path = x.requestURI.path
            synchronized(requests) { requests += "${x.requestMethod} $path" }
            fun go(to: String) { x.responseHeaders.set("Location", to); x.sendResponseHeaders(302, -1); x.close() }
            val base = "/baggychani/Jasoseorab-Android/releases"
            val now = latest
            when {
                path.startsWith("$base/latest/download/") && now != null -> go("$host$base/download/$now/${path.substringAfterLast('/')}")
                path.startsWith("$base/download/") && path.removePrefix("$base/download/") in assets -> go(elsewhere ?: "$host/store/${path.removePrefix("$base/download/")}")
                path.startsWith("/store/") -> {
                    val bytes = assets.getValue(path.removePrefix("/store/"))
                    x.sendResponseHeaders(200, bytes.size.toLong())
                    runCatching { x.responseBody.write(bytes, 0, cut?.coerceAtMost(bytes.size) ?: bytes.size); x.responseBody.flush() }
                    x.close()
                }
                else -> { x.sendResponseHeaders(404, -1); x.close() }
            }
        }
        server.start()
    }

    /** 새 버전을 올린다. sha256을 주면 소식 파일에 그 값을 적는다. */
    fun publish(version: String, code: Int, apk: ByteArray, sha256: String = MessageDigest.getInstance("SHA-256").digest(apk).joinToString("") { "%02x".format(it) }) {
        assets["v$version/Jasoseorab-$version.apk"] = apk
        assets["v$version/update.json"] = """{"app":"Jasoseorab-Android","version":"$version","code":$code,"size":${apk.size},"sha256":"$sha256","items":[{"title":"구름을 더 푹신하게","text":"지어낸 소식이에요."}]}""".toByteArray()
        latest = "v$version"
    }

    override fun close() = server.stop(0)
}
