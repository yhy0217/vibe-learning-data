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

import misk.annotation.ExperimentalMiskApi
import misk.config.Config

@ExperimentalMiskApi
class McpConfig @JvmOverloads constructor(servers: Map<String, McpServerConfig> = mapOf()) :
    LinkedHashMap<String, McpServerConfig>(servers), Config

data class McpServerConfig
@JvmOverloads
constructor(
    val version: String,
    val prompts: McpPromptConfig = McpPromptConfig(),
    val resources: McpResourceConfig = McpResourceConfig(),
    val tools: McpToolConfig = McpToolConfig(),
    val enforce_strict_capabilities: Boolean = false,
    val icons: List<McpIconConfig> = listOf(),
) : Config

data class McpIconConfig
@JvmOverloads
constructor(
    val src: String,
    val mime_type: String? = null,
    val sizes: List<String> = listOf(),
    val theme: String? = null,
) : Config

data class McpPromptConfig @JvmOverloads constructor(val list_changed: Boolean = false) : Config

data class McpResourceConfig
@JvmOverloads
constructor(val subscribe: Boolean = false, val list_changed: Boolean = false) : Config

data class McpToolConfig @JvmOverloads constructor(val list_changed: Boolean = false) : Config
