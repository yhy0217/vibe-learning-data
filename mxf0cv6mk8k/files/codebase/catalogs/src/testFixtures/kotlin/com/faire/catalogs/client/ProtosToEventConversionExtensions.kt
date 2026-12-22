package com.faire.catalogs.client

import com.faire.catalogs.products.ProductVariationMapEvent
import com.faire.core.protos.estimateFromName
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.data.ProductVariationType

/**
 * A collection of extension functions to convert FakeCatalogsService request protos into event payloads to be used
 * in ServiceEventFixture.
 */
internal object ProtosToEventConversionExtensions {

    fun ProductVariationMap.Entry.toEventEntry(): ProductVariationMapEvent.Entry {
        return ProductVariationMapEvent.Entry(
            name = name!!,
            type = ProductVariationType.estimateFromName(name!!),
            values = if (entryValues.isNotEmpty()) {
                entryValues.toEventEntryValues()
            } else {
                values.toEventEntryValuesStr()
            },
        )
    }

    fun List<ProductVariationMap.Entry.Value>.toEventEntryValues(): List<ProductVariationMapEvent.Value> {
        return this.withIndex().map { (i, proto) ->
            ProductVariationMapEvent.Value(
                value = proto.value_!!,
                orderIndex = i,
                images = if (proto.image != null) {
                    listOf(proto.image!!)
                } else {
                    listOf()
                },
            )
        }
    }

    fun List<String>.toEventEntryValuesStr(): List<ProductVariationMapEvent.Value> {
        return this.withIndex().map { (i, valueStr) ->
            ProductVariationMapEvent.Value(
                value = valueStr,
                orderIndex = i,
                images = listOf(),
            )
        }
    }
}
