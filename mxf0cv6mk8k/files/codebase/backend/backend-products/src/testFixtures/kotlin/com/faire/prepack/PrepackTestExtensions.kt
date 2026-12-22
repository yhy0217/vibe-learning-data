package com.faire.prepack

import com.faire.prepack.ProductCollectionDatabaseConstants.EN_DASH
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCollection

/**
 * Generates a prepack structure description in the exact format expected by tests and PrePackStandaloneUtils.
 * Format: "quantity1–quantity2–quantity3; firstSize–lastSize"
 * For mapOf("S" to 1, "M" to 2, "L" to 2, "XL" to 1) -> "1–2–2–1; S–XL"
 */
fun ProductCollection.generatePrepackDescription(
    product: Product,
): String {
    val productOptionToPrepackItem = product.options
        .associateWith { option ->
            this.items.firstOrNull { it.productOptionToken == option.token }
        }

    val sizeVariations = productOptionToPrepackItem
        .filterValues { it != null }
        .keys.associate { option ->
            val sizeVariation = option.variations.first { it.name!!.lowercase() == "size" }
            sizeVariation.value_!! to productOptionToPrepackItem.getValue(option)!!.quantity!!
        }

    if (sizeVariations.isEmpty()) return "0; empty"

    // Use standard size ordering like the real system
    val standardSizeOrder = listOf("XXS", "XS", "S", "M", "L", "XL", "XXL", "XXXL")
    val sortedSizes = sizeVariations.keys.sortedBy { size ->
        standardSizeOrder.indexOf(size).takeIf { it >= 0 } ?: Int.MAX_VALUE
    }

    val quantities = sortedSizes.map { sizeVariations[it] }.joinToString(EN_DASH)
    val firstSize = sortedSizes.first()
    val lastSize = sortedSizes.last()

    // Generate the exact format the test expects: "quantities; firstSize–lastSize"
    return "$quantities; $firstSize$EN_DASH$lastSize"
}
