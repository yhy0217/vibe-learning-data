package com.faire.layout.replication

import com.faire.catalogs.products.ProductVariationMapEvent.Entry
import com.faire.catalogs.products.ProductVariationMapEvent.Value
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Image
import com.faire.proto.data.ProductVariationType

@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal data class SimpleProductVariationMapEntry(
    val name: String,
    val values: List<String>,
    val valueImages: List<Image?> = listOf(),
) {

    val type: ProductVariationType
        get() = when (name) {
            COLOR_VARIATION_NAME -> ProductVariationType.COLOR
            SIZE_VARIATION_NAME -> ProductVariationType.SIZE
            else -> ProductVariationType.CUSTOM
        }

    internal val paddedValueImages: List<Image?>
        get() {
            val padLength = values.size - valueImages.size
            return valueImages + List<Image?>(padLength) { null }
        }

    companion object {
        const val COLOR_VARIATION_NAME = "Color"
        const val SIZE_VARIATION_NAME = "Size"
    }
}

internal fun List<SimpleProductVariationMapEntry>.toFullEntries(): List<Entry> {
    return map { it.toFullEntry() }
}

private fun SimpleProductVariationMapEntry.toFullEntry(): Entry {
    return Entry(
        name = name,
        type = type,
        values = values.zip(paddedValueImages).toEntryValues(),
    )
}

private fun List<Pair<String, Image?>>.toEntryValues(): List<Value> {
    return mapIndexed { idx, (value, image) ->
        Value(
            value = value,
            orderIndex = idx,
            images = listOfNotNull(image),
        )
    }
}
