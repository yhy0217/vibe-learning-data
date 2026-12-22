package com.faire.shipping.fulfillment.service.shipbob

import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_PRODUCT_VENDOR_MATCHES
import com.faire.common.TokenType.PRODUCT
import com.faire.shipping.fulfillment.service.FulfillmentCreatePrepackOption

internal object ShipbobPrepackProductResolver {
    const val PACK_SKU_PREFIX = "pack-"
    const val MAX_PREPACK_NAME_LENGTH = 255

    private const val PREPACK_NAME_PREFIX = "Prepack"
    private const val NAME_SEGMENT_DELIMITER = " "

    fun buildPrepackSku(vendorMatchToken: Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>): String =
        "$PACK_SKU_PREFIX${vendorMatchToken.id}"

    fun buildPrepackName(
        productToken: Token<PRODUCT>,
        productName: String,
        sharedVariationLabel: String?,
        sharedSku: String?,
        options: List<FulfillmentCreatePrepackOption>,
    ): String {
        val trimmedProductName = productName.trim().takeIf { it.isNotEmpty() }
        val trimmedSharedSku = sharedSku?.trim()?.takeIf { sku ->
            sku.isNotEmpty() && (trimmedProductName == null || !trimmedProductName.contains(sku, ignoreCase = true))
        }
        val suffixSegments = listOfNotNull(
            sharedVariationLabel?.trim()?.takeIf { it.isNotEmpty() },
            trimmedSharedSku,
            buildSizeRatioSummary(options),
            productToken.id,
        )
        val suffix = suffixSegments.joinToString(NAME_SEGMENT_DELIMITER)
        val fullName = listOfNotNull(
            PREPACK_NAME_PREFIX,
            trimmedProductName,
            suffix,
        ).joinToString(NAME_SEGMENT_DELIMITER)
        if (fullName.length <= MAX_PREPACK_NAME_LENGTH) {
            return fullName
        }

        val prefixAndSuffixLength = PREPACK_NAME_PREFIX.length +
            NAME_SEGMENT_DELIMITER.length +
            suffix.length +
            NAME_SEGMENT_DELIMITER.length
        val availableProductNameLength = MAX_PREPACK_NAME_LENGTH - prefixAndSuffixLength
        if (trimmedProductName != null && availableProductNameLength > 0) {
            val truncatedProductName = trimmedProductName.take(availableProductNameLength).trimEnd()
            if (truncatedProductName.isNotEmpty()) {
                return listOf(PREPACK_NAME_PREFIX, truncatedProductName, suffix).joinToString(NAME_SEGMENT_DELIMITER)
            }
        }

        val withoutProductName = "$PREPACK_NAME_PREFIX$NAME_SEGMENT_DELIMITER$suffix"
        if (withoutProductName.length <= MAX_PREPACK_NAME_LENGTH) {
            return withoutProductName
        }

        val tokenSuffix = "$NAME_SEGMENT_DELIMITER${productToken.id}"
        val prefixBudget = (MAX_PREPACK_NAME_LENGTH - tokenSuffix.length).coerceAtLeast(0)
        return withoutProductName.take(prefixBudget).trimEnd() + tokenSuffix
    }

    fun resolveCustomsWholesalePriceCents(
        options: List<FulfillmentCreatePrepackOption>,
    ): Long? {
        if (options.isEmpty() || options.any { it.wholesalePriceCents == null }) {
            return null
        }
        return options.sumOf { option ->
            option.wholesalePriceCents!! * option.quantityInRecipe
        }
    }

    fun resolveHsTariffCode(
        options: List<FulfillmentCreatePrepackOption>,
    ): String? = options.firstNotNullOfOrNull { option ->
        option.tariffCode?.trim()?.takeIf { it.isNotEmpty() }
    }

    private fun buildSizeRatioSummary(options: List<FulfillmentCreatePrepackOption>): String? {
        if (options.isEmpty()) {
            return null
        }
        val ratio = options.joinToString("-") { it.quantityInRecipe.toString() }
        val sizes = options.mapNotNull { it.sizeLabel?.trim()?.takeIf { label -> label.isNotEmpty() } }
        val sizeRange = when {
            sizes.isEmpty() -> null
            sizes.size == 1 -> sizes.first()
            else -> "${sizes.first()}-${sizes.last()}"
        }
        return if (sizeRange != null) {
            "$ratio; $sizeRange"
        } else {
            ratio
        }
    }
}
