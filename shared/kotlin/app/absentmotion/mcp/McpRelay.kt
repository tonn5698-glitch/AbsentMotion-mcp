package app.absentmotion.mcp

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean

object McpRelay {
    var running by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var baseUrl by mutableStateOf("")
        private set
    private val stopFlag = AtomicBoolean(false)
    private var thread: Thread? = null
    fun start(base: String, token: String) {
        stop()
        val clean = base.trim().trimEnd('/')
        if (clean.isEmpty() || token.isEmpty()) return
        baseUrl = clean
        error = null
        stopFlag.set(false)
        running = true
        val t = Thread({ loop(clean, token) }, "mcp-relay").apply { isDaemon = true }
        thread = t
        t.start()
    }

    fun stop() {
        stopFlag.set(true)
        thread?.interrupt()
        thread = null
        running = false
    }
    private fun loop(base: String, token: String) {
        while (!stopFlag.get() && !Thread.currentThread().isInterrupted) {
            try {
                val item = poll(base, token)
                if (item != null) {
                    val response = McpHost.handleText(item.body)
                    if (response != null) postResult(base, token, item.id, response.toString())
                }
            } catch (e: InterruptedException) {
                break
            } catch (e: Exception) {
                error = e.message ?: e.javaClass.simpleName
                sleep(3000)
            }
        }
        running = false
    }

    private data class Item(val id: String, val body: String)
    private fun poll(base: String, token: String): Item? {
        val conn = (URL("$base/poll?device=phone&token=$token").openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10_000
            readTimeout = 35_000
            instanceFollowRedirects = true
        }
        try {
            val code = conn.responseCode
            if (code == 204) return null
            if (code != 200) throw IOException("Relay answered $code")
            val text = conn.inputStream.readBytes().toString(Charsets.UTF_8)
            val json = JSONObject(text)
            return Item(json.getString("id"), json.getString("body"))
        } finally {
            conn.disconnect()
        }
    }

    private fun postResult(base: String, token: String, id: String, response: String) {
        val conn = (URL("$base/result?device=phone").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 10_000
            readTimeout = 30_000
            doOutput = true
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
        }
        try {
            conn.outputStream.use { it.write(JSONObject().put("id", id).put("response", response).toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            if (code !in 200..299) throw IOException("Relay result answered $code")
        } finally {
            conn.disconnect()
        }
    }
    private fun sleep(ms: Long) {
        try { Thread.sleep(ms) } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
    }
}
}
