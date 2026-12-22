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

import io.modelcontextprotocol.kotlin.sdk.server.ServerSession
import kotlinx.coroutines.channels.SendChannel
import kotlinx.coroutines.withContext
import misk.annotation.ExperimentalMiskApi
import misk.logging.getLogger
import misk.mcp.MiskMcpServer
import misk.mcp.internal.McpServerSession
import misk.mcp.internal.MiskServerTransport
import misk.mcp.internal.MiskStreamableHttpServerTransport
import misk.web.sse.ServerSentEvent

@ExperimentalMiskApi
class McpStreamManager
internal constructor(
    private val streamableHttpServerTransportFactory: MiskStreamableHttpServerTransport.Factory,
    private val mcpServer: MiskMcpServer,
) {
    suspend fun withSseChannel(sendChannel: SendChannel<ServerSentEvent>, block: suspend ServerSession.() -> Unit) {
        val transport = streamableHttpServerTransportFactory.create(sendChannel)
        logger.debug { "New StreamableHTTP connection established with streamId: ${transport.streamId}" }

        val callerContext = mcpServer.sessionCallerContext()
        val session = mcpServer.createSession(transport).initialize()

        try {
            withContext(McpServerSession(session) + callerContext) { block(session) }
        } finally {
            transport.close()
        }
    }

    private fun ServerSession.initialize(): ServerSession {
        val miskServerTransport =
            checkNotNull(transport as? MiskServerTransport) {
                "Expected transport to be MiskServerTransport but was ${transport?.let { it::class.simpleName }}"
            }
        val serverName = mcpServer.name
        val streamId = miskServerTransport.streamId

        onInitialized { logger.info { "Initialized mcp server session for '$serverName' with stream id '$streamId'" } }
        onClose { logger.info { "Closed mcp server session for '$serverName' with stream id '$streamId'" } }
        logger.debug { "Server Session connected to transport with stream id '$streamId'" }
        return this
    }
}

@OptIn(ExperimentalMiskApi::class)
private val logger = getLogger<McpStreamManager>()
