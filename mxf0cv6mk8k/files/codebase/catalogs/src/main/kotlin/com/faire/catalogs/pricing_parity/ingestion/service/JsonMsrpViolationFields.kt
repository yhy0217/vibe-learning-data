package com.faire.catalogs.pricing_parity.ingestion.service

import com.google.gson.JsonObject
import com.google.gson.JsonPrimitive

internal class JsonMsrpViolationFields(
    private val json: JsonObject,
) : MsrpViolationFields {
    override fun string(name: String): String? = primitive(name)?.takeIf { it.isString }?.asString

    override fun int(name: String): Int? =
        primitive(name)?.takeIf { it.isNumber || it.isString }?.asString?.toInt()

    override fun boolean(name: String): Boolean? = primitive(name)?.takeIf { it.isBoolean }?.asBoolean

    private fun primitive(name: String): JsonPrimitive? =
        json.get(name)?.takeIf { it.isJsonPrimitive }?.asJsonPrimitive
}
