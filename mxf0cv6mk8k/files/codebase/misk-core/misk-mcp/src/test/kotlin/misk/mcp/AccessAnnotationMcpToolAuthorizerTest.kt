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
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable
import misk.MiskCaller
import misk.annotation.ExperimentalMiskApi
import misk.mcp.internal.AccessAnnotationMcpToolAuthorizer
import misk.scope.ActionScoped
import misk.security.authz.AccessAnnotationEntry
import misk.security.authz.Authenticated
import misk.security.authz.Unauthenticated
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.AWS_INFRA)
internal class AccessAnnotationMcpToolAuthorizerTest {
    @Serializable
    data class Input(val target: String)

    @Retention(AnnotationRetention.RUNTIME)
    annotation class OperatorAccess

    @Retention(AnnotationRetention.RUNTIME)
    annotation class UnregisteredAccess

    private class AnyOfTool : McpToolEmptyInput() {
        override val name = "any"
        override val description = "any"

        @Authenticated(capabilities = [ADMIN], services = [DEPLOY_SERVICE])
        override suspend fun handle() = ToolResult(TextContent("ok"))
    }

    private class CustomAccessTool : McpToolEmptyInput() {
        override val name = "custom"
        override val description = "custom"

        @OperatorAccess
        override suspend fun handle() = ToolResult(TextContent("ok"))
    }

    private class AnyServiceTool : McpToolEmptyInput() {
        override val name = "any_service"
        override val description = "any_service"

        @Authenticated(allowAnyService = true)
        override suspend fun handle() = ToolResult(TextContent("ok"))
    }

    private class AnyUserTool : McpToolEmptyInput() {
        override val name = "any_user"
        override val description = "any_user"

        @Authenticated(allowAnyUser = true)
        override suspend fun handle() = ToolResult(TextContent("ok"))
    }

    private open class AdminTool : McpToolEmptyInput() {
        override val name = "admin"
        override val description = "admin"

        @Authenticated(capabilities = [ADMIN])
        override suspend fun handle() = ToolResult(TextContent("ok"))
    }

    private class UnauthenticatedOverrideTool : AdminTool() {
        @Unauthenticated
        override suspend fun handle() = ToolResult(TextContent("ok"))
    }

    @Test
    fun `access annotations follow web action rules`() = runBlocking<Unit> {
        val tools = arrayOf<McpTool<*>>(AnyOfTool(), CustomAccessTool(), AnyServiceTool(), AnyUserTool())

        assertThat(allowedTools(tools, null)).isEmpty()
        assertThat(allowedTools(tools, user(ADMIN))).containsExactly("any", "any_user")
        assertThat(allowedTools(tools, MiskCaller(service = DEPLOY_SERVICE))).containsExactly("any", "any_service")
        assertThat(allowedTools(tools, MiskCaller(service = EXCLUDED_SERVICE))).isEmpty()
        assertThat(allowedTools(tools, user(OPERATOR))).containsExactly("custom", "any_user")
        assertThat(server(*tools, caller = null).callDenial("any")).isEqualTo("Not authorized to call tool any")
    }

    @Test
    fun `Unauthenticated on an override removes the restriction`() = runBlocking<Unit> {
        assertThat(server(UnauthenticatedOverrideTool(), caller = null).callText("admin")).isEqualTo("ok")
    }

    @Test
    fun `startup fails on misplaced or contradictory annotations`() {
        class Contradictory : McpToolEmptyInput() {
            override val name = "a"
            override val description = "a"

            @Unauthenticated
            @Authenticated(capabilities = [ADMIN])
            override suspend fun handle() = ToolResult()
        }

        class AnnotatedHelper : McpToolEmptyInput() {
            override val name = "b"
            override val description = "b"

            override suspend fun handle() = helper()

            @Authenticated(capabilities = [ADMIN])
            fun helper() = ToolResult()
        }

        class AnnotatedHandleHelper : McpTool<Input>() {
            override val name = "d"
            override val description = "d"

            override suspend fun handle(input: Input) = handle()

            @Authenticated(capabilities = [ADMIN])
            private fun handle() = ToolResult()
        }

        class Unregistered : McpToolEmptyInput() {
            override val name = "c"
            override val description = "c"

            @UnregisteredAccess
            override suspend fun handle() = ToolResult()
        }

        class DroppedOverride : AdminTool() {
            override suspend fun handle() = ToolResult()
        }

        for (tool in listOf(Contradictory(), AnnotatedHelper(), AnnotatedHandleHelper(), Unregistered(), DroppedOverride())) {
            assertThatThrownBy { server(tool, caller = null) }
                .describedAs(tool::class.simpleName)
                .isInstanceOf(IllegalStateException::class.java)
        }
    }

    private suspend fun allowedTools(tools: Array<McpTool<*>>, caller: MiskCaller?): List<String> {
        val server = server(*tools, caller = caller)
        return tools.map { it.name }.filter { server.callTool(it).isError != true }
    }

    private fun server(vararg tools: McpTool<*>, caller: MiskCaller?): MiskMcpServer {
        return testServer(
            *tools,
            factories = listOf(
                AccessAnnotationMcpToolAuthorizer.Factory(
                    setOf(AccessAnnotationEntry<OperatorAccess>(capabilities = listOf(OPERATOR))),
                    setOf(EXCLUDED_SERVICE),
                ),
            ),
            caller = ActionScoped.of(caller),
        )
    }
}

private const val ADMIN = "admin"
private const val OPERATOR = "operator"
private const val DEPLOY_SERVICE = "deploy-bot"
private const val EXCLUDED_SERVICE = "web-proxy"
