package com.dextop.browser.agent

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

enum class AgentAutoRunMode(val label: String) {
    ASK_EVERY("Ask before every tool"),
    SAFE_READ("Auto-run safe read tools"),
    FULL_AUTO("Full auto-run (agent loop)")
}

data class McpToolInfo(
    val name: String,
    val description: String,
    val paramsSummary: String = ""
)

data class McpCallRequest(
    val tool: String,
    val arguments: JSONObject
)

data class McpCallResponse(
    val ok: Boolean,
    val output: String
)

/**
 * Pure Kotlin MCP JSON-RPC 2.0 codec + Gemini Web <mcp_call> protocol helpers.
 */
object McpProtocol {

    private val TAG_OPEN_REGEX =
        Regex("(?:<|&lt;)(?:mcp_call|tool_call)(?:>|&gt;)\\s*", RegexOption.IGNORE_CASE)
    private val FENCE_OPEN_REGEX =
        Regex("```(?:mcp_call|tool_call|mcp)\\s*\\r?\\n", RegexOption.IGNORE_CASE)

    private val READ_ONLY_TOOL_NAMES = setOf(
        "workspace_list_dir",
        "workspace_read_file",
        "workspace_search_files",
        "browser_list_tabs",
        "browser_get_page_snapshot",
        "browser_adshield_status",
        "browser_extensions_list",
        "gemini_web_status",
        "gemini_web_poll",
        "var_inspect",
        "phone_device_info",
        "phone_screen_tree",
        "phone_shizuku_ui_dump",
        "phone_shizuku_logcat",
        "phone_toast"
    )

    fun isReadOnlyTool(toolName: String, arguments: JSONObject? = null): Boolean {
        val norm = toolName.trim().lowercase(Locale.ROOT)
        if (norm in READ_ONLY_TOOL_NAMES) return true
        if (norm == "phone_clipboard") {
            return arguments?.optString("mode")?.equals("get", ignoreCase = true) == true
        }
        return false
    }

    fun buildInitializeRequest(id: Int = 1): JSONObject = JSONObject().apply {
        put("jsonrpc", "2.0")
        put("id", id)
        put("method", "initialize")
        put(
            "params",
            JSONObject()
                .put("protocolVersion", "2024-11-05")
                .put("capabilities", JSONObject())
                .put(
                    "clientInfo",
                    JSONObject()
                        .put("name", "DextopGeminiBridge")
                        .put("version", "1.0.4")
                )
        )
    }

    fun buildInitializedNotification(): JSONObject = JSONObject().apply {
        put("jsonrpc", "2.0")
        put("method", "notifications/initialized")
    }

    fun buildToolsListRequest(id: Int = 2): JSONObject = JSONObject().apply {
        put("jsonrpc", "2.0")
        put("id", id)
        put("method", "tools/list")
        put("params", JSONObject())
    }

    fun buildToolsCallRequest(
        id: Int,
        toolName: String,
        arguments: JSONObject
    ): JSONObject = JSONObject().apply {
        put("jsonrpc", "2.0")
        put("id", id)
        put(
            "params",
            JSONObject()
                .put("name", toolName)
                .put("arguments", arguments)
        )
        put("method", "tools/call")
    }

    fun extractJsonRpcObject(rawBody: String): JSONObject? {
        val trimmed = rawBody.trim()
        if (trimmed.isEmpty()) return null
        if (trimmed.startsWith("{")) {
            return runCatching { JSONObject(trimmed) }.getOrNull()
        }
        // Handle MCP Streamable HTTP text/event-stream payloads (`data: {...}`)
        val lines = trimmed.lineSequence()
        var lastParsed: JSONObject? = null
        for (line in lines) {
            val clean = line.trim()
            if (clean.startsWith("data:")) {
                val jsonPart = clean.removePrefix("data:").trim()
                if (jsonPart.startsWith("{")) {
                    val obj = runCatching { JSONObject(jsonPart) }.getOrNull()
                    if (obj != null) lastParsed = obj
                }
            }
        }
        return lastParsed
    }

    fun parseToolsList(rpcResponse: JSONObject): List<McpToolInfo> {
        val result = rpcResponse.optJSONObject("result") ?: return emptyList()
        val tools = result.optJSONArray("tools") ?: return emptyList()
        return buildList(tools.length()) {
            for (i in 0 until tools.length()) {
                val t = tools.optJSONObject(i) ?: continue
                val name = t.optString("name").trim()
                if (name.isEmpty()) continue
                val desc = t.optString("description", "").trim()
                val props = t.optJSONObject("inputSchema")?.optJSONObject("properties")
                val requiredSet = buildSet {
                    val req = t.optJSONObject("inputSchema")?.optJSONArray("required")
                    if (req != null) {
                        for (j in 0 until req.length()) add(req.optString(j))
                    }
                }
                val summary = if (props != null && props.length() > 0) {
                    props.keys().asSequence().joinToString(", ") { k ->
                        if (requiredSet.contains(k)) "$k*" else k
                    }
                } else {
                    ""
                }
                add(McpToolInfo(name = name, description = desc, paramsSummary = summary))
            }
        }
    }

