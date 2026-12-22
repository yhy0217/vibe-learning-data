package com.faire.carts.restrictions

import com.faire.brand.restrictions.BrandRestrictions.BrandRestrictionsBrand
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.test.ResettableFake
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class FakePlatformRestrictionCheckerDataLoader @Inject constructor() :
    PlatformRestrictionChecker.DataLoader,
    ResettableFake {
    @Volatile
    var brands: List<BrandRestrictionsBrand> = listOf()

    override fun loadBrandsToCheck(
        retailerToken: Token<RETAILER>,
        brandTokens: List<Token<BRAND>>,
    ): List<BrandRestrictionsBrand> {
        return brands
    }

    override fun reset() {
        brands = listOf()
    }
}
