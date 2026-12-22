package com.faire.catalogs.brand_product_tags.endpoint

import com.faire.catalogs.brand.api.ProductApiAuthorizationHelper
import com.faire.catalogs.brand_product_tags.service.BrandProductTagManager
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PRODUCT_TAG
import com.faire.common.TokenType.PRODUCT
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.proto.data.DeleteBrandProductTagAssociationResponse
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Provides common API level functionality for deleting brand product tags
 */
@Singleton
internal class DeleteBrandProductTagApiHelper @Inject constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val brandProductTagManager: BrandProductTagManager,
    private val authorizationHelper: ProductApiAuthorizationHelper,
) {
    fun deleteBrandProductTag(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        brandProductTagToken: Token<BRAND_PRODUCT_TAG>,
    ): DeleteBrandProductTagAssociationResponse {
        val session = sessionDataProvider.getOrThrow()
        if (brandToken != session.brandOrEditAsBrandToken) {
            throw SessionData.sessionException()
        }

        authorizationHelper.checkCallerAccessToProduct(productToken, session)

        brandProductTagManager.deleteBrandProductTag(
            productToken = productToken,
            brandProductTagToken = brandProductTagToken,
        )

        return DeleteBrandProductTagAssociationResponse()
    }
}
