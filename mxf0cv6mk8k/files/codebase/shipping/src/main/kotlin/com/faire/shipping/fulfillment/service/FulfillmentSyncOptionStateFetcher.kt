package com.faire.shipping.fulfillment.service

import com.faire.catalogs.client.CatalogsServiceClient
import com.faire.catalogs.proto.GetProductOptionFulfillmentStrategiesRequest
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy
import jakarta.inject.Inject
import jakarta.inject.Singleton

// Neither endpoint caps the number of option tokens or paginates, so this only keeps request sizes reasonable.
private const val OPTION_TOKEN_CHUNK_SIZE = 250

/** Loads the per-option fulfillment state that the warehouse inventory sync reads from Catalogs. */
@Singleton
internal class FulfillmentSyncOptionStateFetcher @Inject constructor(
    private val catalogsServiceClient: CatalogsServiceClient,
) {
    fun fetchFulfillmentStrategies(
        optionTokens: Collection<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, ProductOptionFulfillmentStrategy> {
        if (optionTokens.isEmpty()) {
            return mapOf()
        }

        return optionTokens
            .chunked(OPTION_TOKEN_CHUNK_SIZE)
            .flatMap { chunk ->
                catalogsServiceClient.getProductOptionFulfillmentStrategies(
                    GetProductOptionFulfillmentStrategiesRequest(
                        productOptionTokens = chunk.map { it.id },
                    ),
                ).fulfillmentStrategies
            }
            .mapNotNull { entry ->
                val optionToken = entry.productOptionToken?.toToken<PRODUCT_OPTION>() ?: return@mapNotNull null
                val strategy = entry.fulfillmentStrategy ?: return@mapNotNull null
                optionToken to strategy
            }
            .toMap()
    }
}
