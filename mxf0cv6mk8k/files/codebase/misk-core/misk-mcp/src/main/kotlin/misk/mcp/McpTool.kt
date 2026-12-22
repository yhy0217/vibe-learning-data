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
 * Modified copy of misk-mcp 2026.05.30.235949-9f75c59 with https://github.com/cashapp/misk/pull/4063 and
 * https://github.com/cashapp/misk/pull/4064 applied; see misk-core/misk-mcp/README.md.
 */

package misk.mcp

import io.modelcontextprotocol.kotlin.sdk.types.CallToolRequest
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.ContentBlock
import io.modelcontextprotocol.kotlin.sdk.types.EmptyJsonObject
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import io.modelcontextprotocol.kotlin.sdk.types.ToolSchema
import kotlinx.serialization.InternalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import misk.annotation.ExperimentalMiskApi
import misk.mcp.internal.generateJsonSchema
import kotlin.reflect.KClass
import kotlin.reflect.KType
import kotlin.reflect.full.allSupertypes

@ExperimentalMiskApi
abstract class McpTool<I : Any> {
    abstract val name: String

    abstract val description: String

    open val title: String
        get() = name

    open val readOnlyHint: Boolean = false

    open val destructiveHint: Boolean = true

    open val idempotentHint: Boolean = false

    open val openWorldHint: Boolean = true

    open val meta: JsonObject? = null

    internal val inputSchema: ToolSchema by lazy {
        val schema = inputType.generateJsonSchema()
        ToolSchema(
            properties = requireNotNull(schema["properties"] as? JsonObject) { "Input schema must have properties defined" },
            required =
            requireNotNull(schema["required"] as? JsonArray) { "Input schema must have required properties defined" }
                .map { it.jsonPrimitive.content },
        )
    }

    internal open val outputSchema: ToolSchema? = null

    @OptIn(InternalSerializationApi::class)
    internal suspend fun handler(request: CallToolRequest): CallToolResult {
        val parsedInput =
            try {
                (request.arguments ?: EmptyJsonObject).decode(inputType.serializer().cast<I>())
            } catch (e: SerializationException) {
                return ToolResult(
                    TextContent(
                        "Failed to parse input for tool '$name'. " + "Expected input type: $inputType. " + "Error: ${e.message}",
                    ),
                    isError = true,
                )
                    .toCallToolResult()
            } catch (e: IllegalArgumentException) {
                return ToolResult(
                    TextContent(
                        "Failed to parse input for tool '$name'. " + "Expected input type: $inputType. " + "Error: ${e.message}",
                    ),
                    isError = true,
                )
                    .toCallToolResult()
            }
        return handle(parsedInput).toCallToolResult()
    }

    sealed interface ToolResult {
        val isError: Boolean
        val _meta: JsonObject
    }

    @ConsistentCopyVisibility
    data class PromptToolResult
    internal constructor(val result: List<ContentBlock>, override val isError: Boolean, override val _meta: JsonObject) :
        ToolResult

    protected fun ToolResult(
        vararg results: ContentBlock,
        isError: Boolean = false,
        _meta: JsonObject = EmptyJsonObject,
    ): ToolResult = ToolResult(results.toList(), isError, _meta)

    protected inline fun <reified T : Any> ToolResult(
        vararg results: ContentBlock,
        isError: Boolean = false,
        _meta: T? = null,
    ): ToolResult = ToolResult(results.toList(), isError, _meta.encode())

    protected fun ToolResult(
        result: List<ContentBlock>,
        isError: Boolean = false,
        _meta: JsonObject = EmptyJsonObject,
    ): ToolResult = PromptToolResult(result = result, isError = isError, _meta = _meta)

    protected inline fun <reified T : Any> ToolResult(
        results: List<ContentBlock>,
        isError: Boolean = false,
        _meta: T? = null,
    ): ToolResult = ToolResult(results, isError, _meta.encode())

