package com.faire.layout.replication

import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbRetailerInsightView
import com.faire.layout.persistence.DbRetailerInsightView.RetailerInsightViewId
import com.faire.layout.persistence.DbRetailerInsightViewTable
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.retailers.RetailerInsightViewEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val IN_CLAUSE_CHUNK_SIZE = 2000

@Singleton
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class RetailerInsightViewEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<
        DbRetailerInsightView,
        RetailerInsightViewEvent,
        RetailerInsightViewId,
        >() {
    override fun toEntityKey(event: RetailerInsightViewEvent): RetailerInsightViewId {
        return RetailerInsightViewId(
            retailerToken = event.retailerToken,
            insightToken = event.insightToken,
        )
    }

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<RetailerInsightViewId>,
    ): Map<RetailerInsightViewId, DbRetailerInsightView> {
        return entityKeys
            .chunked(IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbRetailerInsightViewTable) { row ->
                    addIn(row.cid, chunk)
                }.list()
            }.associateBy { it.cid }
    }
}
