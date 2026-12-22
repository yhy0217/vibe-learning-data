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

package misk.mcp.config

import io.modelcontextprotocol.kotlin.sdk.types.Icon
import io.modelcontextprotocol.kotlin.sdk.types.ServerCapabilities.Prompts
import io.modelcontextprotocol.kotlin.sdk.types.ServerCapabilities.Resources
import io.modelcontextprotocol.kotlin.sdk.types.ServerCapabilities.Tools

internal fun McpPromptConfig.asPrompts() = Prompts(listChanged = list_changed)

internal fun McpResourceConfig.asResources() = Resources(subscribe = subscribe, listChanged = list_changed)

internal fun McpToolConfig.asTools() = Tools(listChanged = list_changed)

internal fun McpIconConfig.asIcon(): Icon {
    val parsedTheme =
        theme?.let { value ->
            requireNotNull(Icon.Theme.entries.find { it.name.equals(value, ignoreCase = true) }) {
                "Unknown MCP icon theme '$value': expected 'light' or 'dark'"
            }
        }
    return Icon(src = src, mimeType = mime_type, sizes = sizes.ifEmpty { null }, theme = parsedTheme)
}
