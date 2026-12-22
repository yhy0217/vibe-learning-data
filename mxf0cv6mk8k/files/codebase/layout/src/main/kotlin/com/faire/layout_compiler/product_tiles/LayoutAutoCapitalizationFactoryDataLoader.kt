package com.faire.layout_compiler.product_tiles

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.mapNotNullValues
import com.faire.common.toToken
import com.faire.layout.persistence.LocalizedProductDataProvider.LocalizedData
import com.faire.product.AutoCapitalizationFactory
import com.faire.proto.data.LayoutProduct
import com.faire.proto.layout.LayoutBrand
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class LayoutAutoCapitalizationFactoryDataLoader @Inject internal constructor() :
    AutoCapitalizationFactory.DataLoader<LayoutAutoCapitalizationFactoryDataLoader.ProductAndBrand> {
    override fun loadProductContexts(
        products: Set<ProductAndBrand>,
        retailerToken: Token<RETAILER>?,
        shouldLoadDescription: Boolean,
    ): Map<Token<PRODUCT>, AutoCapitalizationFactory.ProductContext> {
        val productsByToken = products.associateBy { it.product.token!!.toToken<PRODUCT>() }

        return productsByToken.mapNotNullValues { (_, productAndBrand) ->
            val productName = productAndBrand.productLocalizedData?.name
                ?: productAndBrand.product.name
                ?: productAndBrand.product.machineTranslatedEnglishName
                ?: return@mapNotNullValues null

            AutoCapitalizationFactory.ProductContext(
                name = productName,
                description = productAndBrand.productLocalizedData?.description,
                brandName = productAndBrand.brand.name ?: "",
                oldName = null,
                oldDescription = null,
            )
        }
    }

    data class ProductAndBrand(
        val product: LayoutProduct,
        val productLocalizedData: LocalizedData?,
        val brand: LayoutBrand,
    )
}
