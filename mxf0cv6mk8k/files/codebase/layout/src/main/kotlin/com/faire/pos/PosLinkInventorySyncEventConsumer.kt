package com.faire.pos

import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.pos.DbPosLinkInventorySyncStatus.PosLinkInventorySyncStatusId
import com.faire.shop_integration.PosLinkInventorySyncEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.RETAILER_POS_INTEGRATIONS)
internal class PosLinkInventorySyncEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<
        DbPosLinkInventorySyncStatus,
        PosLinkInventorySyncEvent,
        PosLinkInventorySyncStatusId,
        >() {

    override fun toEntityKey(event: PosLinkInventorySyncEvent): PosLinkInventorySyncStatusId {
        return PosLinkInventorySyncStatusId(
            retailerToken = event.retailerToken,
            posLinkToken = event.posLinkToken,
        )
    }

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<PosLinkInventorySyncStatusId>,
    ): Map<PosLinkInventorySyncStatusId, DbPosLinkInventorySyncStatus> {
        return session.createYawnCriteria(DbPosLinkInventorySyncStatusTable) { statuses ->
            addIn(statuses.cid, entityKeys)
        }.list().associateBy { it.cid }
    }
}
