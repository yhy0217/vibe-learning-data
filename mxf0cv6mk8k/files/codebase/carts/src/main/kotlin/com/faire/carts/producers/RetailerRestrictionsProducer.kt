package com.faire.carts.producers

import com.faire.carts.v2.CartBrand
import com.faire.carts.v2.CartProductForCartRetrieval
import com.faire.carts.v2.CartRetailer
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapNotNullValues
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.carts.BrandCart
import com.faire.restricted_products.RetailerRestrictionFetcher
import com.faire.restricted_products.TaxonomyRestrictionValueV3
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.CART)
internal class RetailerRestrictionsProducer @Inject internal constructor(
    private val retailerRestrictionFetcher: RetailerRestrictionFetcher,
) : Producer {
    @Produces
    fun produces(
        cartRetailer: CartRetailer,
        cartBrands: Map<Token<BRAND>, CartBrand>,
        brandCarts: List<BrandCart>,
        cartProducts: Map<Token<PRODUCT>, CartProductForCartRetrieval>,
    ): Map<Token<BRAND>, List<TaxonomyRestrictionValueV3>> {
        val brandTokensToCountries = cartBrands.mapValues { (_, cartBrand) ->
            cartBrand.toBrandTaxInformation().taxableCountry
        }

        return retailerRestrictionFetcher.getRetailerRestrictionsByBrand(
            brandTokensToCartItems = brandCarts.associate { brandCart ->
                val brandToken = brandCart.brandToken!!.toToken<BRAND>()
                brandToken to brandCart.items
            },
            brandTokensToCountries = brandTokensToCountries,
            toCountry = cartRetailer.toRetailerTaxInformation().taxableCountry,
            productTokensToTaxonomyTokens = cartProducts.mapNotNullValues { (_, product) ->
                product.taxonomyTypeToken
            },
        )
    }
}
