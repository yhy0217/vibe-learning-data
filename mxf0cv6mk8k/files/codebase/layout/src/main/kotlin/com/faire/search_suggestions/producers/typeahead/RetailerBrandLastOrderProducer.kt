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
import org.joda.time.DateTime

/**
 * Wrapper type for last order dates to distinguish from other maps in the producer graph.
 */
internal data class BrandLastOrderDates(
    val dates: Map<Token<BRAND>, DateTime>,
)

/**
 * Producer that fetches the last order date for each brand the retailer has ordered from.
 */
@Singleton
internal class RetailerBrandLastOrderProducer @Inject constructor(
    private val retailerBrandLastOrderFetcher: RetailerBrandLastOrderFetcher,
) : Producer {
    @Produces
    fun produce(
        sessionData: SessionData?,
        @TypeaheadMetadataBrands brands: Map<Token<BRAND>, LayoutBrand>,
        @NeedsBrandMetadata needsBrandMetadata: Boolean,
    ): BrandLastOrderDates {
        if (!needsBrandMetadata) return BrandLastOrderDates(mapOf())
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionData)
            ?: return BrandLastOrderDates(mapOf())
        if (brands.isEmpty()) {
            return BrandLastOrderDates(mapOf())
        }

        return BrandLastOrderDates(
            retailerBrandLastOrderFetcher.getLastOrderDates(
                retailerSessionData.retailerToken,
                brands.keys,
            ),
        )
    }
}
