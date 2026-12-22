package com.faire.layout_compiler.product_tiles

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.mapNotNullValues
import com.faire.common.toToken
import com.faire.product.AutoCapitalizationFactory
import com.faire.proto.data.LayoutProduct
import com.faire.proto.layout.LayoutBrand
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class WireAutoCapitalizationFactoryDataLoader @Inject internal constructor() :
    AutoCapitalizationFactory.DataLoader<WireAutoCapitalizationFactoryDataLoader.ProductAndBrand> {
    override fun loadProductContexts(
        products: Set<ProductAndBrand>,
        retailerToken: Token<RETAILER>?,
        shouldLoadDescription: Boolean,
    ): Map<Token<PRODUCT>, AutoCapitalizationFactory.ProductContext> {
        val productsMap = products.associate { it.product.token!!.toToken<PRODUCT>() to it.product }
        val brandNames = products.associate { it.brand.token!!.toToken<BRAND>() to it.brand.name!! }
        return productsMap.mapNotNullValues { (_, product) ->
            if (product.name == null) return@mapNotNullValues null

            AutoCapitalizationFactory.ProductContext(
                name = product.name!!,
                description = product.description,
                brandName = brandNames.getValue(product.brandToken!!.toToken()),
                oldName = null,
                oldDescription = null,
            )
        }
    }

    data class ProductAndBrand(
        val product: LayoutProduct,
        val brand: LayoutBrand,
    )
}
