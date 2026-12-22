package com.faire.search_suggestions.producers.typeahead

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.layout.data_providers.RetailerBrandOrderCountFetcher
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.layout.LayoutBrand
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Producer that fetches order counts for brands.
 * Reusable across different search suggestion graphs.
 */
@Singleton
internal class BrandOrderCountsProducer @Inject constructor(
    private val retailerBrandOrderCountFetcher: RetailerBrandOrderCountFetcher,
) : Producer {
    @Produces
    fun produce(
        retailerToken: Token<RETAILER>,
        brands: Map<Token<BRAND>, LayoutBrand>,
    ): Map<Token<BRAND>, Long> {
        if (brands.isEmpty()) {
            return mapOf()
        }

        return retailerBrandOrderCountFetcher.getOrderCounts(
            retailerToken,
            brands.keys,
        )
    }
}
