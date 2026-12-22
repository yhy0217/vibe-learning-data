package com.faire.shop_integration.faire.brand.sync.variant_import

import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.proto.data.ProductVariationMap
import com.faire.retailers.internal_service.InternalProductOption
import com.faire.shop_integration.faire.brand.DbFaireBrandProductOptionVariation.ProductOptionVariation
import com.faire.shop_integration.faire.brand.getProductVariationsOrderMap

/**
 * Merges the Faire product's variation map into the POS product's variation map so that variant import can create
 * new POS product options for variation values that only exist on the Faire product, and copies each matching Faire
 * entry's variation type and swatch images onto the POS entry.
 */
@TagProductArea(ProductArea.BRAND_SHOPIFY_VARIANT_IMPORT)
internal object FaireProductVariationMapMerger {
    fun merge(
        posProductVariationMap: ProductVariationMap,
        faireProductOptions: List<InternalProductOption>,
        existingFaireVariationMap: ProductVariationMap? = null,
    ): ProductVariationMap {
        val faireProductVariationMap = faireProductOptions
            .filter { it.lifecycleState != SOFT_DELETED }
            .flatMap { option ->
                option.variations.mapIndexedNotNull { index, variation ->
                    ProductOptionVariation.fromInternalProto(variation, index)
                }
            }
            .toVariationMap()

        return posProductVariationMap
            .mergeValues(faireProductVariationMap)
            .copyEntryTypeAndImageFrom(existingFaireVariationMap)
    }

    /**
     * Merge variation values from another [ProductVariationMap] into the existing map.
     *
     * All variations in the other map must be contained in the original map. This requirement is guaranteed by the
     * [BrandProductOptionsImportValidator].
     *
     * @return a copy of the original map with the variation values that exists only in the other map.
     */
    private fun ProductVariationMap.mergeValues(other: ProductVariationMap): ProductVariationMap {
        // This map (the POS variation map) is merged with Faire variation entries, so key the order map by the
        // canonical name to match Faire and POS names that differ only by Unicode normalization (NFC vs NFD).
        val variationOrderMap = VariationNameNormalizer.canonicalizeKeys(this.getProductVariationsOrderMap())
        val mergedEntries = this.entries.toMutableList()

        for (otherEntry in other.entries) {
            val variationName = otherEntry.name ?: continue

            val existingVariationIndex = variationOrderMap.getValue(VariationNameNormalizer.canonicalize(variationName))
            val existingVariation = mergedEntries[existingVariationIndex]
            val existingValuesCanonical = existingVariation.values.mapToSet { getCanonicalName(it) }
            // otherEntry values come from existing Faire data and can contain canonical duplicates from multiple options.
            val newValues = otherEntry.values
                .distinctBy { getCanonicalName(it) }
                .filter { getCanonicalName(it) !in existingValuesCanonical }

            if (newValues.isNotEmpty()) {
                mergedEntries[existingVariationIndex] = existingVariation.copy(
                    values = existingVariation.values + newValues,
                )
            }
        }

        return ProductVariationMap(entries = mergedEntries)
    }

    private fun List<ProductOptionVariation>.toVariationMap(): ProductVariationMap {
        val variationNameToValues = this.groupBy(keySelector = { it.name }, valueTransform = { it.value })
        val sortedProductVariationNames = this.asSequence()
            .map { Pair(it.productVariationOrder, it.name) }
            .distinct()
            .sortedBy { it.first }
            .map { it.second }

        val entries = sortedProductVariationNames.map { productVariationName ->
            ProductVariationMap.Entry(
                name = productVariationName,
                values = variationNameToValues.getValue(productVariationName),
            )
        }

        return ProductVariationMap(entries = entries.toList())
    }

    /**
     * Returns a canonical representation used only for case-insensitive comparisons of variation values.
     *
     * We intentionally preserve original Shopify casing in stored data (first occurrence wins), but we must compare
     * values case-insensitively to avoid treating values like "Red", "red", and "RED" as distinct semantic options.
     */
    private fun getCanonicalName(value: String): String = value.lowercase()
}

private fun ProductVariationMap.copyEntryTypeAndImageFrom(existingFaireVariationMap: ProductVariationMap?): ProductVariationMap {
    if (existingFaireVariationMap == null || existingFaireVariationMap.entries.isEmpty()) {
        return this
    }

    val existingEntriesByCanonicalName = existingFaireVariationMap.entries.associateBy { entry ->
        VariationNameNormalizer.canonicalize(entry.name.orEmpty())
    }

    return copy(
        entries = entries.map { entry ->
            val existingEntry = existingEntriesByCanonicalName[
                VariationNameNormalizer.canonicalize(entry.name.orEmpty()),
            ] ?: return@map entry

            entry
                .copy(type = entry.type ?: existingEntry.type)
                .copyImagesFrom(existingEntry)
        },
    )
}

private fun ProductVariationMap.Entry.copyImagesFrom(existingEntry: ProductVariationMap.Entry): ProductVariationMap.Entry {
    val imagesBySwatchValueKey = buildMap {
        for (existingValue in existingEntry.entryValues) {
            val value = existingValue.value_ ?: continue
            val image = existingValue.image ?: continue
            put(getSwatchValueKey(value), image)
        }
    }
    if (imagesBySwatchValueKey.isEmpty()) {
        return this
    }

    val sourceValues = values.ifEmpty { entryValues.mapNotNull { it.value_ } }
    return copy(
        entryValues = sourceValues.map { value ->
            ProductVariationMap.Entry.Value(
                value_ = value,
                image = imagesBySwatchValueKey[getSwatchValueKey(value)],
            )
        },
    )
}

private fun getSwatchValueKey(value: String): String = VariationNameNormalizer.canonicalize(value.trim()).lowercase()
