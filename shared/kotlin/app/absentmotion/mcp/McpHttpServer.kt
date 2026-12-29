package app.absentmotion.mcp

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** Streamable HTTP transport: one JSON-RPC message per POST to /mcp. Stateless. */
class McpHttpServer(
    private val server: McpServer,
    private val port: Int,
    private val token: () -> String,
    private val bind: String = "0.0.0.0",
    private val onState: (Boolean, String?) -> Unit = { _, _ -> },
) {
    private val running = AtomicBoolean(false)
    private val pool = Executors.newCachedThreadPool { r -> Thread(r, "mcp-http").apply { isDaemon = true } }
    @Volatile private var socket: ServerSocket? = null
    @Volatile var lastError: String? = null
        private set

    fun start() {
        if (!running.compareAndSet(false, true)) return
        try {
            val s = ServerSocket()
            s.reuseAddress = true
            s.bind(InetSocketAddress(InetAddress.getByName(bind), port), 32)
            socket = s
            lastError = null
            pool.execute { acceptLoop(s) }
            onState(true, null)
        } catch (e: Exception) {
            running.set(false)
            lastError = e.message ?: e.javaClass.simpleName
            onState(false, lastError)
        }
    }

    fun stop() {
        running.set(false)
        runCatching { socket?.close() }
        socket = null
        pool.shutdownNow()
        onState(false, null)
    }

    private fun acceptLoop(s: ServerSocket) {
        while (running.get() && !s.isClosed) {
            val client = try { s.accept() } catch (_: Exception) { if (running.get()) continue else break }
            pool.execute { handle(client) }
        }
    }
    private fun handle(client: Socket) {
        try {
            client.soTimeout = 60_000
            val input = client.getInputStream().buffered()
            val output = client.getOutputStream()
            val request = readRequest(input) ?: return reply(output, 400, "Bad Request", "Bad request.", "text/plain")
            val path = request.target.substringBefore('?')
            val method = request.method
            if (method == "OPTIONS") return reply(output, 204, "No Content", "")
            if (path == "/health") return reply(output, 200, "OK", "ok", "text/plain")
            if (path != "/mcp" && path != "/mcp/") return reply(output, 404, "Not Found", "Not found.", "text/plain")
            if (!authorized(request)) return reply(output, 401, "Unauthorized", "Missing or wrong token.", "text/plain", auth = true)
            when (method) {
                "POST" -> if (request.body.size > McpServer.LINE_LIMIT) reply(output, 413, "Payload Too Large", "Too large.", "text/plain") else post(output, request.body.toString(Charsets.UTF_8))
                "DELETE" -> reply(output, 200, "OK", "")
                "GET" -> reply(output, 405, "Method Not Allowed", "Use POST.", "text/plain", extra = "Allow: POST\r\n")
                else -> reply(output, 405, "Method Not Allowed", "Use POST.", "text/plain", extra = "Allow: POST\r\n")
            }
        } catch (e: Exception) {
            runCatching { client.getOutputStream() }.getOrNull()?.let { reply(it, 500, "Internal Server Error", "The request failed.", "text/plain") }
        } finally {
            runCatching { client.close() }
        }
    }

    private fun post(output: OutputStream, text: String) {
        val response = server.handleText(text)
        if (response == null) return reply(output, 202, "Accepted", "")
        val code = response.optJSONObject("error")?.optInt("code") ?: 0
        if (code == -32700 || code == -32600) return reply(output, 400, "Bad Request", response.toString(), "application/json; charset=utf-8")
        reply(output, 200, "OK", response.toString(), "application/json; charset=utf-8")
    }
    private class Request(val method: String, val target: String, val headers: Map<String, String>, val body: ByteArray)

    private fun readRequest(input: InputStream): Request? {
        val first = readLine(input, 8192) ?: return null
        val parts = first.split(' ')
        if (parts.size < 3) return null
        val headers = HashMap<String, String>()
        while (true) {
            val line = readLine(input, 32_768) ?: return null
            if (line.isEmpty()) break
            val at = line.indexOf(':')
            if (at > 0) headers[line.substring(0, at).trim().lowercase()] = line.substring(at + 1).trim()
        }
        val length = headers["content-length"]?.toLongOrNull() ?: -1L
        if (length > McpServer.LINE_LIMIT) return Request(parts[0].uppercase(), parts[1], headers, ByteArray(McpServer.LINE_LIMIT + 1))
        val body = if (headers["transfer-encoding"]?.contains("chunked", true) == true) readChunked(input)
            else if (length > 0) readBytes(input, length.toInt()) else ByteArray(0)
        return Request(parts[0].uppercase(), parts[1], headers, body)
    }

    private fun readLine(input: InputStream, limit: Int): String? {
        val buffer = ByteArrayOutputStream()
        while (true) {
            val b = input.read()
            if (b < 0) return if (buffer.size() == 0) null else buffer.toString(Charsets.UTF_8.name())
            if (b == '\n'.code) return buffer.toString(Charsets.UTF_8.name()).trimEnd('\r')
            if (buffer.size() >= limit) return null
            buffer.write(b)
        }
    }
    private fun readBytes(input: InputStream, count: Int): ByteArray {
        val out = ByteArray(count)
        var done = 0
        while (done < count) {
            val n = input.read(out, done, count - done)
            if (n < 0) break
            done += n
        }
        return if (done == count) out else out.copyOf(done)
    }

    private fun readChunked(input: InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        while (true) {
            val size = readLine(input, 32)?.substringBefore(';')?.trim()?.toIntOrNull(16) ?: break
            if (size <= 0) { readLine(input, 4); break }
            if (out.size() + size > McpServer.LINE_LIMIT) return ByteArray(McpServer.LINE_LIMIT + 1)
            out.write(readBytes(input, size))
            readLine(input, 4)
        }
        return out.toByteArray()
    }

    private fun authorized(request: Request): Boolean {
        val wanted = token()
        if (wanted.isEmpty()) return false
        val header = request.headers["authorization"].orEmpty().trim()
        if (header.startsWith("Bearer ", ignoreCase = true) && header.substring(7).trim() == wanted) return true
        val query = request.target.substringAfter('?', "").split('&').firstOrNull { it.substringBefore('=') == "token" }?.substringAfter('=', "")
        return query != null && runCatching { URLDecoder.decode(query, "UTF-8") }.getOrNull() == wanted
    }
    private fun reply(output: OutputStream, status: Int, reason: String, body: String, type: String = "text/plain; charset=utf-8", auth: Boolean = false, extra: String = "") {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val head = buildString {
            append("HTTP/1.1 ").append(status).append(' ').append(reason).append("\r\n")
            append("Content-Type: ").append(type).append("\r\n")
            append("Content-Length: ").append(bytes.size).append("\r\n")
            append("Connection: close\r\n")
            append("Access-Control-Allow-Origin: *\r\n")
            append("Access-Control-Allow-Headers: Authorization, Content-Type, Mcp-Protocol-Version, Mcp-Session-Id\r\n")
            append("Access-Control-Allow-Methods: POST, GET, DELETE, OPTIONS\r\n")
            if (auth) append("WWW-Authenticate: Bearer\r\n")
            append(extra).append("\r\n")
        }
        synchronized(output) { output.write(head.toByteArray(Charsets.UTF_8)); output.write(bytes); output.flush() }
    }
}
