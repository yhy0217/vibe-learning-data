package com.faire.shipping.fulfillment.service

import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_PRODUCT_VENDOR_MATCHES
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.shipping.fulfillment.persistence.entities.PrepackRecipe

internal object PrepackInventoryCalculator {
    data class PrepackMatch(
        val vendorMatchToken: Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>,
        val vendorInventoryId: String,
        val prepackRecipe: PrepackRecipe,
    )

    data class LooseOptionMatch(
        val vendorMatchToken: Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>,
        val vendorInventoryId: String,
    )

    data class FilteredPrepacks(
        val valid: List<PrepackMatch>,
        val skipped: List<PrepackMatch>,
    )

    fun filterOverlappingPrepacks(
        prepackMatches: List<PrepackMatch>,
        inventoryItemByVendorInventoryId: Map<String, InventoryItem>,
        inFlightByVendorMatchToken: Map<Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>, FulfillmentInFlightCases>?,
    ): FilteredPrepacks {
        val overlappingOptionTokens = prepackMatches
            .filter { prepackMatch ->
                resolveAvailableUnits(
                    vendorInventoryId = prepackMatch.vendorInventoryId,
                    vendorMatchToken = prepackMatch.vendorMatchToken,
                    inventoryItemByVendorInventoryId = inventoryItemByVendorInventoryId,
                    inFlightByVendorMatchToken = inFlightByVendorMatchToken,
                ) > 0L
            }
            .flatMap { it.prepackRecipe.quantitiesByOption.keys }
            .groupingBy { it }
            .eachCount()
            .filterValues { count -> count > 1 }
            .keys

        if (overlappingOptionTokens.isEmpty()) {
            return FilteredPrepacks(valid = prepackMatches, skipped = listOf())
        }

        val (skipped, valid) = prepackMatches.partition { prepackMatch ->
            prepackMatch.prepackRecipe.quantitiesByOption.keys.any { it in overlappingOptionTokens }
        }
        return FilteredPrepacks(valid = valid, skipped = skipped)
    }

    fun calculateVendorQuantities(
        prepackMatches: List<PrepackMatch>,
        looseMatchesByOptionToken: Map<Token<PRODUCT_OPTION>, LooseOptionMatch>,
        inventoryItemByVendorInventoryId: Map<String, InventoryItem>,
        inFlightByVendorMatchToken: Map<Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>, FulfillmentInFlightCases>?,
        unitMultiplier: Long,
    ): List<FulfillmentSyncVendorQuantity> {
        val prepackAvailableByOptionToken = linkedMapOf<Token<PRODUCT_OPTION>, Long>()
        for (prepackMatch in prepackMatches) {
            val packAvailableUnits = resolveAvailableUnits(
                vendorInventoryId = prepackMatch.vendorInventoryId,
                vendorMatchToken = prepackMatch.vendorMatchToken,
                inventoryItemByVendorInventoryId = inventoryItemByVendorInventoryId,
                inFlightByVendorMatchToken = inFlightByVendorMatchToken,
            )
            for ((optionToken, quantityInRecipe) in prepackMatch.prepackRecipe.quantitiesByOption) {
                prepackAvailableByOptionToken.merge(optionToken, packAvailableUnits * quantityInRecipe, Long::plus)
            }
        }

        return prepackAvailableByOptionToken.map { (optionToken, prepackAvailable) ->
            val looseAvailable = looseMatchesByOptionToken[optionToken]?.let { looseMatch ->
                resolveAvailableUnits(
                    vendorInventoryId = looseMatch.vendorInventoryId,
                    vendorMatchToken = looseMatch.vendorMatchToken,
                    inventoryItemByVendorInventoryId = inventoryItemByVendorInventoryId,
                    inFlightByVendorMatchToken = inFlightByVendorMatchToken,
                )
            } ?: 0L
            FulfillmentSyncVendorQuantity(
                optionToken = optionToken,
                vendorOnHandQuantity = looseAvailable * unitMultiplier + prepackAvailable,
            )
        }
    }

    private fun resolveAvailableUnits(
        vendorInventoryId: String,
        vendorMatchToken: Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>,
        inventoryItemByVendorInventoryId: Map<String, InventoryItem>,
        inFlightByVendorMatchToken: Map<Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>, FulfillmentInFlightCases>?,
    ): Long {
        val inventoryItem = inventoryItemByVendorInventoryId[vendorInventoryId]
        if (inFlightByVendorMatchToken == null) {
            return (inventoryItem?.onHandQuantity ?: 0L).coerceAtLeast(0L)
        }
        val inFlightCases = inFlightByVendorMatchToken[vendorMatchToken] ?: FulfillmentInFlightCases()
        if (inventoryItem == null) {
            return inFlightCases.normalCases.coerceAtLeast(0L)
        }
        return FulfillmentOnHandCasesCalculator.onHandCases(
            inventoryItem = inventoryItem,
            inFlightCases = inFlightCases,
        )
    }
}
