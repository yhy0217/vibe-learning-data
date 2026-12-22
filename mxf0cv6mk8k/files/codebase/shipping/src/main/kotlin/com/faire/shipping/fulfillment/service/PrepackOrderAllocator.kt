package com.faire.shipping.fulfillment.service

import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_PRODUCT_VENDOR_MATCHES
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.shipping.fulfillment.persistence.entities.PrepackRecipe
import com.faire.shipping.proto.FulfillmentItem.FulfillmentRequestItemType

internal object PrepackOrderAllocator {
    data class FulfillmentRequestItem(
        val vendorMatchToken: Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>,
        val productToken: Token<PRODUCT>,
        val productOptionToken: Token<PRODUCT_OPTION>?,
        val prepackRecipe: PrepackRecipe?,
        val vendorInventoryId: String,
        val quantity: Long,
        val itemType: FulfillmentRequestItemType,
    ) {
        val isPrepack: Boolean
            get() = effectivePrepackRecipe() != null

        fun effectivePrepackRecipe(): PrepackRecipe? {
            return prepackRecipe?.takeIf { itemType == FulfillmentRequestItemType.REGULAR }
        }
    }

    data class AllocatedOrderItem(
        val vendorMatchToken: Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>,
        val productOptionToken: Token<PRODUCT_OPTION>?,
        val isPrepack: Boolean,
        val quantity: Long,
        val itemType: FulfillmentRequestItemType,
    )

    data class AllocationResult(
        val orderItems: List<AllocatedOrderItem>,
        val prepackQuantityUpdates: Map<Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>, Long>,
        val looseQuantityAdditions: Map<Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>, Long>,
        val missingLooseOptionTokens: Set<Token<PRODUCT_OPTION>> = setOf(),
    ) {
        val hasFallback: Boolean
            get() = prepackQuantityUpdates.isNotEmpty()
    }

    fun findOptionTokensNeedingLooseFallback(
        items: List<FulfillmentRequestItem>,
        availablePacksByInventoryId: Map<String, Long>,
    ): Set<Token<PRODUCT_OPTION>> {
        val remainingPacksByInventoryId = initialRemainingPacks(availablePacksByInventoryId)
        val optionTokensNeedingFallback = linkedSetOf<Token<PRODUCT_OPTION>>()

        for (item in items) {
            if (item.quantity <= 0L) continue
            val recipe = item.effectivePrepackRecipe() ?: continue
            val allocatedPacks = allocateAvailablePacks(item, remainingPacksByInventoryId)
            if (allocatedPacks < item.quantity) {
                optionTokensNeedingFallback.addAll(recipe.quantitiesByOption.keys)
            }
        }

        return optionTokensNeedingFallback
    }

    fun allocate(
        items: List<FulfillmentRequestItem>,
        availablePacksByInventoryId: Map<String, Long>,
        looseMatchTokenByOptionToken: Map<Token<PRODUCT_OPTION>, Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>>,
    ): AllocationResult {
        val remainingPacksByInventoryId = initialRemainingPacks(availablePacksByInventoryId)

        val fallbackPrepackMatchTokens = linkedSetOf<Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>>()
        val looseQuantityAdditions = linkedMapOf<Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>, Long>()
        val missingLooseOptionTokens = linkedSetOf<Token<PRODUCT_OPTION>>()

        val orderItemsByMatchAndType = linkedMapOf<
            Pair<Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>, FulfillmentRequestItemType>,
            AllocatedOrderItem,
            >()

        for (item in items) {
            if (item.quantity <= 0L) continue
            val recipe = item.effectivePrepackRecipe()
            if (recipe == null) {
                orderItemsByMatchAndType.mergeOrderItem(
                    AllocatedOrderItem(
                        vendorMatchToken = item.vendorMatchToken,
                        productOptionToken = item.productOptionToken,
                        isPrepack = false,
                        quantity = item.quantity,
                        itemType = item.itemType,
                    ),
                )
                continue
            }

            val allocatedPacks = allocateAvailablePacks(item, remainingPacksByInventoryId)
            val fallbackPacks = item.quantity - allocatedPacks

            if (allocatedPacks > 0L) {
                orderItemsByMatchAndType.mergeOrderItem(
                    AllocatedOrderItem(
                        vendorMatchToken = item.vendorMatchToken,
                        productOptionToken = null,
                        isPrepack = true,
                        quantity = allocatedPacks,
                        itemType = item.itemType,
                    ),
                )
            }

            if (fallbackPacks > 0L) {
                fallbackPrepackMatchTokens.add(item.vendorMatchToken)
                for ((optionToken, unitsPerPack) in recipe.quantitiesByOption) {
                    val looseVendorMatchToken = looseMatchTokenByOptionToken[optionToken]
                    if (looseVendorMatchToken == null) {
                        missingLooseOptionTokens.add(optionToken)
                        continue
                    }
                    val looseUnitsToAdd = fallbackPacks * unitsPerPack
                    looseQuantityAdditions[looseVendorMatchToken] =
                        (looseQuantityAdditions[looseVendorMatchToken] ?: 0L) + looseUnitsToAdd
                    orderItemsByMatchAndType.mergeOrderItem(
                        AllocatedOrderItem(
                            vendorMatchToken = looseVendorMatchToken,
                            productOptionToken = optionToken,
                            isPrepack = false,
                            quantity = looseUnitsToAdd,
                            itemType = FulfillmentRequestItemType.REGULAR,
                        ),
                    )
                }
            }
        }

        if (missingLooseOptionTokens.isNotEmpty()) {
            return AllocationResult(
                orderItems = listOf(),
                prepackQuantityUpdates = mapOf(),
                looseQuantityAdditions = mapOf(),
                missingLooseOptionTokens = missingLooseOptionTokens,
            )
        }

        val prepackQuantityUpdates = fallbackPrepackMatchTokens.associateWith { vendorMatchToken ->
            orderItemsByMatchAndType[vendorMatchToken to FulfillmentRequestItemType.REGULAR]?.quantity ?: 0L
        }

        return AllocationResult(
            orderItems = orderItemsByMatchAndType.values.toList(),
            prepackQuantityUpdates = prepackQuantityUpdates,
            looseQuantityAdditions = looseQuantityAdditions,
        )
    }

    private fun initialRemainingPacks(
        availablePacksByInventoryId: Map<String, Long>,
    ): MutableMap<String, Long> {
        return availablePacksByInventoryId
            .mapValues { (_, availablePacks) -> availablePacks.coerceAtLeast(0L) }
            .toMutableMap()
    }

    private fun allocateAvailablePacks(
        item: FulfillmentRequestItem,
        remainingPacksByInventoryId: MutableMap<String, Long>,
    ): Long {
        val availablePacks = remainingPacksByInventoryId[item.vendorInventoryId] ?: 0L
        val allocatedPacks = minOf(item.quantity, availablePacks)
        remainingPacksByInventoryId[item.vendorInventoryId] = availablePacks - allocatedPacks
        return allocatedPacks
    }
}

private fun MutableMap<
    Pair<Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>, FulfillmentRequestItemType>,
    PrepackOrderAllocator.AllocatedOrderItem,
    >.mergeOrderItem(orderItem: PrepackOrderAllocator.AllocatedOrderItem) {
    val key = orderItem.vendorMatchToken to orderItem.itemType
    val existing = this[key]
    this[key] = if (existing == null) {
        orderItem
    } else {
        existing.copy(quantity = existing.quantity + orderItem.quantity)
    }
}
