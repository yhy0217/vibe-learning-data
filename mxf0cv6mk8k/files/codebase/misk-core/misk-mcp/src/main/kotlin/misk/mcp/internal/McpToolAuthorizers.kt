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
 * Added for MCP per-tool access control; see misk-core/misk-mcp/README.md.
 */

package misk.mcp.internal

import misk.annotation.ExperimentalMiskApi
import misk.mcp.McpTool
import misk.mcp.McpToolAuthorizer

/**
 * The [McpToolAuthorizer]s for each tool of a server. Created once, when the first server is created, and shared by
 * the servers created for later requests.
 */
@OptIn(ExperimentalMiskApi::class)
internal class McpToolAuthorizers private constructor(private val byToolName: Map<String, List<McpToolAuthorizer>>) {
    val hasRestrictedTools: Boolean = byToolName.values.any { it.isNotEmpty() }

    fun forTool(toolName: String): List<McpToolAuthorizer> = byToolName[toolName].orEmpty()

    companion object {
        val NONE = McpToolAuthorizers(mapOf())

        fun create(tools: Collection<McpTool<*>>, factories: Collection<McpToolAuthorizer.Factory>): McpToolAuthorizers {
            if (factories.isEmpty()) return NONE
            val duplicates = tools.groupBy { it.name }.filterValues { it.size > 1 }.keys
            check(duplicates.isEmpty()) { "MCP tool names must be unique, but these are not: $duplicates" }
            return McpToolAuthorizers(
                tools.associate { tool ->
                    val handle = McpToolEntryPoint.of(tool::class)
                    tool.name to factories.mapNotNull { it.create(tool, handle) }
                },
            )
        }
    }
}
