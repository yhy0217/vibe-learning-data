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

import io.modelcontextprotocol.kotlin.sdk.types.EmptyJsonObject
import io.modelcontextprotocol.kotlin.sdk.types.Tool
import io.modelcontextprotocol.kotlin.sdk.types.ToolAnnotations
import io.modelcontextprotocol.kotlin.sdk.types.ToolSchema
import kotlinx.serialization.json.JsonObject

internal class ToolBuilder(
    var name: String,
    var inputSchema: ToolSchema,
) {

    var title: String? = null

    var description: String? = null

    var outputSchema: ToolSchema? = null

    var annotations: ToolAnnotations? = null

    var meta: JsonObject = EmptyJsonObject

    fun build() =
        Tool(
            name = name,
            title = title,
            inputSchema = inputSchema,
            outputSchema = outputSchema,
            description = description,
            annotations = annotations,
            meta = meta,
        )
}

internal class ToolAnnotationBuilder {
    var title: String? = null
    var readOnlyHint: Boolean? = false
    var destructiveHint: Boolean? = true
    var idempotentHint: Boolean? = false
    var openWorldHint: Boolean? = true

    fun build() =
        ToolAnnotations(
            title = title,
            readOnlyHint = readOnlyHint,
            destructiveHint = destructiveHint,
            idempotentHint = idempotentHint,
            openWorldHint = openWorldHint,
        )
}

internal fun Tool.Companion.build(name: String, inputSchema: ToolSchema, builder: ToolBuilder.() -> Unit) =
    ToolBuilder(name, inputSchema).apply(builder).build()

internal fun ToolAnnotations.Companion.build(builder: ToolAnnotationBuilder.() -> Unit) =
    ToolAnnotationBuilder().apply(builder).build()
