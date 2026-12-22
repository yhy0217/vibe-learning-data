package com.faire.layout.replication

import com.faire.core.event.ReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbRetailerProductVisit
import com.faire.layout.persistence.DbRetailerProductVisitTable
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.retailers.RetailerProductVisitEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class RetailerProductVisitEventConsumer @Inject constructor() :
    ReplicatedEntityEventConsumer<DbRetailerProductVisit, RetailerProductVisitEvent>() {
    override fun getEntityOrNull(
        session: ReadSession,
        event: RetailerProductVisitEvent,
    ): DbRetailerProductVisit? {
        return session.createYawnCriteria(DbRetailerProductVisitTable) { row ->
            addIn(row.retailerToken, event.retailerToken)
            addIn(row.productToken, event.productToken)
        }.uniqueResult()
    }
}
