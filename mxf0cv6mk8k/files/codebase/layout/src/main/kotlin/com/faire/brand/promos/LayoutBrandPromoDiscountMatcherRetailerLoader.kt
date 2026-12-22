package com.faire.brand.promos

import com.faire.brand.promos.BrandPromoDescriptions.BrandPromoDescriptionsRetailer
import com.faire.core.inject.ActionScopedOptional
import com.faire.proto.layout.LayoutRetailer
import jakarta.inject.Inject

internal class LayoutBrandPromoDiscountMatcherRetailerLoader @Inject constructor(
    private val layoutRetailerProvider: ActionScopedOptional<LayoutRetailer>,
) : BrandPromoDiscountMatcher.RetailerLoader {
    override fun getBrandPromoDescriptionsRetailerFromSession(): BrandPromoDescriptionsRetailer? {
        return layoutRetailerProvider.getIfInScope()?.let { BrandPromoDescriptionsRetailer.fromLayoutRetailer(it) }
    }
}
