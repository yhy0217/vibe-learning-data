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
 * Modified copy of McpIconConfigTest from https://github.com/cashapp/misk/pull/4104; see misk-core/misk-mcp/README.md.
 */

@file:OptIn(ExperimentalMiskApi::class)

package misk.mcp

import com.faire.api.isIllegalArgumentException
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import io.modelcontextprotocol.kotlin.sdk.types.Icon
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import misk.annotation.ExperimentalMiskApi
import misk.mcp.config.McpIconConfig
import misk.mcp.config.asIcon
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.AWS_INFRA)
internal class McpIconConfigTest {
    @Test
    fun `asIcon maps minimal and full icon configuration`() {
        val minimal = McpIconConfig(src = "https://example.com/icon.png")
        assertThat(minimal.asIcon()).isEqualTo(Icon(src = "https://example.com/icon.png"))
        assertThat(mcpJson().encodeToJsonElement(minimal.asIcon()).jsonObject.keys).containsExactly("src")

        val full =
            McpIconConfig(
                src = "https://example.com/icon-light.svg",
                mime_type = "image/svg+xml",
                sizes = listOf("any"),
                theme = "light",
            )
        val expectedFull =
            Icon(
                src = "https://example.com/icon-light.svg",
                mimeType = "image/svg+xml",
                sizes = listOf("any"),
                theme = Icon.Theme.Light,
            )
        assertThat(full.asIcon()).isEqualTo(expectedFull)

        val dark = McpIconConfig(src = "https://example.com/icon-dark.png", theme = "DARK")
        assertThat(dark.asIcon().theme).isEqualTo(Icon.Theme.Dark)
    }

    @Test
    fun `asIcon rejects unknown icon theme`() {
        val invalid = McpIconConfig(src = "https://example.com/icon.png", theme = "sepia")
        assertThatThrownBy { invalid.asIcon() }
            .isIllegalArgumentException("Unknown MCP icon theme 'sepia': expected 'light' or 'dark'")
    }
}
