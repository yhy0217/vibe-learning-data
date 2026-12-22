package com.faire.shop_integration.faire.brand

import com.faire.common.Token
import com.faire.common.TokenType.ORDER_ITEM
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

@TagProductArea(ProductArea.BRAND_SHOPIFY_ORDER_SYNC)
internal object FaireBrandOrderItemQueries {
    fun findByTokens(
        session: ReadSession,
        dbFaireBrandOrder: DbFaireBrandOrder,
        tokens: Collection<Token<ORDER_ITEM>>,
    ): List<DbFaireBrandOrderItem> {
        return session.createYawnCriteria(DbFaireBrandOrderItemTable) { orderItems ->
            addEq(orderItems.brand_order, dbFaireBrandOrder.id)
            addIn(orderItems.token, tokens)
        }.list()
    }
}
