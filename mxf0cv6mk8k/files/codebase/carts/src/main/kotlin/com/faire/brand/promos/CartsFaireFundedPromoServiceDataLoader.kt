package com.faire.brand.promos

import com.faire.carts.sessions.CurrentSessionInfo
import com.faire.carts.sessions.RetailerSessionInfo
import com.faire.carts.v2.CartBrandLoader
import com.faire.common.DateTimes
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.inject.ActionScopedOptional
import datadog.trace.api.Trace
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CartsFaireFundedPromoServiceDataLoader @Inject constructor(
    private val currentSessionInfoProvider: ActionScopedOptional<CurrentSessionInfo>,
    private val cartBrandLoader: CartBrandLoader,
) : FaireFundedPromoService.DataLoader {
    override fun getCurrentSessionRetailer(): FaireFundedPromoService.FaireFundedPromoRetailer? {
        val retailer = (currentSessionInfoProvider.getIfInScope() as? RetailerSessionInfo?)?.retailer
            ?: return null
        return FaireFundedPromoService.FaireFundedPromoRetailer(
            retailerToken = retailer.token,
            lastOrderAt = retailer.lastOrderAt?.let { DateTimes.fromMillis(it) },
            country = retailer.country,
            hasActiveMembership = retailer.hasActiveInsiderMembership(),
        )
    }

    @Trace
    override fun getBrands(
        brandTokens: Set<Token<BRAND>>,
    ): List<FaireFundedPromoService.FaireFundedPromoBrand> {
        val brands = cartBrandLoader.loadCartBrands(brandTokens, allowStale = true)
        return brands.map { (_, brand) -> brand.toFaireFundedPromoBrand() }
    }
}
