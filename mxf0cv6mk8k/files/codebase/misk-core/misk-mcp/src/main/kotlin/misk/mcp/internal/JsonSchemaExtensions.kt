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

@file:OptIn(ExperimentalSerializationApi::class)

package misk.mcp.internal

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.descriptors.PolymorphicKind
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.SerialKind
import kotlinx.serialization.descriptors.StructureKind
import kotlinx.serialization.descriptors.elementDescriptors
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import misk.mcp.Description
import misk.mcp.serializer
import kotlin.reflect.KType

private const val JSON_REF_PREFIX = "#/\$defs/"

private const val JSON_PRIMITIVE_REF = "JsonPrimitive"
private const val JSON_ARRAY_REF = "JsonArray"
private const val JSON_OBJECT_REF = "JsonObject"
private const val JSON_ELEMENT_REF = "JsonElement"

private val SERIAL_NAME_TO_JSON_SCHEMA_REF =
    mapOf(
        JsonPrimitive.serializer().descriptor.serialName to JSON_PRIMITIVE_REF,
        JsonArray.serializer().descriptor.serialName to JSON_ARRAY_REF,
        JsonObject.serializer().descriptor.serialName to JSON_OBJECT_REF,
        JsonElement.serializer().descriptor.serialName to JSON_ELEMENT_REF,
    )

private val JSON_SCHEMA_REF_TO_DEPENDENT_REFS =
    mapOf(
        JSON_PRIMITIVE_REF to listOf(),
        JSON_ELEMENT_REF to listOf(JSON_PRIMITIVE_REF, JSON_ARRAY_REF, JSON_OBJECT_REF),
        JSON_OBJECT_REF to listOf(JSON_PRIMITIVE_REF, JSON_ARRAY_REF, JSON_ELEMENT_REF),
        JSON_ARRAY_REF to listOf(JSON_PRIMITIVE_REF, JSON_OBJECT_REF, JSON_ELEMENT_REF),
    )

private val JSON_SCHEMA_REF_TO_DEFINITION =
    mapOf(
        JSON_PRIMITIVE_REF to
            buildJsonObject {
                put(
                    "oneOf",
                    buildJsonArray {
                        add(buildJsonObject { put("type", JsonPrimitive("string")) })
                        add(buildJsonObject { put("type", JsonPrimitive("number")) })
                        add(buildJsonObject { put("type", JsonPrimitive("boolean")) })
                        add(buildJsonObject { put("const", JsonNull) })
                    },
                )
            },
        JSON_ELEMENT_REF to
            buildJsonObject {
                put(
                    "oneOf",
                    buildJsonArray {
                        add(buildJsonObject { put("\$ref", JsonPrimitive(JSON_REF_PREFIX + JSON_PRIMITIVE_REF)) })
                        add(buildJsonObject { put("\$ref", JsonPrimitive(JSON_REF_PREFIX + JSON_ARRAY_REF)) })
                        add(buildJsonObject { put("\$ref", JsonPrimitive(JSON_REF_PREFIX + JSON_OBJECT_REF)) })
                    },
                )
            },
        JSON_ARRAY_REF to
            buildJsonObject {
                put("type", JsonPrimitive("array"))
                put("items", buildJsonObject { put("\$ref", JsonPrimitive(JSON_REF_PREFIX + JSON_ELEMENT_REF)) })
            },
        JSON_OBJECT_REF to
            buildJsonObject {
                put("type", JsonPrimitive("object"))
                put("additionalProperties", buildJsonObject { put("\$ref", JsonPrimitive(JSON_REF_PREFIX + JSON_ELEMENT_REF)) })
            },
    )

@PublishedApi
internal fun KType.generateJsonSchema(): JsonObject =
    with(serializer().descriptor) { generateJsonSchema(annotations.description()) }

private fun SerialDescriptor.generateJsonSchema(description: String? = null): JsonObject {
    val (schema, requiredDefinitions) = generateJsonSchemaInternal(description)
    val schemaWithDefinitions = buildJsonObject {
        for ((key, value) in schema) {
            put(key, value)
        }
        val requiredDefinitionsWithDependencies =
            requiredDefinitions.flatMap { JSON_SCHEMA_REF_TO_DEPENDENT_REFS[it]?.plus(it) ?: listOf(it) }.toSet()
        put(
            "\$defs",
            buildJsonObject {
                for (definition in requiredDefinitionsWithDependencies) {
                    put(definition, JSON_SCHEMA_REF_TO_DEFINITION.getValue(definition))
                }
            },
        )
    }
    return schemaWithDefinitions
}

