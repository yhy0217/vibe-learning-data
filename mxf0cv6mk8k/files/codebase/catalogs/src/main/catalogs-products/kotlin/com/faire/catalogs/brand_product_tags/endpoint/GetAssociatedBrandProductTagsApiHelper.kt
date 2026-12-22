package com.faire.catalogs.brand_product_tags.endpoint

import com.faire.catalogs.brand.api.ProductApiAuthorizationHelper
import com.faire.catalogs.brand_product_tags.service.BrandProductTagManager
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.proto.data.GetAssociatedBrandProductTagsResponse
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Provides common API level functionality for get all associated brand product tags
 */
@Singleton
internal class GetAssociatedBrandProductTagsApiHelper @Inject internal constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val brandProductTagManager: BrandProductTagManager,
    private val authorizationHelper: ProductApiAuthorizationHelper,
) {
    fun getAssociatedBrandProductTags(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
    ): GetAssociatedBrandProductTagsResponse {
        val session = sessionDataProvider.getOrThrow()
        if (brandToken != session.brandOrEditAsBrandToken) {
            throw SessionData.sessionException()
        }

        authorizationHelper.checkCallerAccessToProduct(productToken, session)

        return GetAssociatedBrandProductTagsResponse(
            brandProductTags = brandProductTagManager.getAssociatedBrandProductTags(
                brandToken = brandToken,
                productToken = productToken,
            ),
        )
    }
}
