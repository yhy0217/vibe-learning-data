package com.faire.carts.producers

import com.faire.carts.AllCartDisclaimers
import com.faire.carts.producers.qualifiers.BrandCartCheckoutDisclaimer
import com.faire.carts.producers.qualifiers.CheckoutableBrandCarts
import com.faire.carts.v2.CartBrand
import com.faire.carts.v2.CartProductForCartRetrieval
import com.faire.carts.v2.CartRetailer
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.PRODUCT
import com.faire.common.addIfNotNull
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.CurrentUser
import com.faire.core.time.Clock
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.carts.BrandCart
import com.faire.proto.data.CartItem
import com.faire.proto.data.Disclaimer
import com.faire.restricted_products.AlcoholProductRetailer
import com.faire.restricted_products.AlcoholProductUtils.AlcoholProductUtilsProduct
import com.faire.restricted_products.AlcoholSalesDisclaimerGenerator
import com.faire.restricted_products.TaxonomyRestrictionValueV3
import com.faire.retailers.restrictions.CartRetailerRestrictionsDisclaimerGenerator
import com.faire.taxes.BrandTaxInformation
import com.faire.taxes.CartTaxDisclaimerGenerator
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

@Singleton
@TagProductArea(ProductArea.CART)
internal class DisclaimersProducer @Inject internal constructor(
    private val cartTaxDisclaimerGenerator: CartTaxDisclaimerGenerator,
    private val cartRetailerRestrictionsDisclaimerGenerator: CartRetailerRestrictionsDisclaimerGenerator,
    private val alcoholSalesDisclaimerGenerator: AlcoholSalesDisclaimerGenerator,
    private val clock: Clock,
) : Producer {
    @Produces
    fun produces(
        cartRetailer: CartRetailer,
        @CheckoutableBrandCarts brandCarts: List<BrandCart>,
        cartBrands: Map<Token<BRAND>, CartBrand>,
        cartProducts: Map<Token<PRODUCT>, CartProductForCartRetrieval>,
        taxonomyRestrictionsByBrandToken: Map<Token<BRAND>, List<TaxonomyRestrictionValueV3>>,
        @CurrentUser currencyUnit: CurrencyUnit,
        @BrandCartCheckoutDisclaimer checkoutDisclaimerByBrandCartToken:
        Map<Token<BRAND_CART>, Disclaimer>,
    ): Map<Token<BRAND>, AllCartDisclaimers> {
        return brandCarts.associate { brandCart ->
            val brandCartToken = brandCart.token!!.toToken<BRAND_CART>()
            val brandToken = brandCart.brandToken!!.toToken<BRAND>()
            val brand = cartBrands.getValue(brandToken)

            brandToken to buildDisclaimers(
                retailer = cartRetailer,
                brandTaxInformation = brand.toBrandTaxInformation(),
                cartItems = brandCart.items,
                currency = currencyUnit,
                products = cartProducts,
                taxonomyRestrictions = taxonomyRestrictionsByBrandToken[brandToken] ?: listOf(),
                checkoutDisclaimer = checkoutDisclaimerByBrandCartToken[brandCartToken],
            )
        }
    }

    private fun buildDisclaimers(
        retailer: CartRetailer,
        brandTaxInformation: BrandTaxInformation,
        cartItems: List<CartItem>,
        currency: CurrencyUnit,
        products: Map<Token<PRODUCT>, CartProductForCartRetrieval>,
        taxonomyRestrictions: List<TaxonomyRestrictionValueV3>,
        checkoutDisclaimer: Disclaimer?,
    ): AllCartDisclaimers {
        val retailerTaxInformation = retailer.toRetailerTaxInformation()
        val fullCartDisclaimers = mutableListOf<Disclaimer>()
        val checkoutDisclaimers = mutableListOf<Disclaimer>()

        fullCartDisclaimers.addIfNotNull(checkoutDisclaimer)

        val taxDisclaimer = cartTaxDisclaimerGenerator.getDisclaimer(
            retailerTaxInformation,
            brandTaxInformation,
            clock.currentDateTime(),
        )
        fullCartDisclaimers.addIfNotNull(taxDisclaimer)
        checkoutDisclaimers.addIfNotNull(taxDisclaimer)

        val destinationCountry = retailerTaxInformation.taxableCountry

        val restrictionsDisclaimer = cartRetailerRestrictionsDisclaimerGenerator.getDisclaimer(
            destinationCountry = destinationCountry,
            currency = currency,
            taxonomyRestrictions = taxonomyRestrictions,
        )
        fullCartDisclaimers.addIfNotNull(restrictionsDisclaimer)
        checkoutDisclaimers.addIfNotNull(restrictionsDisclaimer)

        val productsInBrandCart = cartItems.mapNotNull { products[it.productToken!!.toToken()] }
        val alcoholDisclaimer = alcoholSalesDisclaimerGenerator.getDisclaimerForProducts(
            retailer = AlcoholProductRetailer(
                retailerToken = retailer.token,
                retailerCountry = retailer.country,
            ),
            products = productsInBrandCart.map { it.getAlcoholProductUtilsProduct() }.toTypedArray(),
        )
        fullCartDisclaimers.addIfNotNull(alcoholDisclaimer)

        return AllCartDisclaimers(
            fullCartDisclaimers = fullCartDisclaimers,
            checkoutDisclaimers = checkoutDisclaimers,
        )
    }

    private fun CartProductForCartRetrieval.getAlcoholProductUtilsProduct(): AlcoholProductUtilsProduct {
        return AlcoholProductUtilsProduct(
            productToken = token,
            taxonomyTypeToken = taxonomyTypeToken,
        )
    }
}
