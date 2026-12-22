package com.faire.shop_integration.faire.brand.entity_resolution

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ENTITY_RESOLUTION_REQUEST
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnProjectedCriteria

@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal object BrandEntityResolutionRequestOptionQueries {
    fun findShopifyVariantIdsByRequestToken(
        session: ReadSession,
        requestToken: Token<BRAND_ENTITY_RESOLUTION_REQUEST>,
        shopifyVariantIds: Collection<Long>,
    ): Set<Long> {
        if (shopifyVariantIds.isEmpty()) return setOf()

        return session.createYawnProjectedCriteria(DbBrandEntityResolutionRequestOptionTable) { requestOptions ->
            addEq(requestOptions.requestToken, requestToken)
            addIn(requestOptions.shopifyVariantId, shopifyVariantIds)
            project(requestOptions.shopifyVariantId)
        }.set()
    }
}
