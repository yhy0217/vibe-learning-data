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
import misk.mcp.McpToolEmptyInput
import misk.mcp.StructuredMcpTool
import misk.mcp.StructuredMcpToolEmptyInput
import kotlin.reflect.KClass
import kotlin.reflect.KClassifier
import kotlin.reflect.KFunction
import kotlin.reflect.KTypeParameter
import kotlin.reflect.full.allSupertypes
import kotlin.reflect.full.memberFunctions
import kotlin.reflect.full.valueParameters
import kotlin.reflect.jvm.javaMethod

/** Finds the `handle` function that [McpTool] invokes for a tool class. */
@OptIn(ExperimentalMiskApi::class)
internal object McpToolEntryPoint {
    val BASE_TOOL_CLASSES: Set<KClass<*>> =
        setOf(
            Any::class,
            McpTool::class,
            StructuredMcpTool::class,
            McpToolEmptyInput::class,
            StructuredMcpToolEmptyInput::class,
        )

    private val EMPTY_INPUT_BRIDGES: Set<KClass<*>> =
        setOf(McpToolEmptyInput::class, StructuredMcpToolEmptyInput::class)

    /**
     * The `handle` that [McpTool] invokes for a tool: `handle(input)`, followed to `handle()` for the empty-input base
     * classes. Returns the most-derived override.
     */
    fun of(toolClass: KClass<*>): KFunction<*> {
        val handles = toolClass.memberFunctions.filter { isEntryPoint(it, inputType(toolClass)) }
        val invoked = handles.singleOrNull { it.valueParameters.size == 1 }
        val handle =
            if (invoked?.javaMethod?.declaringClass?.kotlin in EMPTY_INPUT_BRIDGES) {
                handles.singleOrNull { it.valueParameters.isEmpty() }
            } else {
                invoked
            }
        return handle ?: error("Cannot find the handle() that MCP invokes for ${toolClass.qualifiedName}")
    }

    fun inputType(toolClass: KClass<*>): KClassifier? =
        toolClass.allSupertypes.firstOrNull { it.classifier == McpTool::class }?.arguments?.singleOrNull()?.type?.classifier

    /** Whether [function] is a `handle` overload that MCP may invoke, rather than an unrelated overload. */
    fun isEntryPoint(function: KFunction<*>, inputType: KClassifier?): Boolean {
        if (function.name != "handle") return false
        return when (val parameter = function.valueParameters.singleOrNull()) {
            null -> function.valueParameters.isEmpty()
            else -> parameter.type.classifier == inputType || parameter.type.classifier is KTypeParameter
        }
    }
}
