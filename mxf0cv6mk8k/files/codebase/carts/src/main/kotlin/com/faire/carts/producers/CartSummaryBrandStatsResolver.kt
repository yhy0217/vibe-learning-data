package com.faire.carts.producers

import com.faire.brand.BrandMinimums.BrandMinimumsRetailer
import com.faire.brand.promos.BrandProductPromoPriceCalculator
import com.faire.carts.v2.BrandStats
import com.faire.carts.v2.CartBrand
import com.faire.carts.v2.CartBrandStatsCalculator
import com.faire.carts.v2.PreorderMinimumGroupingLoader
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.proto.carts.BrandCart
import com.faire.proto.data.FaireMoney
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

@Singleton
internal class CartSummaryBrandStatsResolver @Inject constructor(
    private val cartBrandStatsCalculator: CartBrandStatsCalculator,
    private val preorderMinimumGroupingLoader: PreorderMinimumGroupingLoader,
) {
    fun resolve(
        brandCarts: List<BrandCart>,
        cartBrands: Map<Token<BRAND>, CartBrand>,
        brandProductPromoPriceCalculator: BrandProductPromoPriceCalculator?,
        brandMinimumsRetailer: BrandMinimumsRetailer?,
        currencyUnit: CurrencyUnit,
        minimumAmountByBrandToken: Map<Token<BRAND>, FaireMoney>,
        isFbfBenefitBrandsAboveMinimum: Boolean,
    ): Map<Token<BRAND>, BrandStats> {
        val preorderMinimumGroupings = preorderMinimumGroupingLoader.load(
            brandCarts.mapNotNull { it.brandToken?.toToken<BRAND>() },
        )
        return brandCarts.mapNotNull { brandCart ->
            val brandToken = brandCart.brandToken?.toToken<BRAND>() ?: return@mapNotNull null
            val cartBrand = cartBrands[brandToken] ?: return@mapNotNull null

            brandToken to cartBrandStatsCalculator.getBrandStats(
                retailer = brandMinimumsRetailer,
                brand = cartBrand.toBrandStatsBrand(preorderMinimumGroupings.getValue(brandToken)),
                brandCart = brandCart,
                productPromoPriceCalculator = brandProductPromoPriceCalculator,
                currency = currencyUnit,
                minimumAmountByBrandToken = minimumAmountByBrandToken,
                blockedBrands = setOf(),
                brandRestrictions = setOf(),
                isFbfBenefitBrandsAboveMinimum = isFbfBenefitBrandsAboveMinimum,
            )
        }.toMap()
    }
}
