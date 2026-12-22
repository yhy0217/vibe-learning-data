package com.faire.catalogs.pricing_parity.ingestion.service

import com.amazonaws.services.dynamodbv2.model.AttributeValue

internal class DynamoDBImageMsrpViolationFields(
    private val image: Map<String, AttributeValue>,
) : MsrpViolationFields {
    override fun string(name: String): String? = image[name]?.s

    override fun int(name: String): Int? = image[name]?.n?.toInt()

    override fun boolean(name: String): Boolean? = image[name]?.bool
}
