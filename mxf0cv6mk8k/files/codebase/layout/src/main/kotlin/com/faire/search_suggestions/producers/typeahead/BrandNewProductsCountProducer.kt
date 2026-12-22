package com.faire.search_suggestions.producers.typeahead

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.layout.LayoutBrand
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Wrapper type for new products counts to distinguish from order counts in the producer graph.
 */
internal data class BrandNewProductsCounts(
    val counts: Map<Token<BRAND>, Long>,
)

/**
 * Producer that fetches new products counts for brands within a fixed 30-day window.
 * Only runs when [NeedsBrandMetadata] is true.
 */
@Singleton
internal class BrandNewProductsCountProducer @Inject constructor(
    private val brandNewProductsCountFetcher: BrandNewProductsCountFetcher,
) : Producer {
    @Produces
    fun produce(
        sessionData: SessionData?,
        @TypeaheadMetadataBrands brands: Map<Token<BRAND>, LayoutBrand>,
        @NeedsBrandMetadata needsBrandMetadata: Boolean,
    ): BrandNewProductsCounts {
        if (!needsBrandMetadata) return BrandNewProductsCounts(mapOf())
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionData)
            ?: return BrandNewProductsCounts(mapOf())
        if (brands.isEmpty()) {
            return BrandNewProductsCounts(mapOf())
        }

        return BrandNewProductsCounts(brandNewProductsCountFetcher.getNewProductsCountsFixed30Days(brands.keys))
    }
}
