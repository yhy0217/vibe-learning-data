package com.faire.shop_integration.faire.brand.order_match

import com.faire.persistence.WriteSession
import com.faire.shop_integration.syncpos.common.persistence.DbPosOrder
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ShopifyDbPosOrderMatchChecker @Inject constructor() : ShopifyDbOrderEntityMatchChecker<DbPosOrder>() {

    override fun findOrderMatchByDbOrderEntityOrNull(
        session: WriteSession,
        dbOrderEntity: DbPosOrder,
    ): DbFaireBrandOrderMatch? {
        val dbPosOrder = dbOrderEntity
        return FaireBrandOrderMatchQueries.singleOrNullByPosOrder(session, dbPosOrder)
    }

    override fun setMatchCreatePersisted(
        session: WriteSession,
        dbOrderMatch: DbFaireBrandOrderMatch,
        dbOrderEntity: DbPosOrder,
    ) {
        val dbPosOrder = dbOrderEntity
        dbOrderMatch.syncStateManager.posOrderCreatePersisted(dbPosOrder)
    }
}