    protected open fun ToolResult.toCallToolResult() =
        when (this) {
            is PromptToolResult -> CallToolResult(content = result, isError = isError, meta = _meta)
            is StructuredMcpTool.StructuredToolResult<*> -> {
                throw IllegalArgumentException("${this::class.simpleName} is not supported by this tool: $name")
            }
        }

    abstract suspend fun handle(input: I): ToolResult

    private val inputType: KType by lazy {
        this::class
            .allSupertypes
            .first { type ->
                (type.classifier as? KClass<*>)?.simpleName?.let { simpleName ->
                    simpleName == McpTool::class.simpleName || simpleName == StructuredMcpTool::class.simpleName
                } ?: false
            }
            .arguments
            .first()
            .type!!
    }
}

@ExperimentalMiskApi
abstract class StructuredMcpTool<I : Any, O : Any> : McpTool<I>() {

    override val outputSchema: ToolSchema by lazy {
        val schema = outputType.generateJsonSchema()
        ToolSchema(
            properties = requireNotNull(schema["properties"] as? JsonObject) { "Output schema must have properties defined" },
            required =
            requireNotNull(schema["required"] as? JsonArray) { "Output schema must have required properties defined" }
                .map { it.jsonPrimitive.content },
        )
    }

    @OptIn(ExperimentalMiskApi::class)
    @ConsistentCopyVisibility
    data class StructuredToolResult<O : Any>
    internal constructor(val result: O, override val isError: Boolean, override val _meta: JsonObject) : ToolResult

    protected fun ToolResult(result: O, isError: Boolean = false, _meta: JsonObject = EmptyJsonObject): ToolResult =
        StructuredToolResult(result = result, isError = isError, _meta = _meta)

    protected inline fun <reified T : Any> ToolResult(result: O, isError: Boolean = false, _meta: T? = null): ToolResult =
        ToolResult(result, isError, _meta.encode())

    @OptIn(InternalSerializationApi::class)
    override fun ToolResult.toCallToolResult(): CallToolResult {
        return when (this) {
            is PromptToolResult -> CallToolResult(content = result, isError = isError, meta = _meta)

            is StructuredToolResult<*> -> {
                val typeResult = result as O
                val serializedOutput: JsonObject = typeResult.encode(outputType.serializer().cast())
                CallToolResult(
                    content = listOf(TextContent(serializedOutput.toString())),
                    structuredContent = serializedOutput,
                    isError = isError,
                    meta = _meta,
                )
            }
        }
    }

    private val outputType: KType by lazy {
        this::class
            .allSupertypes
            .first { type ->
                (type.classifier as? KClass<*>)?.simpleName?.let { simpleName ->
                    simpleName == StructuredMcpTool::class.simpleName
                } ?: false
            }
            .arguments
            .last()
            .type!!
    }
}

@OptIn(ExperimentalMiskApi::class)
abstract class McpToolEmptyInput : McpTool<EmptyInput>() {
    final override suspend fun handle(input: EmptyInput): ToolResult = handle()

    abstract suspend fun handle(): ToolResult
}

@OptIn(ExperimentalMiskApi::class)
abstract class StructuredMcpToolEmptyInput<O : Any> : StructuredMcpTool<EmptyInput, O>() {
    final override suspend fun handle(input: EmptyInput): ToolResult = handle()

    abstract suspend fun handle(): ToolResult
}

@Serializable
data object EmptyInput

@OptIn(ExperimentalMiskApi::class)
inline fun <reified T : Any> McpTool.ToolResult.result(): T =
    when (this) {
        is StructuredMcpTool.StructuredToolResult<*> -> {
            (this.result as? T)
                ?: throw IllegalStateException("Expected result of type ${T::class}, but got ${this.result::class}")
        }
        is McpTool.PromptToolResult ->
            throw IllegalStateException(
                "Expected StructuredToolResult with type ${T::class}, but got ${this::class.simpleName}",
            )
    }
