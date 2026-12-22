package com.faire.layout_compiler.product_tiles.producers

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.enrichment.products.ProductEnrichmentBatchSizes.RETAILER_PRODUCT_BOARD_TOKENS_PRODUCER_BATCH_SIZE
import com.faire.layout.retailers.ProductBoardMembership
import com.faire.layout.retailers.RetailerBoardDataLoader
import com.faire.layout.retailers.retailerToken
import com.faire.producers.api.Batched
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.layout.LayoutRetailer
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class RetailerProductBoardTokensProducer @Inject internal constructor(
    private val retailerBoardDataLoader: RetailerBoardDataLoader,
) : Producer {
    @Produces
    fun produces(
        @Batched(RETAILER_PRODUCT_BOARD_TOKENS_PRODUCER_BATCH_SIZE)
        productTokens: Set<Token<PRODUCT>>,
        layoutRetailer: LayoutRetailer?,
    ): Map<Token<PRODUCT>, ProductBoardMembership> {
        if (productTokens.isEmpty()) return mapOf()
        val retailerToken = layoutRetailer?.retailerToken() ?: return mapOf()

        return retailerBoardDataLoader.generateProductBoardTokens(
            productTokens = productTokens.toList(),
            retailerToken = retailerToken,
        )
    }
}
