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
 * Modified copy of McpToolTitleTest from https://github.com/cashapp/misk/pull/4063; see misk-core/misk-mcp/README.md.
 */

@file:OptIn(ExperimentalMiskApi::class)

package misk.mcp

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import kotlinx.serialization.Serializable
import misk.annotation.ExperimentalMiskApi
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.AWS_INFRA)
internal class McpToolTitleTest {
    @Serializable
    data class RequiredInput(val text: String)

    @Serializable
    data class StatusOutput(val status: String)

    private class EchoTool : McpTool<RequiredInput>() {
        override val name = "echo"
        override val description = "Echoes required text"

        override suspend fun handle(input: RequiredInput): ToolResult = ToolResult(TextContent(input.text))
    }

    private class CustomTitleTool : McpToolEmptyInput() {
        override val name = "custom"
        override val title = "Custom Title"
        override val description = "Uses an explicit title"

        override suspend fun handle(): ToolResult = ToolResult(TextContent("ok"))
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

    @Test
    fun `title defaults to subclass name after initialization`() {
        assertThat(EchoTool().title).isEqualTo("echo")
        assertThat(PingTool().title).isEqualTo("ping")
        assertThat(StatusTool().title).isEqualTo("status")
    }

    @Test
    fun `title can be overridden by subclass`() {
        assertThat(CustomTitleTool().title).isEqualTo("Custom Title")
    }
}