    fun parseToolCallResult(rpcResponse: JSONObject): McpCallResponse {
        rpcResponse.optJSONObject("error")?.let { err ->
            val msg = err.optString("message", "Unknown MCP error")
            return McpCallResponse(ok = false, output = msg)
        }
        val result = rpcResponse.optJSONObject("result")
            ?: return McpCallResponse(ok = false, output = "Empty MCP result")
        val isError = result.optBoolean("isError", false)
        val contentArr = result.optJSONArray("content")
        val text = if (contentArr != null && contentArr.length() > 0) {
            buildString {
                for (i in 0 until contentArr.length()) {
                    val item = contentArr.optJSONObject(i) ?: continue
                    val part = item.optString("text", "")
                    if (part.isNotEmpty()) {
                        if (isNotEmpty()) append('\n')
                        append(part)
                    }
                }
            }.ifBlank { result.toString() }
        } else {
            result.toString()
        }
        return McpCallResponse(ok = !isError, output = text)
    }

    /**
     * Linear-time balanced-brace JSON extractor so nested `{}` in edited code never triggers ReDoS or truncation.
     */
    private fun extractBalancedJsonObject(text: String, startIndex: Int): String? {
        if (startIndex >= text.length || text[startIndex] != '{') return null
        var depth = 0
        var inString = false
        var escaped = false
        for (i in startIndex until text.length) {
            val ch = text[i]
            if (escaped) {
                escaped = false
                continue
            }
            if (inString) {
                if (ch == '\\') escaped = true
                else if (ch == '"') inString = false
                continue
            }
            when (ch) {
                '"' -> inString = true
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) {
                        return text.substring(startIndex, i + 1)
                    }
                }
            }
        }
        return null
    }

    fun extractToolCalls(responseText: String): List<McpCallRequest> {
        if (responseText.isBlank()) return emptyList()
        val found = mutableListOf<McpCallRequest>()
        val usedSpans = mutableListOf<IntRange>()

        fun collect(regex: Regex) {
            for (match in regex.findAll(responseText)) {
                val jsonStart = match.range.last + 1
                if (jsonStart >= responseText.length || responseText[jsonStart] != '{') continue
                if (usedSpans.any { jsonStart in it }) continue
                val jsonStr = extractBalancedJsonObject(responseText, jsonStart) ?: continue
                val obj = runCatching { JSONObject(jsonStr) }.getOrNull() ?: continue
                val tool = obj.optString("tool").ifBlank { obj.optString("name") }.trim()
                if (tool.isEmpty()) continue
                val args = obj.optJSONObject("arguments") ?: obj.optJSONObject("args") ?: JSONObject()
                found.add(McpCallRequest(tool = tool, arguments = args))
                usedSpans.add(jsonStart until (jsonStart + jsonStr.length))
            }
        }

        collect(TAG_OPEN_REGEX)
        collect(FENCE_OPEN_REGEX)
        return found
    }

    fun buildAgentSystemPrompt(
        workspaceRoot: String,
        builtInTools: List<McpToolInfo>,
        externalTools: List<McpToolInfo>
    ): String {
        val allTools = builtInTools + externalTools
        val toolLines = if (allTools.isEmpty()) {
            "- (No tools connected yet — configure MCP or Built-In Workspace Tools in Dextop -> Gemini Agent)"
        } else {
            allTools.joinToString("\n") { t ->
                val argsText = if (t.paramsSummary.isNotBlank()) "(${t.paramsSummary})" else "()"
                val shortDesc = t.description.take(120)
                "- ${t.name}$argsText: $shortDesc"
            }
        }
        return """
            <dextop_agent_system>
            You are operating in **Agentic Coding Mode** inside Dextop Browser.
            Workspace root: $workspaceRoot

            Available tools:
            $toolLines

            Protocol:
            1. Think concisely, then invoke a tool by outputting ONLY valid JSON inside:
            <mcp_call>{"tool":"TOOL_NAME","arguments":{...}}</mcp_call>
            2. You may batch multiple read-only inspection calls (e.g. `workspace_read_file`, `workspace_list_dir`, `workspace_search_files`, `browser_get_page_snapshot`) in a single response; for edits or shell commands, emit ONE <mcp_call>, wait for <mcp_result>, and verify step-by-step.
            3. Prefer targeted `workspace_read_file` (with startLine/endLine) and `workspace_edit_file` over overwriting whole files. If `phone_shizuku_exec` is present, you can also run shell/build commands via Shizuku.
            </dextop_agent_system>
        """.trimIndent()
    }
}
