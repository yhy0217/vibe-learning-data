package com.faire.brand.promos

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_PROMO_COLLECTION
import com.faire.common.TokenType.RETAILER
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

@Singleton
internal class LayoutAbandonedCartExpiryProvider @Inject constructor(
    private val dataLoader: LayoutBrandPromoCollectionFilteringServiceDataLoader,
) : AbandonedCartExpiryProvider {
    override fun getExpiry(
        retailerToken: Token<RETAILER>,
        collectionToken: Token<BRAND_PROMO_COLLECTION>,
    ): DateTime? {
        return dataLoader.getExpiryForCollection(retailerToken, collectionToken)
    }
}
