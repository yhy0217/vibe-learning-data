package com.faire.catalogs.product_change_history.service

import com.faire.api.ApiException.Companion.notFound
import com.faire.api.ApiException.Companion.unauthorized
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.product.OwningBrandCache
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.PRODUCT_CHANGE_HISTORY)
internal class ProductChangeHistoryAccessValidator @Inject constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val owningBrandCache: OwningBrandCache,
) {

    fun validateUserAccessToProductChangeHistory(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
    ) {
        val sessionData = sessionDataProvider.getOrThrow()

        if (!sessionData.isUserOf(brandToken)) {
            throw unauthorized()
        }

        val owningBrandToken = owningBrandCache.getOwningBrand(productToken)
        if (owningBrandToken != brandToken) {
            throw notFound(entityToken = productToken, message = "Product not found")
        }
    }
}