private fun SerialDescriptor.generateJsonSchemaInternal(
    description: String? = null,
    accumulatedObjectDescriptors: Set<SerialDescriptor> = setOf(),
    label: String? = null,
): SchemaWithDefinitions {
    if (serialName in SERIAL_NAME_TO_JSON_SCHEMA_REF.keys) {
        val reference = SERIAL_NAME_TO_JSON_SCHEMA_REF.getValue(serialName)
        return SchemaWithDefinitions(
            schema = buildJsonObject { put("\$ref", JsonPrimitive("$JSON_REF_PREFIX$reference")) },
            requiredDefinitions = setOf(reference),
        )
    }
    val referencedDefinitions = mutableSetOf<String>()
    val schema = buildJsonObject {
        description?.let { put("description", JsonPrimitive(it)) }
        kind.toJsonType()?.let { put("type", JsonPrimitive(it)) }
        if (this@generateJsonSchemaInternal in accumulatedObjectDescriptors) {
            return@buildJsonObject
        }
        when (kind) {
            PrimitiveKind.BOOLEAN,
            PrimitiveKind.BYTE,
            PrimitiveKind.CHAR,
            PrimitiveKind.DOUBLE,
            PrimitiveKind.FLOAT,
            PrimitiveKind.INT,
            PrimitiveKind.LONG,
            PrimitiveKind.SHORT,
            PrimitiveKind.STRING,
            -> {
                label?.let { put("properties", buildLabelProperty(it)) }
            }

            SerialKind.ENUM -> {
                label?.let { put("properties", buildLabelProperty(it)) }

                put(
                    "oneOf",
                    buildJsonArray {
                        for (index in 0 until elementsCount) {
                            val enumValue = getElementName(index)
                            val description = getElementAnnotations(index).description()
                            add(
                                buildJsonObject {
                                    put("const", JsonPrimitive(enumValue))
                                    if (description != null) put("description", JsonPrimitive(description))
                                },
                            )
                        }
                    },
                )
            }

            StructureKind.LIST -> {
                val elementDescriptor = getElementDescriptor(0)
                val elementDescription = getElementAnnotations(0).description()
                label?.let { put("properties", buildLabelProperty(it)) }
                val (subschema, subdefinitions) =
                    elementDescriptor.generateJsonSchemaInternal(elementDescription, accumulatedObjectDescriptors)
                put("items", subschema)
                referencedDefinitions.addAll(subdefinitions)
            }

            StructureKind.MAP -> {
                description?.let { put("description", JsonPrimitive(it)) }
                label?.let { put("properties", buildLabelProperty(it)) }
                val valueDescriptor = getElementDescriptor(1)
                val valueDescription = getElementAnnotations(1).description()
                val (subschema, subdefinitions) =
                    valueDescriptor.generateJsonSchemaInternal(
                        valueDescription,
                        accumulatedObjectDescriptors.plus(this@generateJsonSchemaInternal),
                    )
                put("additionalProperties", subschema)
                referencedDefinitions.addAll(subdefinitions)
            }

            StructureKind.CLASS,
            StructureKind.OBJECT,
            -> {
                val properties = mutableMapOf<String, JsonObject>()
                val required = mutableSetOf<String>()

                label?.let { discriminator ->
                    properties["type"] = buildLabelProperty(discriminator)["type"] as JsonObject
                    required.add("type")
                }

                for ((index, paramDescriptor) in elementDescriptors.withIndex()) {
                    val name = getElementName(index)
                    val description = getElementAnnotations(index).description()
                    val (subschema, subdefinitions) =
                        paramDescriptor.generateJsonSchemaInternal(
                            description,
                            accumulatedObjectDescriptors.plus(this@generateJsonSchemaInternal),
                        )
                    properties[name] = subschema
                    referencedDefinitions.addAll(subdefinitions)

                    if (!isElementOptional(index) && !paramDescriptor.isNullable) {
                        required.add(name)
                    }
                }

                put("properties", JsonObject(properties))
                put("required", JsonArray(required.map { JsonPrimitive(it) }))
            }

            PolymorphicKind.OPEN,
            PolymorphicKind.SEALED,
            -> {
                put(
                    "oneOf",
                    buildJsonArray {
                        val subtypeDescriptors =
                            if (
                                elementsCount > 1 &&
                                getElementName(1) == "value" &&
                                getElementDescriptor(1).kind == SerialKind.CONTEXTUAL
                            ) {
                                getElementDescriptor(1).elementDescriptors
                            } else {
                                elementDescriptors
                            }
                        for (paramDescriptor in subtypeDescriptors) {
                            val (subschema, subdefinitions) =
                                paramDescriptor.generateJsonSchemaInternal(
                                    description = paramDescriptor.annotations.description(),
                                    accumulatedObjectDescriptors = accumulatedObjectDescriptors.plus(this@generateJsonSchemaInternal),
                                    label = paramDescriptor.serialName,
                                )
                            add(subschema)
                            referencedDefinitions.addAll(subdefinitions)
                        }
                    },
                )
            }

            SerialKind.CONTEXTUAL -> {}
        }
    }
    return SchemaWithDefinitions(schema, referencedDefinitions)
}

private data class SchemaWithDefinitions(val schema: JsonObject, val requiredDefinitions: Set<String>)

private fun List<Annotation>.description(): String? = filterIsInstance<Description>().firstOrNull()?.value

private fun buildLabelProperty(label: String) = buildJsonObject {
    put("type", buildJsonObject { put("const", JsonPrimitive(label)) })
}

private fun SerialKind.toJsonType(): String? =
    when (this) {
        PrimitiveKind.INT,
        PrimitiveKind.LONG,
        PrimitiveKind.BYTE,
        PrimitiveKind.SHORT,
        -> "integer"

        PrimitiveKind.FLOAT,
        PrimitiveKind.DOUBLE,
        -> "number"

        PrimitiveKind.BOOLEAN -> "boolean"

        PrimitiveKind.CHAR,
        PrimitiveKind.STRING,
        SerialKind.ENUM,
        -> "string"

        StructureKind.LIST -> "array"

        SerialKind.CONTEXTUAL,
        StructureKind.CLASS,
        StructureKind.MAP,
        StructureKind.OBJECT,
        -> "object"

        PolymorphicKind.OPEN,
        PolymorphicKind.SEALED,
        -> null
    }
