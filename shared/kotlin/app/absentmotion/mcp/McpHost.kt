package app.absentmotion.mcp

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.absentmotion.library.lanHosts
import app.absentmotion.platform.Context
import org.json.JSONObject
import java.io.File

const val McpDefaultPort = 47822

object McpHost {
    var listening by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var port by mutableIntStateOf(McpDefaultPort)
        private set
    var token by mutableStateOf("")
        private set
    private var projects: McpProjects? = null
    private var http: McpHttpServer? = null
    private var server: McpServer? = null
    fun start(context: Context, data: File, listenPort: Int, listenToken: String, enabled: () -> Boolean, version: String): Boolean {
        stop()
        port = listenPort
        token = listenToken
        error = null
        val p = McpProjects(context, data)
        projects = p
        val s = McpServer(McpTools(p).all, enabled, version)
        server = s
        val h = McpHttpServer(s, listenPort, { listenToken }, onState = { ok, err -> listening = ok; error = err })
        http = h
        h.start()
        if (!h.lastError.isNullOrEmpty()) error = h.lastError
        return h.lastError == null
    }

    fun stop() {
        http?.stop()
        http = null
        server = null
        listening = false
        error = null
        projects?.finish()
        projects = null
    }

    fun handleText(text: String): JSONObject? = server?.handleText(text)

    fun relayUrl(base: String): String = base.trim().trimEnd('/') + "/mcp?device=phone&token=$token"

    fun urls(context: Context): List<String> {
        val hosts = lanHosts()
        return (if (hosts.isEmpty()) listOf("127.0.0.1") else hosts).map { "http://$it:$port/mcp?token=$token" }
    }
    fun jsonSetup(url: String): String = JSONObject().put("mcpServers",
        JSONObject().put("absentmotion", JSONObject().put("url", url))).toString(2)

    fun codexSetup(url: String): String = "[mcp_servers.absentmotion]\nurl = \"$url\"\n"

    fun opencodeSetup(url: String): String = JSONObject().put("mcp",
        JSONObject().put("absentmotion", JSONObject().put("type", "remote").put("url", url).put("enabled", true))).toString(2)
}
