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
 * Modified copy of misk-mcp 2026.05.30.235949-9f75c59; see misk-core/misk-mcp/README.md.
 */

package misk.mcp

import com.google.inject.Provider
import io.modelcontextprotocol.kotlin.sdk.server.ClientConnection
import io.modelcontextprotocol.kotlin.sdk.server.Server
import io.modelcontextprotocol.kotlin.sdk.server.ServerOptions
import io.modelcontextprotocol.kotlin.sdk.types.CallToolRequest
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.Implementation
import io.modelcontextprotocol.kotlin.sdk.types.ServerCapabilities
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import io.modelcontextprotocol.kotlin.sdk.types.Tool
import io.modelcontextprotocol.kotlin.sdk.types.ToolAnnotations
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext
import misk.MiskCaller
import misk.annotation.ExperimentalMiskApi
import misk.logging.getLogger
import misk.mcp.config.McpServerConfig
import misk.mcp.config.asIcon
import misk.mcp.config.asPrompts
import misk.mcp.config.asResources
import misk.mcp.config.asTools
import misk.mcp.internal.McpClientConnection
import misk.mcp.internal.McpSessionCaller
import misk.mcp.internal.McpToolAuthorizers
import misk.mcp.internal.build
import misk.scope.ActionScoped
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.time.TimeSource

@ExperimentalMiskApi
class MiskMcpServer
internal constructor(
    val name: String,
    val version: String,
    val config: McpServerConfig,
    tools: Set<McpTool<*>>,
    resources: Set<McpResource>,
    prompts: Set<McpPrompt>,
    instructionsProvider: Provider<String>? = null,
    private val mcpMetrics: McpMetrics,
    private val caller: ActionScoped<MiskCaller?>,
    private val toolAuthorizers: McpToolAuthorizers = McpToolAuthorizers.NONE,
) :
    Server(
        Implementation(
            name = name,
            version = version,
            icons = config.icons.map { it.asIcon() }.ifEmpty { null },
        ),
        ServerOptions(
            capabilities =
            ServerCapabilities(
                experimental = null,
                completions = null,
                logging = null,
                prompts = if (prompts.isNotEmpty()) config.prompts.asPrompts() else null,
                resources = if (resources.isNotEmpty()) config.resources.asResources() else null,
                tools = if (tools.isNotEmpty()) config.tools.asTools() else null,
            ),
            enforceStrictCapabilities = config.enforce_strict_capabilities,
        ),
        instructionsProvider = instructionsProvider?.let { { it.get() } },
    ) {

    init {
        for (prompt in prompts) {
            addPrompt(
                name = prompt.name,
                description = prompt.description,
                arguments = prompt.arguments,
                promptProvider = { request ->
                    withContext(McpClientConnection(this)) { prompt.handler(request) }
                },
            )
        }

        for (resource in resources) {
            addResource(
                uri = resource.uri,
                name = resource.name,
                description = resource.description,
                mimeType = resource.mimeType,
                readHandler = { request ->
                    withContext(McpClientConnection(this)) { resource.handler(request) }
                },
            )
        }

        for (tool in tools) {
            addTool(
                tool =
                Tool.build(tool.name, tool.inputSchema) {
                    description = tool.description
                    tool.outputSchema?.let { outputSchema = it }
                    annotations =
                        ToolAnnotations.build {
                            title = tool.title
                            readOnlyHint = tool.readOnlyHint
                            destructiveHint = tool.destructiveHint
                            idempotentHint = tool.idempotentHint
                            openWorldHint = tool.openWorldHint
                        }
                    tool.meta?.let { meta = it }
                },
                handler = metricReportingHandler(tool.name, toolAuthorizers.forTool(tool.name), tool::handler),
            )
        }
    }

    internal fun sessionCallerContext(): CoroutineContext =
        if (toolAuthorizers.hasRestrictedTools) McpSessionCaller(caller.getIfInScope()) else EmptyCoroutineContext

    private suspend fun currentCaller(): MiskCaller? {
        val sessionCaller = currentCoroutineContext()[McpSessionCaller] ?: return caller.getIfInScope()
        return sessionCaller.caller
    }

    private fun metricReportingHandler(
        toolName: String,
        authorizers: List<McpToolAuthorizer>,
        handler: suspend (CallToolRequest) -> CallToolResult,
    ): suspend ClientConnection.(CallToolRequest) -> CallToolResult {
        return { request ->
            val mark = TimeSource.Monotonic.markNow()
            var outcome = McpMetrics.ToolCallOutcome.Success

            try {
                val caller = if (authorizers.isEmpty()) null else currentCaller()
                if (authorizers.any { it.authorize(caller) != McpToolAuthorizer.Decision.ALLOW }) {
                    logger.warn { "${caller ?: "Unauthenticated caller"} is not allowed to call MCP tool '$toolName'" }
                    outcome = McpMetrics.ToolCallOutcome.Unauthorized
                    CallToolResult(content = listOf(TextContent("Not authorized to call tool $toolName")), isError = true)
                } else {
                    val result = withContext(McpClientConnection(this)) { handler(request) }
                    if (result.isError == true) {
                        outcome = McpMetrics.ToolCallOutcome.Error
                    }
                    result
                }
            } catch (ex: Exception) {
                outcome = McpMetrics.ToolCallOutcome.Exception
                throw ex
            } finally {
                val duration = mark.elapsedNow()
                mcpMetrics.mcpToolHandlerLatency(duration, name, version, toolName, outcome)
            }
        }
    }
}

@OptIn(ExperimentalMiskApi::class)
private val logger = getLogger<MiskMcpServer>()
