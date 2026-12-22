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
 * Modified copy of McpConfigTest from https://github.com/cashapp/misk/pull/4104; see misk-core/misk-mcp/README.md.
 */

@file:OptIn(ExperimentalMiskApi::class)

package misk.mcp

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import misk.annotation.ExperimentalMiskApi
import misk.config.Config
import misk.config.MiskConfig
import misk.mcp.config.McpConfig
import misk.mcp.config.McpIconConfig
import misk.mcp.config.McpPromptConfig
import misk.mcp.config.McpResourceConfig
import misk.mcp.config.McpServerConfig
import misk.mcp.config.McpToolConfig
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import wisp.deployment.TESTING
import java.io.File
import java.nio.file.Path

@TagProductArea(ProductArea.AWS_INFRA)
internal class McpConfigTest {
    data class TestRootConfig(val mcp: McpConfig) : Config

    @TempDir
    lateinit var tempDir: Path

    @Test
    fun `loads existing yaml configuration without icons`() {
        val config =
            load(
                """
                mcp:
                  my_server:
                    version: "1.0.0"
                    prompts:
                      list_changed: false
                    resources:
                      subscribe: true
                      list_changed: false
                    tools:
                      list_changed: false
                """,
            )

        val expected =
            McpServerConfig(
                version = "1.0.0",
                prompts = McpPromptConfig(list_changed = false),
                resources = McpResourceConfig(subscribe = true, list_changed = false),
                tools = McpToolConfig(list_changed = false),
                icons = listOf(),
            )
        assertThat(config.mcp["my_server"]).isEqualTo(expected)
    }

    @Test
    fun `loads yaml configuration with minimal and full icons`() {
        val config =
            load(
                """
                mcp:
                  my_server:
                    version: "1.0.0"
                    icons:
                      - src: "https://example.com/icon.png"
                      - src: "https://example.com/icon-dark.svg"
                        mime_type: "image/svg+xml"
                        sizes:
                          - "48x48"
                          - "any"
                        theme: "dark"
                """,
            )

        val expectedIcons =
            listOf(
                McpIconConfig(src = "https://example.com/icon.png"),
                McpIconConfig(
                    src = "https://example.com/icon-dark.svg",
                    mime_type = "image/svg+xml",
                    sizes = listOf("48x48", "any"),
                    theme = "dark",
                ),
            )
        assertThat(config.mcp["my_server"]).isEqualTo(McpServerConfig(version = "1.0.0", icons = expectedIcons))
    }

    private fun load(yaml: String): TestRootConfig {
        val file = File(tempDir.toFile(), "mcp-config-test.yaml").apply { writeText(yaml.trimIndent()) }
        return MiskConfig.load(TestRootConfig::class.java, "mcp-config-test", TESTING, listOf(file))
    }
}
