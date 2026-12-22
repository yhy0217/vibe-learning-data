package com.faire.catalogs.bulk_products.service

import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Helper class for sorting product options based on their variation map order.
 * This ensures consistent ordering across different export formats (XLSX, CSV, etc.)
 * and prevents options from appearing in random/non-deterministic order, especially for draft products.
 */
@Singleton
internal class ProductOptionSorter @Inject constructor() {

    /**
     * Returns product options sorted by their variation map order to ensure consistent export ordering.
     * If the product has no variation map or the setting is disabled, returns options in their original order.
     *
     * This is already called by [ProductRowWriter] which has a stable adoption of this sorting strategy
     */
    fun sortedOptionsByVariationMapOrder(product: Product): List<ProductOption> {
        if (product.variationMap == null) {
            return product.options
        }

        return product.options.sortedWith(productOptionsComparator(getVariationIndexMap(product)))
    }

    /**
     * Returns product options sorted by their variation map order.
     * Delegates to [sortedOptionsByVariationMapOrder].
     *
     * This will be called by [BulkProductsExportGenerator]
     */
    fun sortedOptionsByVariationMapOrderIfEnabled(product: Product): List<ProductOption> {
        return sortedOptionsByVariationMapOrder(product)
    }

    /**
     * Creates a comparator that sorts product options based on their variation values
     * according to the order defined in the product's variation map.
     */
    private fun productOptionsComparator(
        variationIndexMap: Map<String, Map<String, Int>>,
    ): Comparator<ProductOption> = Comparator<ProductOption> { optionA, optionB ->
        for (i in 0 until minOf(optionA.variations.size, optionB.variations.size)) {
            val variationA = optionA.variations[i]
            val variationB = optionB.variations[i]

            val indexA = variationIndexMap[variationA.name]?.get(variationA.value_)
            val indexB = variationIndexMap[variationB.name]?.get(variationB.value_)

            when {
                indexA == null && indexB == null -> return@Comparator 0
                indexA == null -> return@Comparator -1
                indexB == null -> return@Comparator 1
                indexA != indexB -> return@Comparator indexA - indexB
                // else continue to next variation
            }
        }
        return@Comparator optionA.variations.size - optionB.variations.size
    }

    /**
     * Returns a "variation index map" which maps variation entry name and value to order index
     * within that variation's values.
     *
     * Example: For a product with the following variation map:
     * ```
     * variation_map {
     *   entries {
     *     name: "Size"
     *     values: ["S", "M", "L"]
     *   }
     *   entries {
     *     name: "Color"
     *     values: ["Red", "Blue", "Green"]
     *   }
     * }
     * ```
     *
     * Returns:
     * ```
     * {
     *   "Size": {
     *     "S": 0,
     *     "M": 1,
     *     "L": 2,
     *   },
     *   "Color": {
     *     "Red": 0,
     *     "Blue": 1,
     *     "Green": 2,
     *   }
     * }
     * ```
     */
    private fun getVariationIndexMap(product: Product): Map<String, Map<String, Int>> {
        val map = mutableMapOf<String, MutableMap<String, Int>>()
        for (entry in product.variationMap!!.entries) {
            for ((i, value) in entry.values.withIndex()) {
                val mapEntry = map.getOrElse(entry.name!!, { mutableMapOf() })
                mapEntry[value] = i
                map[entry.name!!] = mapEntry
            }
        }

        return map.toMap()
    }
}
