package com.faire.layout.replication

import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbRetailerBrandVolumeBasedDiscountStatus
import com.faire.layout.persistence.DbRetailerBrandVolumeBasedDiscountStatus.RetailerBrandVolumeBasedDiscountStatusId
import com.faire.layout.persistence.DbRetailerBrandVolumeBasedDiscountStatusTable
import com.faire.orders.events.RetailerBrandVolumeBasedDiscountStatusEvent
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val IN_CLAUSE_CHUNK_SIZE = 2000

@Singleton
@TagProductArea(ProductArea.VOLUME_BASED_DISCOUNTS)
internal class RetailerBrandVolumeBasedDiscountStatusConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<
        DbRetailerBrandVolumeBasedDiscountStatus,
        RetailerBrandVolumeBasedDiscountStatusEvent,
        RetailerBrandVolumeBasedDiscountStatusId,
        >() {
    override fun toEntityKey(
        event: RetailerBrandVolumeBasedDiscountStatusEvent,
    ): RetailerBrandVolumeBasedDiscountStatusId {
        return RetailerBrandVolumeBasedDiscountStatusId(
            retailerToken = event.retailerToken,
            brandToken = event.brandToken,
            year = event.year,
        )
    }

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<RetailerBrandVolumeBasedDiscountStatusId>,
    ): Map<RetailerBrandVolumeBasedDiscountStatusId, DbRetailerBrandVolumeBasedDiscountStatus> {
        return entityKeys
            .chunked(IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbRetailerBrandVolumeBasedDiscountStatusTable) { row ->
                    addIn(row.cid, chunk)
                }.list()
            }.associateBy { it.cid }
    }
}
