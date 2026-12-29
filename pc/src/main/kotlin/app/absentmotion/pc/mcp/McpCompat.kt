package app.absentmotion.pc.mcp

import java.io.File
import java.util.Properties

typealias McpServer = app.absentmotion.mcp.McpServer
typealias Tool = app.absentmotion.mcp.Tool
typealias Call = app.absentmotion.mcp.Call
typealias ToolError = app.absentmotion.mcp.ToolError
typealias McpTools = app.absentmotion.mcp.McpTools
typealias McpProjects = app.absentmotion.mcp.McpProjects

object McpLocks {
    fun hold(id: String?, data: File = android.content.Desk.dataDir) = app.absentmotion.mcp.McpLocks.hold(id, data)
    fun openElsewhere(id: String, data: File = android.content.Desk.dataDir): Boolean = app.absentmotion.mcp.McpLocks.openElsewhere(id, data)
}

object McpSwitch {
    const val KEY = "mcpEnabled"

    fun enabled(data: File = android.content.Desk.dataDir): Boolean = runCatching {
        Properties().also { p -> data.resolve("prefs/settings.properties").inputStream().use(p::load) }.getProperty(KEY) == "true"
    }.getOrDefault(false)
}
