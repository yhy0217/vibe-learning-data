package com.faire.recommendations.recommenders

import com.faire.brand.ActiveLayoutBrandsCache
import com.faire.brand.cache.BrandsCache
import com.faire.brand.restrictions.BrandRestrictions
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.cache.WireCache
import com.faire.layout.persistence.DbRetailer.Companion.getRetailer
import com.faire.layout.restrictions.fromLayoutBrand
import com.faire.layout.retailers.bestAddressCountry
import com.faire.layout.retailers.bestAddressState
import com.faire.layout.retailers.country
import com.faire.layout.retailers.isFaireEmployeeRetailer
import com.faire.layout.retailers.lastOrderedAt
import com.faire.layout.retailers.retailerToken
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutLightFMInternalRecommender @Inject constructor(
    private val brandRestrictions: BrandRestrictions,
    private val wireCache: WireCache,
    private val activeLayoutBrandsCache: ActiveLayoutBrandsCache,
    private val brandsCache: BrandsCache,
) : LightFMInternalRecommender() {
    override fun filterBrandTokens(
        brandTokens: List<Token<BRAND>>,
        retailerToken: Token<RETAILER>,
    ): List<Token<BRAND>> {
        if (brandTokens.isEmpty()) return listOf()

        val layoutBrands = activeLayoutBrandsCache.getLayoutBrands(brandTokens.toSet(), useBestEffort = true)
        if (layoutBrands.isEmpty()) {
            return listOf()
        }

        val wireRetailer = wireCache.getRetailer(retailerToken)
        val brandRestrictionsRetailer = BrandRestrictions.BrandRestrictionsRetailer(
            token = wireRetailer?.retailerToken(),
            bestAddressState = wireRetailer?.bestAddressState(),
            bestAddressCountry = wireRetailer?.bestAddressCountry(),
            country = wireRetailer?.country(),
            onlineOnly = wireRetailer?.isOnlineOnly,
            socialSeller = wireRetailer?.isSocialSeller,
            isReseller = wireRetailer?.isReseller,
            lastOrderAt = wireRetailer?.lastOrderedAt(),
            isConfirmedFaireEmployeeRetailer = wireRetailer?.identityConfirmed == true &&
                wireRetailer.isFaireEmployeeRetailer(),
        )

        val availableBrandTokens = brandsCache.filterAvailableBrandTokens(layoutBrands.keys)

        return brandTokens
            .asSequence()
            .filter { it in layoutBrands.keys }
            .filter { it in availableBrandTokens }
            .filterNot { brandToken ->
                val layoutBrand = layoutBrands.getValue(brandToken)
                brandRestrictions.isBrandForbidden(
                    BrandRestrictions.BrandRestrictionsBrand.fromLayoutBrand(layoutBrand),
                    brandRestrictionsRetailer,
                )
            }
            .toList()
    }
}
