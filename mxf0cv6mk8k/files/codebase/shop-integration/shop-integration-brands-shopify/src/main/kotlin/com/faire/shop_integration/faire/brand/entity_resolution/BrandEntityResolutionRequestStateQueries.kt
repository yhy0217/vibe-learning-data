package com.faire.shop_integration.faire.brand.entity_resolution

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ENTITY_RESOLUTION_REQUEST
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal object BrandEntityResolutionRequestStateQueries {
    fun singleOrNullByRequestToken(
        session: ReadSession,
        requestToken: Token<BRAND_ENTITY_RESOLUTION_REQUEST>,
    ): DbBrandEntityResolutionRequestState? {
        return session.createYawnCriteria(DbBrandEntityResolutionRequestStateTable) { states ->
            addEq(states.requestToken, requestToken)
        }.uniqueResult()
    }
}
