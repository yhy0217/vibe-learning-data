package com.faire.layout.retailer_assistant

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.orders.RetailerOrderedBrandsCache
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.Retailer
import jakarta.inject.Inject
import jakarta.inject.Qualifier
import jakarta.inject.Singleton

/**
 * The brands the retailer has ordered from, which decide first-order minimums and first-order free returns.
 */
@Singleton
internal class RetailerAssistantOrderedBrandTokensProducer @Inject constructor(
    private val retailerOrderedBrandsCache: RetailerOrderedBrandsCache,
) : Producer {
    @Produces
    fun produces(retailer: Retailer?): Set<Token<BRAND>> {
        val retailerToken = retailer?.token?.toToken<RETAILER>() ?: return setOf()
        return retailerOrderedBrandsCache.getBrandsOrderedByRetailer(
            retailerToken = retailerToken,
            lastOrderAt = retailer.lastOrderAt,
        )
    }

    @Qualifier
    @Retention(AnnotationRetention.RUNTIME)
    @Target(AnnotationTarget.VALUE_PARAMETER)
    annotation class OrderedBrandTokens
}
