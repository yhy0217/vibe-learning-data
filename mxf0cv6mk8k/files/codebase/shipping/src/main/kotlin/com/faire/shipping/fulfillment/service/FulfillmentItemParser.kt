package com.faire.shipping.fulfillment.service

import com.faire.api.requireRequest
import com.faire.api.requireRequestNotNull
import com.faire.common.Token
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toTokenOrNull
import com.faire.shipping.proto.FulfillmentItem
import com.faire.shipping.proto.FulfillmentItem.FulfillmentRequestItemType

internal object FulfillmentItemParser {
    fun parse(fulfillmentItems: List<FulfillmentItem>): List<ParsedFulfillmentItem> {
        val parsedItems = fulfillmentItems.map { item ->
            val productOptionToken = requireRequestNotNull(
                item.productOptionToken?.toTokenOrNull<PRODUCT_OPTION>(),
            ) {
                "Invalid productOptionToken: ${item.productOptionToken}"
            }
            val quantity = requireRequestNotNull(item.quantity) {
                "quantity must not be null"
            }
            val productCollectionToken = item.productCollectionToken?.let { token ->
                requireRequestNotNull(token.toTokenOrNull<PREPACK>()) {
                    "Invalid productCollectionToken: $token"
                }
            }
            val productToken = item.productToken?.let { token ->
                requireRequestNotNull(token.toTokenOrNull<PRODUCT>()) {
                    "Invalid productToken: $token"
                }
            }
            requireRequest(productCollectionToken == null || productToken != null) {
                "productToken is required when productCollectionToken is set"
            }
            ParsedFulfillmentItem(
                productOptionToken = productOptionToken,
                quantity = quantity,
                itemType = item.itemType ?: FulfillmentRequestItemType.REGULAR,
                productCollectionToken = productCollectionToken,
                productToken = productToken,
            )
        }

        val uniqueItemCount = parsedItems.distinctBy {
            Triple(it.productOptionToken, it.itemType, it.productCollectionToken)
        }.size
        requireRequest(uniqueItemCount == parsedItems.size) {
            "Duplicate items for same product option and item type"
        }

        val productTokenByCollection = mutableMapOf<Token<PREPACK>, Token<PRODUCT>>()
        for (item in parsedItems) {
            val collectionToken = item.productCollectionToken ?: continue
            val productToken = item.productToken ?: continue
            val existingProductToken = productTokenByCollection.putIfAbsent(collectionToken, productToken)
            requireRequest(existingProductToken == null || existingProductToken == productToken) {
                "All items for productCollectionToken $collectionToken must share the same productToken"
            }
        }

        return parsedItems
    }
}
