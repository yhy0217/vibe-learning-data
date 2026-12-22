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

import io.modelcontextprotocol.kotlin.sdk.types.JSONRPCMessage
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.mcp.decode
import misk.web.marshal.Unmarshaller
import misk.web.mediatype.MediaTypes
import okhttp3.Headers
import okhttp3.MediaType
import okio.BufferedSource
import kotlin.reflect.KType
import kotlin.reflect.full.createType

internal class McpJsonRpcMessageUnmarshaller : Unmarshaller {
    override fun unmarshal(requestHeaders: Headers, source: BufferedSource) = source.readUtf8().decode<JSONRPCMessage>()

    @Singleton
    class Factory @Inject internal constructor() : Unmarshaller.Factory {
        override fun create(mediaType: MediaType, type: KType): Unmarshaller? {
            if (
                mediaType.type != MediaTypes.APPLICATION_JSON_MEDIA_TYPE.type ||
                mediaType.subtype != MediaTypes.APPLICATION_JSON_MEDIA_TYPE.subtype
            ) {
                return null
            }

            if (type != JSONRPCMessage::class.createType()) return null

            return McpJsonRpcMessageUnmarshaller()
        }
    }
}
