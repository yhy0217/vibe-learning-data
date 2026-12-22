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

package misk.mcp.action

import io.modelcontextprotocol.kotlin.sdk.server.ClientConnection
import io.modelcontextprotocol.kotlin.sdk.server.ServerSession
import io.modelcontextprotocol.kotlin.sdk.types.JSONRPCMessage
import kotlinx.coroutines.currentCoroutineContext
import misk.mcp.internal.McpClientConnection
import misk.mcp.internal.McpServerSession
import misk.mcp.internal.MiskServerTransport

suspend inline fun currentServerSession(): ServerSession =
    currentCoroutineContext()[McpServerSession]?.serverSession ?: error("No current ServerSession found in context")

suspend inline fun currentClientConnection(): ClientConnection =
    currentCoroutineContext()[McpClientConnection]?.clientConnection
        ?: error("No current ClientConnection found in context")

suspend fun ServerSession.handleMessage(message: JSONRPCMessage) {
    checkNotNull((transport as? MiskServerTransport)) {
        "MiskMcpServer requires a connected MiskServerTransport to handle messages"
    }
        .handleMessage(message)
}
