@file:TagProductArea(ProductArea.BRAND_PRODUCT_TAGS)

package com.faire.catalogs.brand_product_tags.endpoint

import com.faire.catalogs.brand.api.ProductApiAuthorizationHelper
import com.faire.catalogs.brand_product_tags.service.BrandProductTagManager
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.proto.data.CreateBrandProductTagRequest
import com.faire.proto.data.CreateBrandProductTagResponse
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Provides common API level functionality for creating brand product tags
 */
@Singleton
internal class CreateBrandProductTagApiHelper @Inject constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val brandProductTagManager: BrandProductTagManager,
    private val authorizationHelper: ProductApiAuthorizationHelper,
) {
    fun createBrandProductTag(
        productToken: Token<PRODUCT>,
        brandToken: Token<BRAND>,
        request: CreateBrandProductTagRequest,
    ): CreateBrandProductTagResponse {
        val session = sessionDataProvider.getOrThrow()
        if (brandToken != session.brandOrEditAsBrandToken) {
            throw SessionData.sessionException()
        }

        authorizationHelper.checkCallerAccessToProduct(productToken, session)

        return CreateBrandProductTagResponse(
            brandProductTagManager.createBrandProductTag(
                brandToken = brandToken,
                productToken = productToken,
                tagNames = request.tagNames,
            ),
        )
    }
}
