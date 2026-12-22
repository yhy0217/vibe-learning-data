package com.faire.shop_integration.faire.brand.order_match

import com.faire.persistence.WriteSession
import com.faire.shop_integration.syncpos.common.persistence.DbPosDraftOrder
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ShopifyDbPosDraftOrderMatchChecker @Inject constructor() : ShopifyDbOrderEntityMatchChecker<DbPosDraftOrder>() {

    override fun findOrderMatchByDbOrderEntityOrNull(
        session: WriteSession,
        dbOrderEntity: DbPosDraftOrder,
    ): DbFaireBrandOrderMatch? {
        val dbPosDraftOrder = dbOrderEntity
        return FaireBrandOrderMatchQueries.singleOrNullByPosDraftOrder(session, dbPosDraftOrder)
    }

    override fun setMatchCreatePersisted(
        session: WriteSession,
        dbOrderMatch: DbFaireBrandOrderMatch,
        dbOrderEntity: DbPosDraftOrder,
    ) {
        val dbPosDraftOrder = dbOrderEntity
        dbOrderMatch.syncStateManager.posDraftOrderCreatePersisted(dbPosDraftOrder)
    }
}
