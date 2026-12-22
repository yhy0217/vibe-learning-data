package com.faire.carts.replication

import com.faire.carts.persistence.DbRetailerBrandYearlyStats
import com.faire.carts.persistence.DbRetailerBrandYearlyStatsTable
import com.faire.core.event.ReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.orders.events.RetailerBrandYearlyStatsEvent
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.VOLUME_BASED_DISCOUNTS)
internal class RetailerBrandYearlyStatsConsumer @Inject constructor() :
    ReplicatedEntityEventConsumer<DbRetailerBrandYearlyStats, RetailerBrandYearlyStatsEvent>() {
    override fun getEntityOrNull(
        session: ReadSession,
        event: RetailerBrandYearlyStatsEvent,
    ): DbRetailerBrandYearlyStats? {
        return session.createYawnCriteria(DbRetailerBrandYearlyStatsTable) { dbEntity ->
            addEq(dbEntity.retailerToken, event.retailerToken)
            addEq(dbEntity.brandToken, event.brandToken)
            addEq(dbEntity.year, event.year)
        }.uniqueResult()
    }
}
