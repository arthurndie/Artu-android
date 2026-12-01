package com.hfatech.artu.core

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URI
import java.net.URL

class HttpResponse(val status: Int, val body: String, val headers: Map<String, String> = emptyMap()) {
    val ok get() = status in 200..399
    fun json(): Map<String, Any?>? = Json.obj(body)
}

class HttpError(val status: Int, message: String) : IOException(message)

/** How Artu talks to the internet. Tests use a fake one; the app uses HttpURLConnection (plain Java, no library). */
interface Transport {
    fun request(method: String, url: String, headers: Map<String, String> = emptyMap(), body: ByteArray? = null,
        timeoutMs: Int = 60_000): HttpResponse

    /** POST that reads the answer line by line as it arrives (server-sent events). */
    fun stream(url: String, headers: Map<String, String>, body: ByteArray, onLine: (String) -> Boolean,
        timeoutMs: Int = 300_000): Int

    fun get(url: String, headers: Map<String, String> = emptyMap(), timeoutMs: Int = 30_000) =
        request("GET", url, headers, null, timeoutMs)

    fun postJson(url: String, json: Any?, headers: Map<String, String> = emptyMap(), timeoutMs: Int = 120_000) =
        request("POST", url, headers + ("Content-Type" to "application/json"), Json.stringify(json).toByteArray(), timeoutMs)
}

object Net {
    /**
     * Security rule for every address Artu calls on its own: https everywhere; plain http only to this phone or to a
     * private network address (your own Ollama on Wi-Fi). Returns null when allowed, or the reason it is refused.
     */
    fun refuse(url: String, allowLan: Boolean = false): String? {
        val u = try {
            URI(url)
        } catch (e: Exception) {
            return "not a valid address"
        }
        val scheme = u.scheme?.lowercase()
        val host = u.host ?: return "not a valid address"
        if (scheme == "https") return null
        if (scheme == "http" && allowLan && isLocalHost(host)) return null
        return if (scheme == "http") "only https addresses are allowed (plain http only on your own network)" else "only http(s) addresses are allowed"
    }

    fun isLocalHost(host: String): Boolean {
        val h = host.lowercase().trim('[', ']')
        if (h == "localhost" || h.endsWith(".local") || h.endsWith(".lan")) return true
        return try {
            val a = InetAddress.getByName(h)
            a.isLoopbackAddress || a.isSiteLocalAddress || a.isLinkLocalAddress
        } catch (e: Exception) {
            false
        }
    }

    /** True for public http(s) addresses only (web pages Artu reads must not reach the phone's own network). */
    fun isPublic(url: String, resolve: (String) -> List<InetAddress> = { InetAddress.getAllByName(it).toList() }): Boolean {
        val u = try {
            URI(url)
        } catch (e: Exception) {
            return false
        }
        if (u.scheme?.lowercase() !in setOf("http", "https") || u.host.isNullOrBlank()) return false
        return try {
            val addrs = resolve(u.host)
            addrs.isNotEmpty() && addrs.none {
                it.isLoopbackAddress || it.isSiteLocalAddress || it.isLinkLocalAddress || it.isAnyLocalAddress ||
                    it.isMulticastAddress || isUniqueLocalV6(it) || isCgnat(it)
            }
        } catch (e: Exception) {
            false
        }
    }

    private fun isUniqueLocalV6(a: InetAddress): Boolean {
        val b = a.address
        return b.size == 16 && (b[0].toInt() and 0xfe) == 0xfc
    }

    private fun isCgnat(a: InetAddress): Boolean {
        val b = a.address
        return b.size == 4 && (b[0].toInt() and 0xff) == 100 && (b[1].toInt() and 0xc0) == 64
    }
}

/** The real transport: java.net.HttpURLConnection (works the same on Android and on a PC). */
class UrlTransport(private val userAgent: String = "Artu-Android/${Distribution.VERSION}") : Transport {
    private fun open(method: String, url: String, headers: Map<String, String>, timeoutMs: Int): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = method
        c.connectTimeout = minOf(timeoutMs, 20_000)
        c.readTimeout = timeoutMs
        c.instanceFollowRedirects = false
        c.setRequestProperty("User-Agent", userAgent)
        c.setRequestProperty("Accept-Charset", "utf-8")
        for ((k, v) in headers) c.setRequestProperty(k, v)
        return c
    }

    override fun request(method: String, url: String, headers: Map<String, String>, body: ByteArray?, timeoutMs: Int): HttpResponse {
        val c = open(method, url, headers, timeoutMs)
        try {
            if (body != null) {
                c.doOutput = true
                c.setFixedLengthStreamingMode(body.size)
                c.outputStream.use { it.write(body) }
            }
            val status = c.responseCode
            val stream: InputStream? = if (status >= 400) c.errorStream else c.inputStream
            val text = stream?.use { readAll(it, 8_000_000).toString(Charsets.UTF_8) } ?: ""
            val hs = LinkedHashMap<String, String>()
            for ((k, v) in c.headerFields) if (k != null && v != null && v.isNotEmpty()) hs[k.lowercase()] = v.first()
            return HttpResponse(status, text, hs)
        } finally {
            c.disconnect()
        }
    }

    override fun stream(url: String, headers: Map<String, String>, body: ByteArray, onLine: (String) -> Boolean, timeoutMs: Int): Int {
        val c = open("POST", url, headers + ("Content-Type" to "application/json") + ("Accept" to "text/event-stream"), timeoutMs)
        try {
            c.doOutput = true
            c.setFixedLengthStreamingMode(body.size)
            c.outputStream.use { it.write(body) }
            val status = c.responseCode
            if (status >= 400) {
                val err = c.errorStream?.use { readAll(it, 100_000).toString(Charsets.UTF_8) } ?: ""
                throw HttpError(status, "HTTP $status: ${err.take(300)}")
            }
            c.inputStream.bufferedReader(Charsets.UTF_8).use { r ->
                while (true) {
                    val line = r.readLine() ?: break
                    if (!onLine(line)) break
                }
            }
            return status
        } finally {
            c.disconnect()
        }
    }

    companion object {
        fun readAll(input: InputStream, limit: Int): ByteArray {
            val out = ByteArrayOutputStream()
            val buf = ByteArray(16384)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
                if (out.size() > limit) break
            }
            return out.toByteArray()
        }
    }
}
