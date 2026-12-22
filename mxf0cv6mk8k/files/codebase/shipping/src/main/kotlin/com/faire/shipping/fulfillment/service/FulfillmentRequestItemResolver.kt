package com.faire.shipping.fulfillment.service

import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_PRODUCT_VENDOR_MATCHES
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.shipping.fulfillment.persistence.entities.PrepackRecipe
import com.faire.shipping.proto.FulfillmentItem.FulfillmentRequestItemType
import org.joda.time.DateTime

internal data class PrepackVendorMatch(
    val vendorMatchToken: Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>,
    val productToken: Token<PRODUCT>,
    val prepackRecipe: PrepackRecipe,
    val lastSyncedAt: DateTime,
    val isDeleted: Boolean = false,
    val vendorInventoryId: String = "",
)

internal data class ResolvedFulfillmentRequestItem(
    val vendorMatchToken: Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>,
    val quantity: Long,
    val itemType: FulfillmentRequestItemType,
)

internal data class PrepackResolutionResult(
    val resolvedPrepackItems: List<ResolvedFulfillmentRequestItem>,
    val looseItems: List<ParsedFulfillmentItem>,
    val unmatchedPrepackItems: List<ParsedFulfillmentItem>,
)

internal object FulfillmentRequestItemResolver {
    private val MATCH_COMPARATOR = compareByDescending<Pair<PrepackVendorMatch, Long>> { it.first.lastSyncedAt.millis }
        .thenBy { it.second }
        .thenBy { it.first.vendorMatchToken.id }

    fun resolvePrepacks(
        fulfillmentItems: List<ParsedFulfillmentItem>,
        prepackMatchesByProductToken: Map<Token<PRODUCT>, List<PrepackVendorMatch>>,
    ): PrepackResolutionResult {
        val looseItems = mutableListOf<ParsedFulfillmentItem>()
        val prepackGroups = linkedMapOf<Token<PREPACK>, MutableList<ParsedFulfillmentItem>>()

        for (item in fulfillmentItems) {
            val collectionToken = item.productCollectionToken
            if (collectionToken != null && item.itemType == FulfillmentRequestItemType.REGULAR) {
                prepackGroups.getOrPut(collectionToken) { mutableListOf() }.add(item)
            } else {
                looseItems.add(item)
            }
        }

        val resolvedQuantities = linkedMapOf<Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>, Long>()
        val unmatchedPrepackItems = mutableListOf<ParsedFulfillmentItem>()

        for (groupItems in prepackGroups.values) {
            val productToken = groupItems.first().productToken
            val bestMatch = productToken
                ?.let { prepackMatchesByProductToken[it] }
                ?.asSequence()
                ?.filterNot { it.isDeleted }
                ?.mapNotNull { candidate ->
                    computePackCount(groupItems, candidate.prepackRecipe)?.let { packCount ->
                        candidate to packCount
                    }
                }
                ?.minWithOrNull(MATCH_COMPARATOR)

            if (bestMatch != null) {
                resolvedQuantities.merge(bestMatch.first.vendorMatchToken, bestMatch.second, Long::plus)
            } else {
                unmatchedPrepackItems.addAll(groupItems)
            }
        }

        val resolvedPrepackItems = resolvedQuantities.map { (vendorMatchToken, quantity) ->
            ResolvedFulfillmentRequestItem(
                vendorMatchToken = vendorMatchToken,
                quantity = quantity,
                itemType = FulfillmentRequestItemType.REGULAR,
            )
        }

        return PrepackResolutionResult(
            resolvedPrepackItems = resolvedPrepackItems,
            looseItems = looseItems,
            unmatchedPrepackItems = unmatchedPrepackItems,
        )
    }

    private fun computePackCount(
        groupItems: List<ParsedFulfillmentItem>,
        recipe: PrepackRecipe,
    ): Long? {
        val groupQuantities = groupItems.associate { it.productOptionToken to it.quantity }
        if (groupQuantities.keys != recipe.quantitiesByOption.keys) {
            return null
        }

        var packCount: Long? = null
        for ((optionToken, recipeQuantity) in recipe.quantitiesByOption) {
            val itemQuantity = groupQuantities.getValue(optionToken)
            if (itemQuantity <= 0L || itemQuantity % recipeQuantity != 0L) {
                return null
            }
            val optionPackCount = itemQuantity / recipeQuantity
            if (packCount == null) {
                packCount = optionPackCount
            } else if (packCount != optionPackCount) {
                return null
            }
        }
        return packCount
    }
}
