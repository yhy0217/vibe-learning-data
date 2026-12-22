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

import io.modelcontextprotocol.kotlin.sdk.types.EmptyJsonObject
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.SerializationStrategy
import kotlinx.serialization.json.ClassDiscriminatorMode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.serializer
import kotlin.reflect.KType

@OptIn(ExperimentalSerializationApi::class)
private val MCP_JSON: Json =
    Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        isLenient = true
        classDiscriminatorMode = ClassDiscriminatorMode.POLYMORPHIC
        explicitNulls = false
    }

@PublishedApi
internal fun mcpJson(): Json = MCP_JSON

internal fun KType.serializer(): KSerializer<Any?> =
    try {
        mcpJson().serializersModule.serializer(this)
    } catch (e: SerializationException) {
        throw IllegalArgumentException("No serializer found for class $this", e)
    }

internal inline fun <T> KSerializer<*>.cast(): KSerializer<T> = this as KSerializer<T>

inline fun <reified T : JsonElement> defaultJsonElement(): T =
    when (T::class) {
        JsonObject::class -> EmptyJsonObject as T
        JsonArray::class -> JsonArray(listOf()) as T
        else -> JsonNull as T
    }

inline fun <reified T : Any, reified R : JsonElement> T?.encode(): R =
    this?.let { mcpJson().encodeToJsonElement(it) as R } ?: defaultJsonElement()

inline fun <reified T : Any> T?.encodeToString(): String = this?.let { mcpJson().encodeToString(it) } ?: ""

inline fun <T : Any, reified R : JsonElement> T?.encode(serializer: SerializationStrategy<T>): R =
    this?.let { mcpJson().encodeToJsonElement(serializer, it) as R } ?: defaultJsonElement()

inline fun <T : Any> T?.encodeToString(serializer: SerializationStrategy<T>): String =
    this?.let { mcpJson().encodeToString(serializer, it) } ?: ""

inline fun <reified T : Any> JsonObject.decode(): T = mcpJson().decodeFromJsonElement<T>(this)

inline fun <T : Any> JsonObject.decode(deserializer: DeserializationStrategy<T>): T =
    mcpJson().decodeFromJsonElement(deserializer, this)

inline fun <reified T : Any> String.decode(): T = mcpJson().decodeFromString<T>(this)

inline fun <T : Any> String.decode(deserializer: DeserializationStrategy<T>): T =
    mcpJson().decodeFromString(deserializer, this)
