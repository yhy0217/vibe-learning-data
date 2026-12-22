@file:TagProductArea(ProductArea.PRODUCTS_API)

package com.faire.catalogs.products.service

import com.faire.api.ApiException.Companion.notFound
import com.faire.catalogs.brand.api.ProductApiAuthorizationHelper
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.product.OwningBrandCache
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Implements the logic for authorizing access to products in the product API.
 */
@Singleton
internal class RealProductApiAuthorizationHelper @Inject constructor(
    private val owningBrandCache: OwningBrandCache,
) : ProductApiAuthorizationHelper {
    override fun checkCallerAccessToProduct(
        productToken: Token<PRODUCT>,
        sessionData: SessionData,
    ) {
        val brandToken = owningBrandCache.getOwningBrand(productToken)
        if (!sessionData.isEmployeeOrUserOf(brandToken)) {
            throw notFound(entityToken = productToken, message = "Product not found")
        }
    }

    override fun checkCallerAccessToProducts(
        brandToken: Token<BRAND>,
        productTokens: Collection<Token<PRODUCT>>,
    ) {
        val productTokensNotOwnedByBrand = owningBrandCache.getOwningBrands(productTokens)
            .filter { it.value != brandToken }
            .keys
        if (productTokensNotOwnedByBrand.isNotEmpty()) {
            throw notFound(entityTokens = productTokensNotOwnedByBrand, message = "Products not found")
        }
    }

    override fun checkCallerAccessToAllProducts(
        brandToken: Token<BRAND>,
        productTokens: Collection<Token<PRODUCT>>,
    ) {
        val owningBrands = owningBrandCache.getOwningBrands(productTokens)
        val inaccessibleProduct = productTokens.firstOrNull { owningBrands[it] != brandToken }
        if (inaccessibleProduct != null) {
            throw notFound(entityToken = inaccessibleProduct, message = "Product not found")
        }
    }

    override fun checkCallerAccessToOptions(
        brandToken: Token<BRAND>,
        optionTokens: Collection<Token<PRODUCT_OPTION>>,
    ) {
        val optionTokensNotOwnedByBrand = owningBrandCache.getOwningBrandForOptions(optionTokens)
            .filter { it.value != brandToken }
            .keys
        if (optionTokensNotOwnedByBrand.isNotEmpty()) {
            throw notFound(entityTokens = optionTokensNotOwnedByBrand, message = "Options not found")
        }
    }
}
