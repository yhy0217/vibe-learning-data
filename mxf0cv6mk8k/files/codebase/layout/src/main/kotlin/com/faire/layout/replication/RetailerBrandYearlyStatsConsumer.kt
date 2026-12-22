package com.faire.layout.replication

import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbRetailerBrandYearlyStats
import com.faire.layout.persistence.DbRetailerBrandYearlyStats.RetailerBrandYearlyStatsId
import com.faire.layout.persistence.DbRetailerBrandYearlyStatsTable
import com.faire.orders.events.RetailerBrandYearlyStatsEvent
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val IN_CLAUSE_CHUNK_SIZE = 2000

@Singleton
@TagProductArea(ProductArea.VOLUME_BASED_DISCOUNTS)
internal class RetailerBrandYearlyStatsConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<
        DbRetailerBrandYearlyStats,
        RetailerBrandYearlyStatsEvent,
        RetailerBrandYearlyStatsId,
        >() {
    override fun toEntityKey(
        event: RetailerBrandYearlyStatsEvent,
    ): RetailerBrandYearlyStatsId {
        return RetailerBrandYearlyStatsId(
            retailerToken = event.retailerToken,
            brandToken = event.brandToken,
            year = event.year,
        )
    }

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<RetailerBrandYearlyStatsId>,
    ): Map<RetailerBrandYearlyStatsId, DbRetailerBrandYearlyStats> {
        return entityKeys
            .chunked(IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbRetailerBrandYearlyStatsTable) { row ->
                    addIn(row.cid, chunk)
                }.list()
            }.associateBy { it.cid }
    }
}
