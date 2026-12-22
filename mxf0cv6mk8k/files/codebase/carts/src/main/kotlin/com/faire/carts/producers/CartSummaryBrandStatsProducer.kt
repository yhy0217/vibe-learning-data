package com.faire.carts.producers

import com.faire.brand.BrandMinimums.BrandMinimumsRetailer
import com.faire.brand.promos.BrandProductPromoPriceCalculator
import com.faire.carts.producers.PaginatedBrandCartsProducer.PaginatedBrandCartsData
import com.faire.carts.producers.qualifiers.AutoRemovedCartItems
import com.faire.carts.producers.qualifiers.PositiveQuantityBrandStats
import com.faire.carts.v2.BrandStats
import com.faire.carts.v2.CartBrand
import com.faire.carts.v2.cart_summary.qualifiers.CartSummaryIsFbfBenefitBrandsAboveMinimum
import com.faire.carts.v2.cart_summary.qualifiers.CartSummaryMinimumAmountByBrandToken
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.brandToken
import com.faire.core.session.CurrentUser
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.CartItemWithoutProductFields
import com.faire.proto.data.FaireMoney
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

@Singleton
@TagProductArea(ProductArea.CART)
internal class CartSummaryBrandStatsProducer @Inject constructor(
    private val cartSummaryBrandStatsResolver: CartSummaryBrandStatsResolver,
) : Producer {
    @Produces
    fun produces(
        @PositiveQuantityBrandStats positiveQuantityBrandStats: Map<Token<BRAND>, BrandStats>,
        paginatedBrandCartsData: PaginatedBrandCartsData,
        @AutoRemovedCartItems autoRemovedCartItems: List<CartItemWithoutProductFields>,
        cartBrands: Map<Token<BRAND>, CartBrand>,
        brandProductPromoPriceCalculator: BrandProductPromoPriceCalculator?,
        brandMinimumsRetailer: BrandMinimumsRetailer?,
        @CurrentUser currencyUnit: CurrencyUnit,
        @CartSummaryMinimumAmountByBrandToken minimumAmountByBrandToken: Map<Token<BRAND>, FaireMoney>,
        @CartSummaryIsFbfBenefitBrandsAboveMinimum isFbfBenefitBrandsAboveMinimum: Boolean,
    ): Map<Token<BRAND>, BrandStats> {
        val autoRemovedBrandTokens = autoRemovedCartItems.mapToSet { it.brandToken }
        val brandCarts = paginatedBrandCartsData.brandCarts.map { it.brandCart!! }
        val autoRemovedOnlyBrandCarts = brandCarts
            .filter { brandCart ->
                val brandToken = brandCart.brandToken!!.toToken<BRAND>()
                brandToken in autoRemovedBrandTokens && brandToken !in positiveQuantityBrandStats
            }
            .map { it.copy(items = listOf()) }

        val autoRemovedOnlyBrandStats = cartSummaryBrandStatsResolver.resolve(
            brandCarts = autoRemovedOnlyBrandCarts,
            cartBrands = cartBrands,
            brandProductPromoPriceCalculator = brandProductPromoPriceCalculator,
            brandMinimumsRetailer = brandMinimumsRetailer,
            currencyUnit = currencyUnit,
            minimumAmountByBrandToken = minimumAmountByBrandToken,
            isFbfBenefitBrandsAboveMinimum = isFbfBenefitBrandsAboveMinimum,
        )

        return brandCarts.mapNotNull { brandCart ->
            val brandToken = brandCart.brandToken!!.toToken<BRAND>()
            val brandStats = positiveQuantityBrandStats[brandToken] ?: autoRemovedOnlyBrandStats[brandToken]
            brandStats?.let { brandToken to it }
        }.toMap()
    }
}
