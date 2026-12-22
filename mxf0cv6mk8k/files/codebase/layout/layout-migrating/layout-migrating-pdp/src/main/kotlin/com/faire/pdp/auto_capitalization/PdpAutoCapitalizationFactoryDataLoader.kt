package com.faire.pdp.auto_capitalization

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.product.AutoCapitalizationFactory
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class PdpAutoCapitalizationFactoryDataLoader @Inject internal constructor() :
    AutoCapitalizationFactory.DataLoader<PdpAutoCapitalizationFactoryDataLoader.ProductData> {
    override fun loadProductContexts(
        products: Set<ProductData>,
        retailerToken: Token<RETAILER>?,
        shouldLoadDescription: Boolean,
    ): Map<Token<PRODUCT>, AutoCapitalizationFactory.ProductContext> {
        val product = products.singleOrNull() ?: return mapOf()

        return mapOf(
            product.productToken to AutoCapitalizationFactory.ProductContext(
                name = product.productName,
                brandName = product.brandName,
                description = product.productDescription,
                oldName = product.replacedName,
                oldDescription = product.replacedDescription,
            ),
        )
    }

    data class ProductData(
        val productToken: Token<PRODUCT>,
        val productName: String,
        val productDescription: String?,
        val replacedName: String?,
        val replacedDescription: String?,
        val brandName: String,
    )
}
