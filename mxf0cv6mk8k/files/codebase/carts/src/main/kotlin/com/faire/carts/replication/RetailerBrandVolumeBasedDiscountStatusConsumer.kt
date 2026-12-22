package com.faire.carts.replication

import com.faire.carts.persistence.DbRetailerBrandVolumeBasedDiscountStatus
import com.faire.carts.persistence.DbRetailerBrandVolumeBasedDiscountStatusTable
import com.faire.core.event.ReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.orders.events.RetailerBrandVolumeBasedDiscountStatusEvent
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.VOLUME_BASED_DISCOUNTS)
internal class RetailerBrandVolumeBasedDiscountStatusConsumer @Inject constructor() :
    ReplicatedEntityEventConsumer<
        DbRetailerBrandVolumeBasedDiscountStatus,
        RetailerBrandVolumeBasedDiscountStatusEvent,
        >() {
    override fun getEntityOrNull(
        session: ReadSession,
        event: RetailerBrandVolumeBasedDiscountStatusEvent,
    ): DbRetailerBrandVolumeBasedDiscountStatus? {
        return session.createYawnCriteria(DbRetailerBrandVolumeBasedDiscountStatusTable) { dbEntity ->
            addEq(dbEntity.retailerToken, event.retailerToken)
            addEq(dbEntity.brandToken, event.brandToken)
            addEq(dbEntity.year, event.year)
        }.uniqueResult()
    }
}
