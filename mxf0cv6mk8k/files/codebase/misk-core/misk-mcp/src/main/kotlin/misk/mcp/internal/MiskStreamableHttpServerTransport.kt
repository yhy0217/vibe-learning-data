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

import io.modelcontextprotocol.kotlin.sdk.shared.TransportSendOptions
import io.modelcontextprotocol.kotlin.sdk.types.JSONRPCMessage
import io.modelcontextprotocol.kotlin.sdk.types.JSONRPCNotification
import io.modelcontextprotocol.kotlin.sdk.types.JSONRPCResponse
import kotlinx.coroutines.channels.SendChannel
import misk.exceptions.WebActionException
import misk.logging.getLogger
import misk.mcp.encodeToString
import misk.web.HttpCall
import misk.web.sse.ServerSentEvent
import java.util.UUID
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.ExperimentalAtomicApi

@OptIn(ExperimentalAtomicApi::class)
internal class MiskStreamableHttpServerTransport(
    override val call: HttpCall,
    private val sendChannel: SendChannel<ServerSentEvent>,
) : MiskServerTransport() {

    private val initialized: AtomicBoolean = AtomicBoolean(false)

    override val streamId: String = UUID.randomUUID().toString()

    override suspend fun start() {
        check(initialized.compareAndSet(expectedValue = false, newValue = true)) {
            "MiskStreamableHttpServerTransport already started! If using Server class, note that connect() calls start() " +
                "automatically."
        }
    }

    override suspend fun send(message: JSONRPCMessage, options: TransportSendOptions?) {
        check(initialized.load()) { "Not connected" }

        val event = ServerSentEvent(event = "message", data = message.encodeToString())

        logger.trace { "Sending SSE: $event" }
        sendChannel.send(event)
    }

    override suspend fun close() {
        if (initialized.compareAndSet(expectedValue = true, newValue = false)) {
            sendChannel.close()
            invokeOnCloseCallback()
        }
    }

    override suspend fun handleMessage(message: JSONRPCMessage) {
        try {
            _onMessage.invoke(message)
        } catch (e: Exception) {
            _onError.invoke(e)
            throw e
        }

        if (message is JSONRPCNotification || message is JSONRPCResponse) {
            throw AcceptedResponseException()
        }
    }

    interface Factory {
        fun create(sendChannel: SendChannel<ServerSentEvent>): MiskStreamableHttpServerTransport
    }
}

private val logger = getLogger<MiskStreamableHttpServerTransport>()

internal class AcceptedResponseException : WebActionException(202, "Accepted")
