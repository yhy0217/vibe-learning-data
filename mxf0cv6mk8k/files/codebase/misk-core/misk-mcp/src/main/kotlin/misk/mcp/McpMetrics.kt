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

import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.metrics.v2.Metrics
import kotlin.time.Duration

@Singleton
internal class McpMetrics @Inject internal constructor(metrics: Metrics) {
    private val mcpToolHandlerLatency =
        metrics.histogram(
            "mcp_tool_handler_latency",
            "how long a tool's handler() method took",
            listOf("server_name", "server_version", "tool_name", "tool_outcome"),
        )

    fun mcpToolHandlerLatency(
        duration: Duration,
        serverName: String,
        version: String,
        toolName: String,
        outcome: ToolCallOutcome,
    ) {
        mcpToolHandlerLatency
            .labels(serverName, version, toolName, outcome.name)
            .observe(duration.inWholeMilliseconds.toDouble())
    }

    enum class ToolCallOutcome {
        Success,

        Error,

        Unauthorized,

        Exception,
    }
}
