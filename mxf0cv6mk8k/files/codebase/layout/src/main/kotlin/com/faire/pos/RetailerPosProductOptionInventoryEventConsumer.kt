package com.faire.pos

import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.pos.DbRetailerPosProductOptionInventory.RetailerPosProductOptionInventoryId
import com.faire.shop_integration.RetailerPosProductOptionInventoryEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.RETAILER_POS_INTEGRATIONS)
internal class RetailerPosProductOptionInventoryEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<
        DbRetailerPosProductOptionInventory,
        RetailerPosProductOptionInventoryEvent,
        RetailerPosProductOptionInventoryId,
        >() {

    override fun toEntityKey(event: RetailerPosProductOptionInventoryEvent): RetailerPosProductOptionInventoryId {
        return RetailerPosProductOptionInventoryId(
            retailerToken = event.retailerToken,
            productToken = event.productToken,
            productOptionToken = event.productOptionToken,
        )
    }

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<RetailerPosProductOptionInventoryId>,
    ): Map<RetailerPosProductOptionInventoryId, DbRetailerPosProductOptionInventory> {
        return session.createYawnCriteria(DbRetailerPosProductOptionInventoryTable) { productOptionInventories ->
            addIn(productOptionInventories.cid, entityKeys)
        }.list().associateBy { it.cid }
    }
}
