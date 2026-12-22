package com.faire.catalogs.brand_product_tags.endpoint

import com.faire.catalogs.brand.api.ProductApiAuthorizationHelper
import com.faire.catalogs.brand_product_tags.service.BrandProductTagManager
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.proto.data.GetBrandProductTagsForProductsResponse
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Provides common API level functionality for getting all the associated brand product tags for a list of products.
 */
@Singleton
internal class GetBrandProductTagsForProductsApiHelper @Inject internal constructor(
    private val authorizationHelper: ProductApiAuthorizationHelper,
    private val brandProductTagManager: BrandProductTagManager,
    private val sessionDataProvider: SessionDataProvider,
) {
    fun getBrandProductTagsForProducts(
        brandToken: Token<BRAND>,
        productTokens: List<Token<PRODUCT>>,
    ): GetBrandProductTagsForProductsResponse {
        val session = sessionDataProvider.getOrThrow()
        if (brandToken != session.brandOrEditAsBrandToken) {
            throw SessionData.sessionException()
        }

        authorizationHelper.checkCallerAccessToProducts(brandToken, productTokens)

        return GetBrandProductTagsForProductsResponse(
            productTokensAndTags = brandProductTagManager.getBrandProductTagsForProducts(
                productTokens = productTokens,
            ),
        )
    }
}
