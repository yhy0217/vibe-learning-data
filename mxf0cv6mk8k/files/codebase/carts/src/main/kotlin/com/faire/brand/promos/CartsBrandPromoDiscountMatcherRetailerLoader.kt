package com.faire.brand.promos

import com.faire.brand.promos.BrandPromoDescriptions.BrandPromoDescriptionsRetailer
import com.faire.carts.sessions.CurrentSessionInfo
import com.faire.carts.sessions.RetailerSessionInfo
import com.faire.core.inject.ActionScopedOptional
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CartsBrandPromoDiscountMatcherRetailerLoader @Inject constructor(
    private val currentSessionInfoProvider: ActionScopedOptional<CurrentSessionInfo>,
) : BrandPromoDiscountMatcher.RetailerLoader {
    override fun getBrandPromoDescriptionsRetailerFromSession(): BrandPromoDescriptionsRetailer? {
        val retailer = (currentSessionInfoProvider.getIfInScope() as? RetailerSessionInfo)?.retailer
        return retailer?.toBrandPromoDescriptionsRetailer()
    }
}
