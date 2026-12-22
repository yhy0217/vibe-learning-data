/*
 * Copyright (C) Square, Inc.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 * Tests for MCP per-tool access control; see misk-core/misk-mcp/README.md.
 */

@file:OptIn(ExperimentalMiskApi::class)

package misk.mcp

import io.modelcontextprotocol.kotlin.sdk.shared.AbstractTransport
import io.modelcontextprotocol.kotlin.sdk.shared.TransportSendOptions
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.JSONRPCError
import io.modelcontextprotocol.kotlin.sdk.types.JSONRPCMessage
import io.modelcontextprotocol.kotlin.sdk.types.JSONRPCResponse
import io.modelcontextprotocol.kotlin.sdk.types.ListToolsResult
import io.modelcontextprotocol.kotlin.sdk.types.McpJson
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import io.prometheus.client.CollectorRegistry
import misk.MiskCaller
import misk.annotation.ExperimentalMiskApi
import misk.mcp.config.McpServerConfig
import misk.mcp.internal.McpToolAuthorizers
import misk.metrics.v2.Metrics
import misk.scope.ActionScoped
import org.assertj.core.api.Assertions.assertThat

private const val TEST_SERVER_NAME = "authorization-test"
private const val TEST_SERVER_VERSION = "1.0.0"

internal fun testServer(
    vararg tools: McpTool<*>,
    factories: List<McpToolAuthorizer.Factory>,
    caller: ActionScoped<MiskCaller?>,
    registry: CollectorRegistry = CollectorRegistry(),
): MiskMcpServer {
    return MiskMcpServer(
        name = TEST_SERVER_NAME,
        version = TEST_SERVER_VERSION,
        config = McpServerConfig(version = TEST_SERVER_VERSION),
        tools = tools.toCollection(LinkedHashSet()),
        resources = setOf(),
        prompts = setOf(),
        mcpMetrics = McpMetrics(Metrics.factory(registry)),
        caller = caller,
        toolAuthorizers = McpToolAuthorizers.create(tools.toList(), factories),
    )
}

internal fun user(vararg capabilities: String): MiskCaller {
    return MiskCaller(user = "alice", capabilities = capabilities.toSet())
}

internal suspend fun MiskMcpServer.listToolNames(): List<String> {
    val response = exchange("""{"jsonrpc": "2.0", "id": 1, "method": "tools/list"}""") as JSONRPCResponse
    return (response.result as ListToolsResult).tools.map { it.name }
}

internal suspend fun MiskMcpServer.callTool(name: String, arguments: String = "{}"): CallToolResult {
    return (exchange(callRequest(name, arguments)) as JSONRPCResponse).result as CallToolResult
}

internal suspend fun MiskMcpServer.callText(name: String, arguments: String = "{}"): String {
    val result = callTool(name, arguments)
    assertThat(result.isError ?: false).describedAs(result.toString()).isFalse()
    return (result.content.single() as TextContent).text
}

internal suspend fun MiskMcpServer.callDenial(name: String, arguments: String = "{}"): String {
    val result = callTool(name, arguments)
    assertThat(result.isError).describedAs(result.toString()).isTrue()
    return (result.content.single() as TextContent).text
}

private fun callRequest(name: String, arguments: String): String {
    return """{"jsonrpc": "2.0", "id": 1, "method": "tools/call", "params": {"name": "$name", "arguments": $arguments}}"""
}

private suspend fun MiskMcpServer.exchange(request: String): JSONRPCMessage {
    val transport = InMemoryTransport()
    val session = createSession(transport)
    try {
        return transport.receive(McpJson.decodeFromString<JSONRPCMessage>(request))
    } finally {
        session.close()
    }
}

private class InMemoryTransport : AbstractTransport() {
    private val responses = mutableListOf<JSONRPCMessage>()

    override suspend fun start() = Unit

    override suspend fun send(message: JSONRPCMessage, options: TransportSendOptions?) {
        responses += message
    }

    override suspend fun close() {
        invokeOnCloseCallback()
    }

    suspend fun receive(request: JSONRPCMessage): JSONRPCMessage {
        _onMessage(request)
        return responses.single { it is JSONRPCResponse || it is JSONRPCError }
    }
}
