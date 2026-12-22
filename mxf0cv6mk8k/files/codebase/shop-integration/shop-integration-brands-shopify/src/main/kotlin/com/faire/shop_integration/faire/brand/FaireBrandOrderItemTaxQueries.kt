package com.faire.shop_integration.faire.brand

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria

@TagProductArea(ProductArea.BRAND_SHOPIFY_ORDER_SYNC)
internal object FaireBrandOrderItemTaxQueries {
    fun findOrNull(
        session: WriteSession,
        name: String,
        dbFaireBrandOrderItemId: Id<DbFaireBrandOrderItem>,
    ): DbFaireTaxItem? {
        return session.createYawnCriteria(DbFaireTaxItemTable) { faireTaxItems ->
            addEq(faireTaxItems.faireBrandOrderItem, dbFaireBrandOrderItemId)
            addEq(faireTaxItems.name, name)
        }.uniqueResult()
    }
}
