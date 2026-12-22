package com.faire.pdp.margin_flag

import com.faire.brand.promos.BrandProductPromoPriceCalculator
import com.faire.brand.promos.ProductData
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.product.ProductOptionPriceProvider
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import jakarta.inject.Inject
import jakarta.inject.Singleton

/** The option's resolved MSRP and its WSP after any item-level brand promo, in the option's own price currency. */
internal data class GoodMarginFlagPrices(
    val msrp: FaireMoney?,
    val discountedWsp: FaireMoney?,
)

/**
 * Resolves the price pair the PDP shows this retailer: the session's geo-specific price with the PDP's fallbacks,
 * via [ProductOptionPriceProvider], and the active product-level brand promo for the retailer, via
 * [BrandProductPromoPriceCalculator]. Faire program, tiered and minimum-spend discounts are not product-level promos
 * and do not apply. Prices stay in the option's price currency because the margin is a ratio.
 */
@Singleton
internal class GoodMarginFlagOptionPriceResolver @Inject constructor(
    private val brandProductPromoPriceCalculatorFactory: BrandProductPromoPriceCalculator.Factory,
    private val productOptionPriceProvider: ProductOptionPriceProvider,
) {
    fun resolve(product: Product, option: ProductOption, retailerToken: Token<RETAILER>?): GoodMarginFlagPrices {
        val price = productOptionPriceProvider.get(option)
        val msrp = price?.retailPrice
        val wholesalePrice = price?.wholesalePrice
        if (msrp == null || wholesalePrice == null) {
            return GoodMarginFlagPrices(msrp = msrp, discountedWsp = wholesalePrice)
        }
        val productData = ProductData.fromProduct(product)
        val discountedWsp = brandProductPromoPriceCalculatorFactory
            .createForProducts(products = setOf(productData), retailerToken = retailerToken)
            .calculateProductOptionPromoPrice(product = productData, price = wholesalePrice, targetCurrency = null)
            ?.discountedItemPrice
            ?: wholesalePrice
        return GoodMarginFlagPrices(msrp = msrp, discountedWsp = discountedWsp)
    }
}
