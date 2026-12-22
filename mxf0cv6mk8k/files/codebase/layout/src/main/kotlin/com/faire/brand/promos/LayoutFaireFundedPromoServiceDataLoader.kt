package com.faire.brand.promos

import com.faire.address.Country
import com.faire.common.DateTimes
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.cache.WireCache
import com.faire.core.inject.ActionScopedOptional
import com.faire.layout.persistence.DbBrand.Companion.getBrandsByTokens
import com.faire.layout.sessions.CurrentSessionInfo
import com.faire.layout.sessions.RetailerSessionInfo
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutFaireFundedPromoServiceDataLoader @Inject constructor(
    private val currentSessionInfoProvider: ActionScopedOptional<CurrentSessionInfo>,
    private val wireCache: WireCache,
) : FaireFundedPromoService.DataLoader {
    override fun getCurrentSessionRetailer(): FaireFundedPromoService.FaireFundedPromoRetailer? {
        val retailer = currentSessionInfoProvider.getIfInScope() as? RetailerSessionInfo? ?: return null
        return FaireFundedPromoService.FaireFundedPromoRetailer(
            retailerToken = retailer.retailerToken,
            lastOrderAt = retailer.lastOrderAt,
            country = retailer.country,
            hasActiveMembership = retailer.hasActiveMembership,
        )
    }

    override fun getBrands(
        brandTokens: Set<Token<BRAND>>,
    ): List<FaireFundedPromoService.FaireFundedPromoBrand> {
        return wireCache.getBrandsByTokens(brandTokens)
            .values
            .map { brand ->
                FaireFundedPromoService.FaireFundedPromoBrand(
                    brandToken = brand.token!!.toToken(),
                    firstActiveAt = brand.firstActiveAt?.let { DateTimes.fromMillis(it) },
                    numberOfStockists = brand.numberOfStockists,
                    shipsFromCountry = Country.fromIsoCode(brand.shipsFromCountry),
                    basedIn = Country.from(brand.basedInCountry),
                )
            }
    }
}
