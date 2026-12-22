package com.faire.carts.producers

import com.faire.brand.BrandMinimums.BrandMinimumsRetailer
import com.faire.brand.promos.BrandProductPromoPriceCalculator
import com.faire.carts.v2.BrandStats
import com.faire.carts.v2.CartBrand
import com.faire.carts.v2.cart_summary.qualifiers.CartSummaryIsFbfBenefitBrandsAboveMinimum
import com.faire.carts.v2.cart_summary.qualifiers.CartSummaryMinimumAmountByBrandToken
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.CurrentUser
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.carts.BrandCart
import com.faire.proto.data.FaireMoney
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

@Singleton
@TagProductArea(ProductArea.CART)
internal class CartSummaryPositiveQuantityBrandStatsProducer @Inject constructor(
    private val cartSummaryBrandStatsResolver: CartSummaryBrandStatsResolver,
) : Producer {
    @Produces
    fun produces(
        brandCarts: List<BrandCart>,
        cartBrands: Map<Token<BRAND>, CartBrand>,
        brandProductPromoPriceCalculator: BrandProductPromoPriceCalculator?,
        brandMinimumsRetailer: BrandMinimumsRetailer?,
        @CurrentUser currencyUnit: CurrencyUnit,
        @CartSummaryMinimumAmountByBrandToken minimumAmountByBrandToken: Map<Token<BRAND>, FaireMoney>,
        @CartSummaryIsFbfBenefitBrandsAboveMinimum isFbfBenefitBrandsAboveMinimum: Boolean,
    ): Map<Token<BRAND>, BrandStats> {
        return cartSummaryBrandStatsResolver.resolve(
            brandCarts = brandCarts,
            cartBrands = cartBrands,
            brandProductPromoPriceCalculator = brandProductPromoPriceCalculator,
            brandMinimumsRetailer = brandMinimumsRetailer,
            currencyUnit = currencyUnit,
            minimumAmountByBrandToken = minimumAmountByBrandToken,
            isFbfBenefitBrandsAboveMinimum = isFbfBenefitBrandsAboveMinimum,
        )
    }
}
