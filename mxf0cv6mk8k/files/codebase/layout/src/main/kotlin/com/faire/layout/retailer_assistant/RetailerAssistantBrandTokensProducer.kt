package com.faire.layout.retailer_assistant

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.proto.data.BatchFetchRetailerAssistantProductsAndBrandsRequest
import jakarta.inject.Inject
import jakarta.inject.Qualifier
import jakarta.inject.Singleton

/**
 * The brands to fetch: the brands of the requested products plus the requested brands.
 */
@Singleton
@RunOnRequestThread
internal class RetailerAssistantBrandTokensProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        @ProductBrandTokens productBrandTokens: Set<Token<BRAND>>,
        request: BatchFetchRetailerAssistantProductsAndBrandsRequest,
    ): Set<Token<BRAND>> = productBrandTokens + request.brandTokens.mapToSet { it.toToken<BRAND>() }

    @Qualifier
    @Retention(AnnotationRetention.RUNTIME)
    @Target(AnnotationTarget.VALUE_PARAMETER)
    annotation class ProductBrandTokens
}
