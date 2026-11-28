package com.dextop.browser

import com.dextop.browser.agent.McpProtocol
import com.dextop.browser.mcp.DextopMcpServer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class McpProtocolTest {

    @Test
    fun extractToolCalls_parsesXmlAndFenceFormats() {
        val sample = """
            Let's inspect the directory first:
            <mcp_call>{"tool":"workspace_list_dir","arguments":{"path":"Dextop","maxDepth":2}}</mcp_call>

            And also check tabs:
            ```mcp_call
            {"tool":"browser_list_tabs","arguments":{}}
            ```
        """.trimIndent()

        val calls = McpProtocol.extractToolCalls(sample)
        assertEquals(2, calls.size)
        assertEquals("workspace_list_dir", calls[0].tool)
        assertEquals("Dextop", calls[0].arguments.getString("path"))
        assertEquals("browser_list_tabs", calls[1].tool)
    }

    @Test
    fun parseToolsList_andCallResult_handleJsonAndSsePayloads() {
        val sseBody = """
            event: message
            data: {"jsonrpc":"2.0","id":2,"result":{"tools":[{"name":"workspace_read_file","description":"Read file","inputSchema":{"type":"object","properties":{"path":{"type":"string"},"startLine":{"type":"integer"}},"required":["path"]}}]}}
        """.trimIndent()

        val rpc = McpProtocol.extractJsonRpcObject(sseBody)
        assertNotNull(rpc)
        val tools = McpProtocol.parseToolsList(rpc!!)
        assertEquals(1, tools.size)
        assertEquals("workspace_read_file", tools[0].name)
        assertTrue(tools[0].paramsSummary.contains("path*"))

        val callResp = JSONObject(
            """{"jsonrpc":"2.0","id":3,"result":{"content":[{"type":"text","text":"line 1\nline 2"}],"isError":false}}"""
        )
        val parsedResult = McpProtocol.parseToolCallResult(callResp)
        assertTrue(parsedResult.ok)
        assertEquals("line 1\nline 2", parsedResult.output)
    }

    @Test
    fun isReadOnlyTool_distinguishesSafeReadAndMutatingTools() {
        assertTrue(McpProtocol.isReadOnlyTool("workspace_read_file"))
        assertTrue(McpProtocol.isReadOnlyTool("workspace_search_files"))
        assertFalse(McpProtocol.isReadOnlyTool("workspace_edit_file"))
        assertFalse(McpProtocol.isReadOnlyTool("workspace_run_command"))
    }

    @Test
    fun dextopMcpServer_advertisesWorkspaceAndGeminiWebTools() {
        val defs = DextopMcpServer.toolDefinitions()
        val names = buildSet {
            for (i in 0 until defs.length()) {
                add(defs.getJSONObject(i).getString("name"))
            }
        }
        assertTrue(names.contains("gemini_web_status"))
        assertTrue(names.contains("gemini_web_prompt"))
        assertTrue(names.contains("workspace_read_file"))
        assertTrue(names.contains("workspace_edit_file"))
    }
}
