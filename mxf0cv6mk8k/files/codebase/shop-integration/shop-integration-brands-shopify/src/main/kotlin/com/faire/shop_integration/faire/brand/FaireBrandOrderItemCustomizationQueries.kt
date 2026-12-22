package com.faire.shop_integration.faire.brand

import com.faire.common.Token
import com.faire.common.TokenType.ITEM_CUSTOMIZATION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

@TagProductArea(ProductArea.BRAND_SHOPIFY_ORDER_SYNC)
internal object FaireBrandOrderItemCustomizationQueries {
    fun findByTokenOrNull(
        session: ReadSession,
        token: Token<ITEM_CUSTOMIZATION>,
    ): DbFaireBrandOrderItemCustomization? {
        return session.createYawnCriteria(DbFaireBrandOrderItemCustomizationTable) { customizations ->
            addEq(customizations.token, token)
        }.uniqueResult()
    }
}
