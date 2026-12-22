package com.faire.layout.retailer_assistant

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.proto.data.BatchFetchRetailerAssistantProductsAndBrandsRequest
import com.faire.proto.data.BatchFetchRetailerAssistantProductsAndBrandsResponse
import com.faire.proto.data.RetailerAssistantBrand
import com.faire.proto.data.RetailerAssistantProduct
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Assembles the batch-fetch response and reports every unreturned requested token as hidden or unknown, in request
 * order.
 */
@Singleton
@RunOnRequestThread
internal class RetailerAssistantResponseProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        request: BatchFetchRetailerAssistantProductsAndBrandsRequest,
        products: List<RetailerAssistantProduct>,
        brandsByToken: Map<Token<BRAND>, RetailerAssistantBrand>,
    ): BatchFetchRetailerAssistantProductsAndBrandsResponse {
        val returnedProductsByToken = products.associateBy { it.productToken!! }
        val returnedBrandsByToken = brandsByToken.mapKeys { (brandToken, _) -> brandToken.id }

        return BatchFetchRetailerAssistantProductsAndBrandsResponse(
            productsByToken = returnedProductsByToken,
            hiddenOrUnknownProductTokens = request.productTokens
                .asSequence()
                .distinct()
                .filterNot { it in returnedProductsByToken }
                .toList(),
            brandsByToken = returnedBrandsByToken,
            hiddenOrUnknownBrandTokens = request.brandTokens
                .asSequence()
                .distinct()
                .filterNot { it in returnedBrandsByToken }
                .toList(),
        )
    }
}
