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
 * Modified copy of McpToolHandleArgumentsTest from https://github.com/cashapp/misk/pull/4064; see
 * misk-core/misk-mcp/README.md.
 */

@file:OptIn(ExperimentalMiskApi::class, ExperimentalMcpApi::class)

package misk.mcp

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import io.modelcontextprotocol.kotlin.sdk.ExperimentalMcpApi
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import io.modelcontextprotocol.kotlin.sdk.types.buildCallToolRequest
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable
import misk.annotation.ExperimentalMiskApi
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.AWS_INFRA)
internal class McpToolHandleArgumentsTest {
    @Serializable
    data class RequiredInput(val text: String)

    @Serializable
    data class DefaultedInput(val limit: Int = 10)

    @Serializable
    data class StatusOutput(val status: String)

    private class EchoTool : McpTool<RequiredInput>() {
        override val name = "echo"
        override val description = "Echoes required text"

        override suspend fun handle(input: RequiredInput): ToolResult = ToolResult(TextContent(input.text))
    }

    private class PingTool : McpToolEmptyInput() {
        override val name = "ping"
        override val description = "Replies pong"

        override suspend fun handle(): ToolResult = ToolResult(TextContent("pong"))
    }

    private class StatusTool : StructuredMcpToolEmptyInput<StatusOutput>() {
        override val name = "status"
        override val description = "Returns structured status"

        override suspend fun handle(): ToolResult = ToolResult(StatusOutput(status = "ok"))
    }

    private class DefaultedTool : McpTool<DefaultedInput>() {
        override val name = "list_items"
        override val description = "Uses defaulted input properties"

        override suspend fun handle(input: DefaultedInput): ToolResult = ToolResult(TextContent("limit=${input.limit}"))
    }

    @Test
    fun `handler decodes omitted arguments for McpToolEmptyInput`() = runBlocking<Unit> {
        val result = PingTool().handler(buildCallToolRequest { name = "ping" })

        assertThat(result.isError).isNotEqualTo(true)
        assertThat((result.content.single() as TextContent).text).isEqualTo("pong")
    }

    @Test
    fun `handler decodes omitted arguments for StructuredMcpToolEmptyInput`() = runBlocking<Unit> {
        val result = StatusTool().handler(buildCallToolRequest { name = "status" })

        assertThat(result.isError).isNotEqualTo(true)
        assertThat(result.structuredContent?.decode<StatusOutput>()).isEqualTo(StatusOutput(status = "ok"))
    }

    @Test
    fun `handler decodes omitted arguments when input properties have defaults`() = runBlocking<Unit> {
        val result = DefaultedTool().handler(buildCallToolRequest { name = "list_items" })

        assertThat(result.isError).isNotEqualTo(true)
        assertThat((result.content.single() as TextContent).text).isEqualTo("limit=10")
    }

    @Test
    fun `handler returns error result when required arguments are omitted`() = runBlocking<Unit> {
        val result = EchoTool().handler(buildCallToolRequest { name = "echo" })

        assertThat(result.isError).isTrue()
    }
}
