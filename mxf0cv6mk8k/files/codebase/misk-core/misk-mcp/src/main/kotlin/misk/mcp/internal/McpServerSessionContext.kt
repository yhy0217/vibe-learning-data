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

package misk.mcp.internal

import io.modelcontextprotocol.kotlin.sdk.server.ClientConnection
import io.modelcontextprotocol.kotlin.sdk.server.ServerSession
import misk.MiskCaller
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

data class McpServerSession(val serverSession: ServerSession) : AbstractCoroutineContextElement(McpServerSession) {
    companion object : CoroutineContext.Key<McpServerSession>

    override fun toString(): String = "McpServerSession"
}

data class McpClientConnection(val clientConnection: ClientConnection) :
    AbstractCoroutineContextElement(McpClientConnection) {
    companion object : CoroutineContext.Key<McpClientConnection>

    override fun toString(): String = "McpClientConnection"
}

internal class McpSessionCaller(val caller: MiskCaller?) : AbstractCoroutineContextElement(McpSessionCaller) {
    companion object : CoroutineContext.Key<McpSessionCaller>

    override fun toString(): String = "McpSessionCaller"
}
