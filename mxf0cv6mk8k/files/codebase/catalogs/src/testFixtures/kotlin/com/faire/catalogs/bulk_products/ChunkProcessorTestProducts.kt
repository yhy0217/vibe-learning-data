package com.faire.catalogs.bulk_products

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.iso3166.ISO3166Alpha3.USA

object ChunkProcessorTestProducts {
    private const val WHOLESALE_PRICE_CENTS = 1000L
    private const val RETAIL_PRICE_CENTS = 2000L

    fun newProduct(brandToken: Token<BRAND>, name: String): Product {
        return Product(
            name = name,
            brandToken = brandToken.id,
            unitMultiplier = 1,
            minOrderQuantity = 1,
            variationMap = ProductVariationMap(),
            options = listOf(
                ProductOption(
                    name = name,
                    prices = listOf(
                        ProductOption.Price(
                            wholesalePrice = FaireMoney(amountCents = WHOLESALE_PRICE_CENTS, currency = "USD"),
                            retailPrice = FaireMoney(amountCents = RETAIL_PRICE_CENTS, currency = "USD"),
                            geoConstraint = GeoConstraint(USA),
                        ),
                    ),
                ),
            ),
        )
    }
}
