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

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import io.prometheus.client.CollectorRegistry
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable
import misk.MiskCaller
import misk.annotation.ExperimentalMiskApi
import misk.scope.ActionScoped
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import kotlin.reflect.KFunction
import kotlin.reflect.full.findAnnotation

@TagProductArea(ProductArea.AWS_INFRA)
internal class McpToolAuthorizerTest {
    @Serializable
    data class Input(val target: String)

    /** A service-specific annotation, enforced through the [McpToolAuthorizer] extension point. */
    @Retention(AnnotationRetention.RUNTIME)
    annotation class RequiresAll(vararg val capabilities: String)

    object RequiresAllFactory : McpToolAuthorizer.Factory {
        override fun create(tool: McpTool<*>, handle: KFunction<*>): McpToolAuthorizer? {
            val required = handle.findAnnotation<RequiresAll>()?.capabilities?.toSet() ?: return null
            return object : McpToolAuthorizer {
                override fun authorize(caller: MiskCaller?): McpToolAuthorizer.Decision {
                    return if (caller != null && caller.capabilities.containsAll(required)) {
                        McpToolAuthorizer.Decision.ALLOW
                    } else {
                        McpToolAuthorizer.Decision.DENY
                    }
                }
            }
        }
    }

    private class PublicTool : McpToolEmptyInput() {
        override val name = "public"
        override val description = "public"

        override suspend fun handle() = ToolResult(TextContent("ok"))
    }

    private class AllCapabilitiesTool : McpTool<Input>() {
        override val name = "all"
        override val description = "all"

        @RequiresAll(OPERATOR, AUDIT)
        override suspend fun handle(input: Input) = ToolResult(TextContent(input.target))
    }

    private open class AdminTool : McpToolEmptyInput() {
        override val name = "admin"
        override val description = "admin"

        @RequiresAll(ADMIN)
        override suspend fun handle() = ToolResult(TextContent("ok"))
    }

    private class InheritedAdminTool : AdminTool()

    private class OperatorOverrideTool : AdminTool() {
        @RequiresAll(OPERATOR)
        override suspend fun handle() = ToolResult(TextContent("ok"))
    }

    private class HelperOverloadAdminTool : McpTool<Input>() {
        override val name = "helper"
        override val description = "helper"

        @RequiresAll(ADMIN)
        override suspend fun handle(input: Input) = handle(input.target)

        private fun handle(target: String) = ToolResult(TextContent(if (target.isEmpty()) "empty" else "ok"))
    }

    @Test
    fun `tools are callable only by authorized callers`() = runBlocking<Unit> {
        val tools = arrayOf(PublicTool(), AllCapabilitiesTool())

        assertThat(server(*tools, caller = null).listToolNames()).containsExactly("public", "all")
        assertThat(server(*tools, caller = null).callText("public")).isEqualTo("ok")
        assertThat(server(*tools, caller = user(OPERATOR)).callDenial("all", """{"target": "prod"}"""))
            .isEqualTo(DENIED)
        assertThat(server(*tools, caller = user(OPERATOR, AUDIT)).callText("all", """{"target": "prod"}"""))
            .isEqualTo("prod")
    }

    @Test
    fun `unauthorized calls skip decoding and record a metric`() = runBlocking<Unit> {
        val registry = CollectorRegistry()
        val server = server(AllCapabilitiesTool(), caller = user(OPERATOR), registry = registry)

        assertThat(server.callDenial("all", """{"target": 42}""")).isEqualTo(DENIED)
        assertThat(
            registry.getSampleValue(
                "mcp_tool_handler_latency_count",
                arrayOf("server_name", "server_version", "tool_name", "tool_outcome"),
                arrayOf(server.name, server.version, "all", "Unauthorized"),
            ),
        ).isEqualTo(1.0)
    }

    @Test
    fun `authorizers see the most-derived handle`() = runBlocking<Unit> {
        assertThat(server(InheritedAdminTool(), caller = user(OPERATOR)).callDenial("admin"))
            .isEqualTo("Not authorized to call tool admin")
        assertThat(server(InheritedAdminTool(), caller = user(ADMIN)).callText("admin")).isEqualTo("ok")
        assertThat(server(OperatorOverrideTool(), caller = user(OPERATOR)).callText("admin")).isEqualTo("ok")
    }

    @Test
    fun `authorizers see the handle MCP invokes next to helper overloads`() = runBlocking<Unit> {
        val input = """{"target": "prod"}"""
        assertThat(server(HelperOverloadAdminTool(), caller = user(OPERATOR)).callDenial("helper", input))
            .isEqualTo("Not authorized to call tool helper")
        assertThat(server(HelperOverloadAdminTool(), caller = user(ADMIN)).callText("helper", input)).isEqualTo("ok")
    }

    @Test
    fun `duplicate tool names fail when tools are authorized`() {
        assertThatThrownBy { server(AdminTool(), InheritedAdminTool(), caller = null) }
            .isInstanceOf(IllegalStateException::class.java)
    }

    @Test
    fun `unrestricted servers never resolve the caller`() = runBlocking<Unit> {
        val caller = object : ActionScoped<MiskCaller?> {
            override fun get(): MiskCaller? = error("caller must not be resolved")

            override fun getIfInScope(): MiskCaller? = error("caller must not be resolved")
        }

        assertThat(testServer(PublicTool(), factories = listOf(RequiresAllFactory), caller = caller).callText("public"))
            .isEqualTo("ok")
    }

    private fun server(
        vararg tools: McpTool<*>,
        caller: MiskCaller?,
        registry: CollectorRegistry = CollectorRegistry(),
    ): MiskMcpServer {
        return testServer(
            *tools,
            factories = listOf(RequiresAllFactory),
            caller = ActionScoped.of(caller),
            registry = registry,
        )
    }
}

private const val ADMIN = "admin"
private const val OPERATOR = "operator"
private const val AUDIT = "audit"
private const val DENIED = "Not authorized to call tool all"
