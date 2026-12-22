package com.faire.carts.producers

import com.faire.brand.BrandMinimums.BrandMinimumsRetailer
import com.faire.brand.promos.BrandProductPromoPriceCalculator
import com.faire.carts.producers.qualifiers.BrandsBlockedByExclusivity
import com.faire.carts.producers.qualifiers.CheckoutableBrandCarts
import com.faire.carts.v2.BrandStats
import com.faire.carts.v2.CartBrand
import com.faire.carts.v2.CartBrandStatsCalculator
import com.faire.carts.v2.PreorderMinimumGroupingLoader
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.CurrentUser
import com.faire.producers.api.Dependency
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.carts.BrandCart
import com.faire.proto.data.BrandRestriction
import com.faire.proto.data.FaireMoney
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

/**
 * Producer that calculates brand statistics for cart brands
 */
@Singleton
@TagProductArea(ProductArea.CART)
@Dependency(InactiveShipmentTimesProducer::class)
internal class BrandStatsProducer @Inject constructor(
    private val cartBrandStatsCalculator: CartBrandStatsCalculator,
    private val preorderMinimumGroupingLoader: PreorderMinimumGroupingLoader,
) : Producer {
    @Produces
    fun produces(
        @CheckoutableBrandCarts brandCarts: List<BrandCart>,
        cartBrands: Map<Token<BRAND>, CartBrand>,
        minimumOrderAmountByBrandToken: Map<Token<BRAND>, FaireMoney>,
        brandProductPromoPriceCalculator: BrandProductPromoPriceCalculator?,
        @CurrentUser currencyUnit: CurrencyUnit,
        brandMinimumsRetailer: BrandMinimumsRetailer?,
        @BrandsBlockedByExclusivity blockedBrands: Set<Token<BRAND>>,
        brandRestrictions: Map<Token<BRAND>, Set<BrandRestriction>>,
        inactiveShipmentTimes: InactiveShipmentTimes,
    ): Map<Token<BRAND>, BrandStats> {
        val preorderMinimumGroupings = preorderMinimumGroupingLoader.load(
            brandCarts.map { it.brandToken!!.toToken<BRAND>() },
        )
        return brandCarts.associate { brandCart ->
            val brandToken = brandCart.brandToken!!.toToken<BRAND>()
            val brand = cartBrands.getValue(brandToken)

            brandToken to cartBrandStatsCalculator.getBrandStats(
                retailer = brandMinimumsRetailer,
                brand = brand.toBrandStatsBrand(preorderMinimumGroupings.getValue(brandToken)),
                brandCart = brandCart,
                productPromoPriceCalculator = brandProductPromoPriceCalculator,
                currency = currencyUnit,
                minimumAmountByBrandToken = minimumOrderAmountByBrandToken,
                blockedBrands = blockedBrands,
                brandRestrictions = brandRestrictions[brandToken] ?: setOf(),
                inactiveLastModifiedAtByShipmentKey = inactiveShipmentTimes.lastModifiedAtByBrand[brandToken].orEmpty(),
            )
        }
    }
}
